/*
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 */

package com.proclos.colibriweb.rest.olap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.client.ClientOlapService;
import com.proclos.colibriweb.rest.client.ClientOlapService.ElementItem;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.OlapReadCancelledException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Ranks the elements below an element by one value: {@code POST /api/olap/data/rank} and the KJUB MCP server's
 * {@code rank_elements}. The elements and values are the caller's ({@link ClientOlapService}: their access rules
 * applied); the callers check that the connection may be read.
 */
@ApplicationScoped
public class ElementRanking {

	/** Elements one ranking may compare. */
	static final int MAX_ELEMENTS = 20_000;

	@Inject
	ClientOlapService olap;

	@Inject
	ApiReads apiReads;

	/**
	 * What to rank: {@code parent} null: the dimension's single top; {@code measure} null for a cube without a measure
	 * dimension; {@code select} one element per other dimension, left out: its single top; {@code depth} levels below the
	 * parent, 0 for all base elements.
	 */
	public record Request(String cube, String dimension, String parent, String measure, Map<String, String> select, int limit, boolean smallest,
			int depth) {
	}

	@Schema(name = "OlapRankedElement")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Ranked(int rank, String element, @Schema(description = "Its readable name (the attribute Name), if it has one") String name,
			@Schema(description = "The element directly above it") String above, String aboveName, double value,
			@Schema(description = "The value as a part of the parent's total (0.25 = 25 %); missing when the total is 0") Double share) {
	}

	@Schema(name = "OlapRanking")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Result(String cube, String dimension, String parent, String measure, @Schema(description = "The parent's value") double total,
			@Schema(description = "Elements compared") int elements, @Schema(description = "Those of them with a value") int withValue,
			@Schema(description = "Dimensions not in select: the top element used") Map<String, String> totalsUsed, List<Ranked> ranked,
			@Schema(description = "Sum of the ranked elements listed") double listed, Double listedShare) {
	}

	public Result rank(OlapReadRegistry.Source source, String target, ColibriUser user, Connection c, Request request) {
		IDatabase database = ViewLayouts.requireDatabase(c);
		ICube cube = OlapLookup.cube(database, request.cube());
		IDimension[] dims = cube.getDimensions();
		int ranked = -1;
		int measureDim = -1;
		for (int d = 0; d < dims.length; d++) {
			if (dims[d].getName().equals(request.dimension())) {
				ranked = d;
			}
			if (new DimensionMetadataUtil(database, dims[d].getName()).getDimensionType() == DimensionMetadataUtil.DimensionTypes.MEASURE) {
				measureDim = d;
			}
		}
		String dimensions = "; its dimensions: " + String.join(", ", Arrays.stream(dims).map(IDimension::getName).toList());
		if (ranked < 0) {
			throw OlapApiException.badRequest("Cube " + cube.getName() + " has no dimension '" + request.dimension() + "'" + dimensions);
		}
		String measure = blank(request.measure()) ? null : request.measure();
		if (measureDim >= 0 && measure == null && measureDim != ranked) {
			throw OlapApiException.badRequest("Name the measure (an element of " + dims[measureDim].getName() + ") to rank by");
		}
		if (measureDim < 0 && measure != null) {
			throw OlapApiException.badRequest("Cube " + cube.getName() + " has no dimension of type MEASURE: leave measure out (the cube's values are ranked)");
		}
		Map<String, String> select = request.select() == null ? Map.of() : request.select();
		for (String name : select.keySet()) {
			if (Arrays.stream(dims).noneMatch(d -> d.getName().equals(name))) {
				throw OlapApiException.badRequest("select: cube " + cube.getName() + " has no dimension '" + name + "'" + dimensions);
			}
		}
		List<ElementItem> items = olap.tree(user, c, dims[ranked].getName()).index().items();
		Map<Long, ElementItem> byId = new HashMap<>();
		items.forEach(e -> byId.put(e.id(), e));
		String parent = request.parent();
		if (blank(parent)) {
			List<String> tops = tops(items);
			if (tops.size() != 1) {
				throw OlapApiException.badRequest(dims[ranked].getName() + " has " + tops.size() + " top elements: name the parent");
			}
			parent = tops.get(0);
		}
		final String p = parent;
		ElementItem parentItem = items.stream().filter(e -> e.name().equals(p)).findFirst()
				.orElseThrow(() -> OlapApiException.badRequest("No element '" + p + "' in " + request.dimension()));
		int depth = request.depth();
		if (depth < 0) {
			throw OlapApiException.badRequest("depth must be 0 (base elements) or a number of levels from 1");
		}
		Map<String, String> below = descendants(parentItem, byId, depth);
		String what = depth == 1 ? "children" : depth == 0 ? "base elements" : "elements " + depth + " levels below";
		if (below.isEmpty()) {
			throw OlapApiException.badRequest(p + " has no " + what + " to rank");
		}
		if (below.size() > MAX_ELEMENTS) {
			throw OlapApiException.badRequest(p + " has " + below.size() + " " + what + ", too many to rank (at most " + MAX_ELEMENTS + "); rank under a lower element");
		}
		List<Object> fixed = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		Map<String, String> totals = new LinkedHashMap<>();
		for (int d = 0; d < dims.length; d++) {
			String name = dims[d].getName();
			if (d == ranked) {
				fixed.add(null);
			} else if (d == measureDim) {
				fixed.add(measure);
			} else if (select.get(name) != null) {
				fixed.add(select.get(name));
			} else {
				List<String> tops = tops(olap.tree(user, c, name).index().items());
				fixed.add(tops.size() == 1 ? tops.get(0) : null);
				if (tops.size() == 1) {
					totals.put(name, tops.get(0));
				} else {
					missing.add(name);
				}
			}
		}
		if (!missing.isEmpty()) {
			throw OlapApiException.badRequest("Choose an element in select for " + String.join(", ", missing) + " (no single top element)");
		}
		List<String> elements = new ArrayList<>(below.keySet());
		List<List<Object>> paths = new ArrayList<>();
		paths.add(path(fixed, ranked, p));
		for (String element : elements) {
			paths.add(path(fixed, ranked, element));
		}
		List<Object> values;
		try {
			values = apiReads.run(source, user.getUsername(), c.getProject() != null ? c.getProject().getName() : null, target, cube.getName(),
					control -> olap.values(user, c, cube, paths, control));
		} catch (OlapReadCancelledException e) {
			throw OlapApiException.readStopped(ApiReads.message(e));
		}
		return result(request, cube.getName(), dims[ranked], measureDim == ranked ? null : measure, p, elements, below, values, totals);
	}

	private static Result result(Request request, String cube, IDimension dimension, String measure, String parent, List<String> elements,
			Map<String, String> below, List<Object> values, Map<String, String> totals) {
		double total = values.get(0) instanceof Number n ? n.doubleValue() : 0;
		record Value(String element, double value) {
		}
		List<Value> found = new ArrayList<>();
		for (int i = 0; i < elements.size(); i++) {
			if (values.get(i + 1) instanceof Number n) {
				found.add(new Value(elements.get(i), n.doubleValue()));
			}
		}
		Comparator<Value> order = Comparator.comparingDouble(Value::value);
		found.sort(request.smallest() ? order : order.reversed());
		IAttribute name = ElementNames.nameAttribute(dimension);
		List<Ranked> ranked = new ArrayList<>();
		double listed = 0;
		for (Value v : found.subList(0, Math.min(found.size(), request.limit()))) {
			String above = below.get(v.element());
			listed += v.value();
			ranked.add(new Ranked(ranked.size() + 1, v.element(), ElementNames.readable(dimension, name, v.element()), above,
					ElementNames.readable(dimension, name, above), v.value(), total == 0 ? null : v.value() / total));
		}
		return new Result(cube, dimension.getName(), parent, measure, total, elements.size(), found.size(), totals, ranked, listed,
				total == 0 ? null : listed / total);
	}

	private static List<Object> path(List<Object> fixed, int ranked, String element) {
		List<Object> path = new ArrayList<>(fixed);
		path.set(ranked, element);
		return path;
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	/**
	 * The elements {@code depth} levels below {@code parent} (0: all its base elements), each with the element above it through
	 * which it was reached, in the dimension's order. A branch that ends earlier contributes its base element. KJUB's dynamic
	 * elements are left out; an element reached through several parents counts once (the first path), and an element already
	 * walked is not walked again.
	 */
	public static Map<String, String> descendants(ElementItem parent, Map<Long, ElementItem> byId, int depth) {
		Map<String, String> out = new LinkedHashMap<>();
		walk(parent, null, depth, byId, out, new HashSet<>());
		out.remove(parent.name());
		return out;
	}

	private static void walk(ElementItem e, String above, int remaining, Map<Long, ElementItem> byId,
			Map<String, String> out, Set<Long> walked) {
		if (!walked.add(e.id())) {
			return;
		}
		List<ElementItem> kids = e.children().stream().map(ch -> byId.get(ch.id())).filter(Objects::nonNull)
				.filter(k -> !isDynamic(k.name())).toList();
		if (kids.isEmpty()) {
			if (above != null) {
				out.putIfAbsent(e.name(), above);
			}
		} else if (remaining == 1) {
			kids.forEach(k -> out.putIfAbsent(k.name(), e.name()));
		} else {
			for (ElementItem k : kids) {
				walk(k, e.name(), remaining == 0 ? 0 : remaining - 1, byId, out, walked);
			}
		}
	}

	/** The cube's own top elements of a user's tree: no parent but dynamic ones (KJUB's), not dynamic themselves. */
	public static List<String> tops(List<ElementItem> items) {
		Set<Long> dynamic = new HashSet<>();
		for (ElementItem e : items) {
			if (isDynamic(e.name())) {
				dynamic.add(e.id());
			}
		}
		return items.stream().filter(e -> !isDynamic(e.name()) && e.parents().stream().allMatch(dynamic::contains))
				.map(ElementItem::name).toList();
	}

	public static boolean isDynamic(String name) {
		return name.startsWith(DimensionMetadataUtil.DYNPREFIX) || name.startsWith(DimensionMetadataUtil.SYNPREFIX);
	}
}

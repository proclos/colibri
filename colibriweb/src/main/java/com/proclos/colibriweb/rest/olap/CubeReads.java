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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.olap.CompositeAttributes;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.colibriweb.rest.ApiException;
import com.proclos.colibriweb.rest.client.ClientOlapService;
import com.proclos.colibriweb.rest.client.ClientOlapService.ElementItem;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.OlapReadCancelledException;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * Reads of cubes and dimensions without a View, as a user sees them (their access rules applied, {@link ClientOlapService}):
 * the values of chosen elements, a search for elements, attribute values, the description of a cube, the designers' guides.
 * One class for the OLAP API ({@link DataResource}, {@link DimensionResource}, {@link ConnectionResource}) and the KJUB MCP
 * server; the callers check that the connection may be read. Rankings: {@link ElementRanking}.
 */
@ApplicationScoped
public class CubeReads {

	private static final Logger log = LogManager.getLogger(CubeReads.class);

	@Inject
	ClientOlapService olap;

	@Inject
	ApiReads apiReads;

	@Inject
	EntityManager em;

	@Schema(name = "OlapValues")
	public record Cells(String cube, @Schema(description = "In the order of a cell's elements") List<String> dimensions,
			@Schema(description = "Dimensions not in select: the top element used") Map<String, String> totalsUsed,
			@Schema(description = "Per dimension the readable names of the elements that have one") Map<String, Map<String, String>> names, List<Cell> cells) {
	}

	@Schema(name = "OlapValue")
	public record Cell(List<String> elements, @Schema(description = "null: empty") Object value) {
	}

	@Schema(name = "OlapFoundElements")
	public record Found(@Schema(description = "All that match") int total, List<FoundElement> elements) {
	}

	@Schema(name = "OlapFoundElement")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record FoundElement(String element,
			@Schema(description = "Its id in the OLAP database, as drill-through tables with ids store it; left out for a dynamic element") Long id,
			@Schema(description = "Its readable name") String name, int children, List<String> parents,
			@Schema(description = "What the designers wrote about it") String meaning) {
	}

	@Schema(name = "OlapAttributeValues")
	public record Attributes(@Schema(description = "One per attribute; a composite attribute of several columns: \"attribute: column\"") List<String> columns,
			List<ElementValues> elements, @Schema(description = "Elements chosen; more than listed: raise limit") int total,
			@Schema(description = "Elements asked for that the dimension doesn't have") List<String> missing,
			@Schema(description = "The dimension's composite attributes") List<String> composites) {
	}

	@Schema(name = "OlapElementValues")
	public record ElementValues(String element, List<String> values) {
	}

	/** The values at every combination of the chosen elements; a dimension left out takes its single top element. */
	public Cells cells(OlapReadRegistry.Source source, String target, ColibriUser user, Connection c, String cube, Map<String, List<String>> chosen, int max) {
		ICube k = OlapLookup.cube(ViewLayouts.requireDatabase(c), cube);
		IDimension[] dims = k.getDimensions();
		Map<String, String> totals = new LinkedHashMap<>();
		for (String d : chosen.keySet()) {
			if (Arrays.stream(dims).noneMatch(x -> x.getName().equals(d))) {
				throw OlapApiException.badRequest("Cube " + k.getName() + " has no dimension '" + d + "'. Its dimensions: "
						+ Arrays.stream(dims).map(IDimension::getName).toList());
			}
		}
		List<List<String>> axes = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		for (IDimension d : dims) {
			List<String> list = chosen.get(d.getName());
			if (list != null && !list.isEmpty()) {
				axes.add(list);
				continue;
			}
			List<String> tops = ElementRanking.tops(olap.tree(user, c, d.getName()).index().items());
			if (tops.size() == 1) {
				axes.add(tops);
				totals.put(d.getName(), tops.get(0));
			} else {
				IAttribute name = ElementNames.nameAttribute(d);
				List<String> shown = tops.subList(0, Math.min(10, tops.size())).stream().map(t -> {
					String r = ElementNames.readable(d, name, t);
					return r == null || r.equals(t) ? t : t + " = " + r;
				}).toList();
				missing.add(d.getName() + " (tops: " + String.join(", ", shown) + (tops.size() > 10 ? ", … " + tops.size() + " in all" : "") + ")");
			}
		}
		if (!missing.isEmpty()) {
			throw OlapApiException.badRequest("Choose elements for " + String.join(", ", missing) + " in select: these dimensions have no single top element.");
		}
		long count = 1;
		for (List<String> a : axes) {
			count = Math.multiplyExact(count, a.size());
			if (count > max) {
				throw OlapApiException.badRequest("The chosen elements give more than " + max + " cells: choose fewer.");
			}
		}
		List<List<Object>> paths = new ArrayList<>();
		combine(axes, 0, new ArrayList<>(), paths);
		List<Object> values;
		try {
			values = values(source, target, user, c, k, paths);
		} catch (OlapReadCancelledException e) {
			throw OlapApiException.readStopped(ApiReads.message(e));
		}
		List<Cell> cells = new ArrayList<>(paths.size());
		for (int i = 0; i < paths.size(); i++) {
			cells.add(new Cell(paths.get(i).stream().map(String::valueOf).toList(), values.get(i)));
		}
		Map<String, Map<String, String>> names = new LinkedHashMap<>();
		for (int d = 0; d < dims.length; d++) {
			IAttribute name = ElementNames.nameAttribute(dims[d]);
			Map<String, String> readable = new LinkedHashMap<>();
			for (String e : axes.get(d)) {
				String r = ElementNames.readable(dims[d], name, e);
				if (r != null) {
					readable.put(e, r);
				}
			}
			if (!readable.isEmpty()) {
				names.put(dims[d].getName(), readable);
			}
		}
		return new Cells(k.getName(), Arrays.stream(dims).map(IDimension::getName).toList(), totals, names, cells);
	}

	private List<Object> values(OlapReadRegistry.Source source, String target, ColibriUser user, Connection c, ICube k, List<List<Object>> paths) {
		return apiReads.run(source, user.getUsername(), c.getProject() != null ? c.getProject().getName() : null, target, k.getName(),
				control -> olap.values(user, c, k, paths, control));
	}

	private static void combine(List<List<String>> axes, int d, List<Object> current, List<List<Object>> out) {
		if (d == axes.size()) {
			out.add(new ArrayList<>(current));
			return;
		}
		for (String e : axes.get(d)) {
			current.add(e);
			combine(axes, d + 1, current, out);
			current.remove(current.size() - 1);
		}
	}

	/** The elements whose name or readable name contains the text, ignoring case and kinds of white space. */
	public Found find(ColibriUser user, Connection c, String dimension, String text, int limit) {
		IDimension dim = OlapLookup.dimension(ViewLayouts.requireDatabase(c), dimension);
		String needle = normalize(text);
		if (needle.isEmpty()) {
			throw OlapApiException.badRequest("Give a text to look for");
		}
		dim.load();
		IAttribute name = ElementNames.nameAttribute(dim);
		IAttribute meaning = CubeProfile.attribute(dim, DimensionMetadataUtil.ATT_MEANING.getName());
		List<ElementItem> items = olap.tree(user, c, dim.getName()).index().items();
		Map<Long, String> names = new HashMap<>();
		items.forEach(e -> names.put(e.id(), e.name()));
		List<FoundElement> found = new ArrayList<>();
		int total = 0;
		for (ElementItem e : items) {
			String readable = ElementNames.readable(dim, name, e.name());
			if (!normalize(e.name()).contains(needle) && (readable == null || !normalize(readable).contains(needle))) {
				continue;
			}
			if (++total <= limit) {
				IElement stored = dim.getElementByName(e.name());
				found.add(new FoundElement(e.name(), stored == null ? null : stored.getId(), readable, e.children().size(),
						e.parents().stream().map(names::get).filter(Objects::nonNull).filter(n -> !ElementRanking.isDynamic(n)).toList(),
						meaning == null ? null : ElementNames.readable(dim, meaning, e.name())));
			}
		}
		return new Found(total, found);
	}

	/**
	 * Attribute values: of the OLAP and composite {@code attributes} (none: every OLAP attribute), for {@code elements}, or the
	 * children of {@code parent}, or the dimension from the top down.
	 */
	public Attributes attributes(ColibriUser user, Connection c, String dimension, List<String> attributes, List<String> elements, String parent, int max) {
		IDimension dim = OlapLookup.dimension(ViewLayouts.requireDatabase(c), dimension);
		dim.load(); // an embedded dimension not yet loaded (or unloaded after its expiry) has neither elements nor attributes
		Map<String, ManagedAttribute> composites = compositeAttributes(c, dim.getName());

		// the columns: per attribute a reader and its headers
		List<String> wanted = new ArrayList<>();
		if (attributes == null || attributes.isEmpty()) {
			for (IAttribute a : dim.getAttributes()) {
				if (!a.getName().startsWith(NamingUtil.internalPrefix())) {
					wanted.add(a.getName());
				}
			}
			if (wanted.isEmpty()) {
				return new Attributes(List.of(), List.of(), 0, List.of(), new ArrayList<>(composites.keySet()));
			}
		} else {
			attributes.stream().filter(a -> a != null && !a.isBlank()).map(String::trim).forEach(wanted::add);
		}
		List<String> headers = new ArrayList<>();
		List<java.util.function.Function<IElement, List<String>>> readers = new ArrayList<>();
		for (String name : wanted) {
			IAttribute olapAttribute = dim.getAttributeByName(name);
			if (olapAttribute != null && !name.startsWith(NamingUtil.internalPrefix())) {
				headers.add(name);
				readers.add(e -> List.of(ElementNames.attributeText(e, olapAttribute)));
				continue;
			}
			ManagedAttribute composite = composites.get(name);
			if (composite == null) {
				List<String> known = new ArrayList<>();
				for (IAttribute a : dim.getAttributes()) {
					if (!a.getName().startsWith(NamingUtil.internalPrefix())) {
						known.add(a.getName());
					}
				}
				known.addAll(composites.keySet());
				throw OlapApiException.badRequest("Dimension " + dim.getName() + " has no attribute '" + name + "'. Its attributes: "
						+ (known.isEmpty() ? "none" : String.join(", ", known)) + ".");
			}
			SyntheticAttribute evaluable = CompositeAttributes.evaluable(composite, dim);
			List<String> columns = CompositeAttributes.columns(evaluable);
			columns.forEach(col -> headers.add(columns.size() > 1 ? name + ": " + col : name));
			readers.add(e -> CompositeAttributes.values(evaluable, e));
		}

		// the elements: as the user sees the dimension (restrictions applied)
		List<ElementItem> items = olap.tree(user, c, dim.getName()).index().items().stream()
				.filter(e -> !e.name().startsWith(DimensionMetadataUtil.DYNPREFIX) && !e.name().startsWith(DimensionMetadataUtil.SYNPREFIX)).toList();
		List<ElementItem> chosen = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		if (elements != null && !elements.isEmpty()) {
			Map<String, ElementItem> byName = new LinkedHashMap<>();
			items.forEach(e -> byName.putIfAbsent(e.name(), e));
			java.util.Set<String> seen = new java.util.HashSet<>();
			for (String name : elements) {
				ElementItem e = byName.get(name);
				if (e == null) {
					missing.add(name);
				} else if (seen.add(name)) {
					chosen.add(e);
				}
			}
		} else if (parent != null && !parent.isBlank()) {
			ElementItem p = items.stream().filter(e -> e.name().equals(parent)).findFirst()
					.orElseThrow(() -> OlapApiException.badRequest("No element '" + parent + "' in " + dim.getName() + "."));
			items.stream().filter(e -> e.parents().contains(p.id())).forEach(chosen::add);
		} else {
			chosen.addAll(items);
		}

		List<ElementValues> rows = new ArrayList<>();
		for (ElementItem item : chosen) {
			if (rows.size() >= max) {
				break;
			}
			IElement e = dim.getElementByName(item.name());
			List<String> values = new ArrayList<>();
			if (e != null) {
				readers.forEach(r -> values.addAll(r.apply(e)));
			}
			rows.add(new ElementValues(item.name(), values));
		}
		return new Attributes(headers, rows, chosen.size(), missing, new ArrayList<>(composites.keySet()));
	}

	/** The dimension's active composite attributes by name, read in a transaction of their own (the read tools run without one). */
	private Map<String, ManagedAttribute> compositeAttributes(Connection c, String dimension) {
		try {
			return QuarkusTransaction.requiringNew().call(() -> {
				Connection stored = em.find(Connection.class, c.getId());
				Map<String, ManagedAttribute> result = new LinkedHashMap<>();
				ManagedDimension md = stored == null ? null : stored.getDimensionByName(dimension, false);
				if (md != null) {
					for (ManagedAttribute ma : md.getSyntheticAttributes()) {
						if (!Boolean.FALSE.equals(ma.getActive())) {
							result.put(ma.getName(), ma); // its fields are read already; detached, it is only evaluated
						}
					}
				}
				return result;
			});
		} catch (Exception e) {
			log.warn("Composite attributes of " + dimension + " not read: " + Errors.describe(e), e);
			return Map.of();
		}
	}

	/** The generated description of a cube (Markdown, {@link CubeProfile}); {@code cube} null: the database's only one. */
	public String describe(OlapReadRegistry.Source source, String target, ColibriUser user, ColibriScope scope, Connection c, String cube) {
		IDatabase database = ViewLayouts.requireDatabase(c);
		List<ICube> cubes = cube == null || cube.isBlank() ? OlapLookup.cubes(database) : List.of(OlapLookup.cube(database, cube));
		if (cubes.size() != 1) {
			throw OlapApiException.badRequest(OlapLookup.qualifiedName(c) + (cubes.isEmpty() ? " has no cube"
					: " has several cubes: " + cubes.stream().map(ICube::getName).toList() + ". Name one of them."));
		}
		ICube k = cubes.get(0);
		try {
			return CubeProfile.build(user, c, database, k, olap, new OlapLookup(em, user, scope).views(c), paths -> values(source, target, user, c, k, paths),
					localDynamics(user, scope, c, k.getName()));
		} catch (ApiException e) {
			throw e;
		} catch (Exception e) {
			log.warn("The description of " + OlapLookup.qualifiedName(c) + "/" + k.getName() + " failed: " + Errors.describe(e), e);
			throw OlapApiException.olapUnavailable("The cube could not be described: " + Errors.describe(e), e);
		}
	}

	/**
	 * The dynamic elements of single Views of {@code cube} the caller may open, saved Views and dashboards' Views
	 * ({@link CubeProfile#localDynamicLines}), read in a transaction of their own (the tools run without one). Empty when
	 * they can't be read. Before 2026-12-05 describe_cube named only the global ones, so a model never learnt of, e.g.,
	 * the sales people a dashboard selects.
	 */
	private Map<String, List<String>> localDynamics(ColibriUser user, ColibriScope scope, Connection c, String cube) {
		try {
			return QuarkusTransaction.requiringNew().call(() -> {
				Map<String, Map<String, SortedSet<String>>> owners = new TreeMap<>();
				List<View> views = em.createQuery("from View v where v.connection.id = :c", View.class).setParameter("c", c.getId()).getResultList();
				for (View v : views) {
					if (!cube.equals(v.getType())) {
						continue;
					}
					String owner;
					if (v instanceof DashboardView dv) {
						if (dv.getDashboard() == null || Boolean.FALSE.equals(dv.getDashboard().getActive()) || !AccessUtil.hasAccess(user, dv.getDashboard(), scope)) {
							continue;
						}
						owner = "dashboard " + dv.getDashboard().getName();
					} else {
						if (Boolean.FALSE.equals(v.getActive()) || !AccessUtil.hasAccess(user, v, scope)) {
							continue;
						}
						owner = "View " + v.getName();
					}
					for (DynamicElement de : v.getDynamicElements()) {
						if (Boolean.FALSE.equals(de.getActive()) || de.getDimension() == null) {
							continue;
						}
						owners.computeIfAbsent(de.getDimension().getName(), k -> new TreeMap<>())
								.computeIfAbsent(de.getTreeName(), k -> new TreeSet<>()).add(owner);
					}
				}
				return CubeProfile.localDynamicLines(owners);
			});
		} catch (Exception e) {
			log.warn("The dynamic elements of single Views could not be read: " + Errors.describe(e));
			return Map.of();
		}
	}

	/**
	 * The guides for a connection's data (plan ai-mcp-integration §7.7): its own project's, then those of the other projects
	 * with an OLAP connection to the same database (the project that builds it, where the users' connections are copies
	 * in their own projects), by project name.
	 */
	public List<Project> guides(Connection c) {
		List<Project> found = new ArrayList<>();
		if (c.getProject() != null && c.getProject().hasGuide()) {
			found.add(c.getProject());
		}
		String database = c.getDatabaseName();
		for (Project p : em.createQuery("from Project p where p.guide is not null order by lower(p.name)", Project.class).getResultList()) {
			if (p.hasGuide() && !found.contains(p) && p.getConnections().stream()
					.anyMatch(other -> other.isOlap() && database.equals(other.getDatabaseName()))) {
				found.add(p);
			}
		}
		return found;
	}

	/** Lower case, every kind of white space (no-break spaces included) as one space. */
	public static String normalize(String text) {
		return text == null ? "" : text.replaceAll("[\\s\\u00A0\\u2007\\u202F]+", " ").trim().toLowerCase();
	}
}

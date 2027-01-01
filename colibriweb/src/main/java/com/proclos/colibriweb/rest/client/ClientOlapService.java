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

package com.proclos.colibriweb.rest.client;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.zip.CRC32;

import org.jboss.logging.Logger;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.CellsUtil;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.DynamicElementChanges;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.OlapUtil;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.joc.ICell;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.ReadControl;
import com.proclos.etl.core.node.tree.ITreeManager;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response.Status;

/**
 * The OLAP side of the client API: a user's dimension trees and cell reads, always through colibri's own layer
 * ({@code ManagedDimension.getDynamicDimension}: the restrictions of the user's groups and the global dynamic
 * elements) and {@link OlapUtil}, never as raw engine reads: a restricted user's total is colibri's consolidation of
 * the allowed elements, not the engine's.
 * <p>
 * <b>Trees per user</b> are cached ({@link Tree}): building a restricted tree with dynamic elements is the expensive
 * step, and a spreadsheet recalculation sends several requests in a row. An entry is rebuilt when the dimension's
 * dynamic elements or access rules changed ({@link DynamicElementChanges}), the database changed, the user's groups
 * changed, or after {@link #MAX_AGE}.
 * <p>
 * <b>Element ids</b> are the engine's for real elements and, for elements colibri makes (dynamic elements and their
 * inner nodes), a number from the name above 2^30, so they stay the same as long as the tree does
 * ({@link ElementIndex}).
 */
@ApplicationScoped
public class ClientOlapService {

	private static final Logger LOG = Logger.getLogger(ClientOlapService.class);

	static final Duration MAX_AGE = Duration.ofMinutes(10);
	/** Cells one query may compute; a group of paths with a larger cartesian product is split. */
	static final int MAX_QUERY_CELLS = 100_000;
	/** Paths one request may ask for. */
	static final int MAX_PATHS = 100_000;

	private final Map<String, Tree> trees = new ConcurrentHashMap<>();

	/** A user's tree of one dimension, with what it was built from. */
	public static final class Tree {
		final DynamicDimension dimension;
		final ElementIndex index;
		final long stamp;
		final Instant databaseModified;
		final Set<Long> groups;
		final Instant built = Instant.now();

		Tree(DynamicDimension dimension, ElementIndex index, long stamp, Instant databaseModified, Set<Long> groups) {
			this.dimension = dimension;
			this.index = index;
			this.stamp = stamp;
			this.databaseModified = databaseModified;
			this.groups = groups;
		}

		public ElementIndex index() {
			return index;
		}
	}

	/** One element as the client API lists it (fluxolap's ElementDto). */
	public record ElementItem(long id, String name, String type, int position, int level, List<Long> parents, List<Child> children) {
	}

	public record Child(long id, double weight) {
	}

	/**
	 * The elements of a user's tree, merged by name: the (restricted) dimension's and the dynamic elements' trees; an
	 * element in both lists its parents from both. Ids: see the class comment.
	 */
	public static final class ElementIndex {
		final Map<String, IElement> byName = new LinkedHashMap<>();
		final Map<String, Long> ids = new HashMap<>();
		final Map<Long, String> names = new HashMap<>();
		final List<ElementItem> items;

		ElementIndex(DynamicDimension dimension, IDimension engine) {
			Map<String, Set<String>> parents = new LinkedHashMap<>();
			Map<String, Map<String, Double>> children = new LinkedHashMap<>();
			List<IDimension> sources = new ArrayList<>();
			sources.add(dimension.getDimension());
			for (ITreeManager t : dimension.getDynamicForrest().getAll()) {
				sources.add(t);
			}
			for (IDimension source : sources) {
				for (IElement e : source.getElements()) {
					byName.putIfAbsent(e.getName(), e);
					parents.computeIfAbsent(e.getName(), n -> new LinkedHashSet<>());
					Map<String, Double> kids = children.computeIfAbsent(e.getName(), n -> new LinkedHashMap<>());
					for (IElement c : e.getChildren()) {
						Double w = c.getWeight(e);
						kids.putIfAbsent(c.getName(), w != null ? w : 1.0);
						parents.computeIfAbsent(c.getName(), n -> new LinkedHashSet<>()).add(e.getName());
						byName.putIfAbsent(c.getName(), c);
					}
				}
			}
			// ids: the engine's where the element is the engine's, else from the name (stable), clashes moved on
			List<String> synthetic = new ArrayList<>();
			for (String name : byName.keySet()) {
				IElement real = engine.getElementByName(name);
				if (real != null && real.getId() != null) {
					put(name, real.getId());
				} else {
					synthetic.add(name);
				}
			}
			synthetic.sort(null);
			for (String name : synthetic) {
				long id = syntheticId(name);
				while (names.containsKey(id)) {
					id = id + 1 > 0x7FFFFFFFL ? 0x40000000L : id + 1;
				}
				put(name, id);
			}
			Map<String, Integer> levels = new HashMap<>();
			List<ElementItem> list = new ArrayList<>();
			int position = 0;
			for (Map.Entry<String, IElement> e : byName.entrySet()) {
				String name = e.getKey();
				Map<String, Double> kids = children.getOrDefault(name, Map.of());
				String type = !kids.isEmpty() ? "consolidated" : e.getValue().getType() == IElement.ElementType.ELEMENT_STRING ? "string" : "numeric";
				list.add(new ElementItem(ids.get(name), name, type, position++, level(name, children, levels, new LinkedHashSet<>()),
						parents.getOrDefault(name, Set.of()).stream().map(ids::get).filter(Objects::nonNull).toList(),
						kids.entrySet().stream().map(k -> new Child(ids.get(k.getKey()), k.getValue())).toList()));
			}
			items = list;
		}

		private void put(String name, long id) {
			ids.put(name, id);
			names.put(id, name);
		}

		static long syntheticId(String name) {
			CRC32 crc = new CRC32();
			crc.update(name.getBytes(StandardCharsets.UTF_8));
			return 0x40000000L | (crc.getValue() & 0x3FFFFFFFL);
		}

		private static int level(String name, Map<String, Map<String, Double>> children, Map<String, Integer> levels, Set<String> visiting) {
			Integer known = levels.get(name);
			if (known != null) {
				return known;
			}
			if (!visiting.add(name)) {
				return 0; // a cycle (shouldn't happen): stop
			}
			int level = 0;
			for (String c : children.getOrDefault(name, Map.of()).keySet()) {
				level = Math.max(level, 1 + level(c, children, levels, visiting));
			}
			levels.put(name, level);
			return level;
		}

		public List<ElementItem> items() {
			return items;
		}

		public Long id(String name) {
			return ids.get(name);
		}

		public String name(long id) {
			return names.get(id);
		}

		public boolean contains(String name) {
			return byName.containsKey(name);
		}
	}

	/** The user's tree of a dimension of the connection, from the cache or built now. */
	public Tree tree(ColibriUser user, Connection connection, String dimensionName) {
		IDatabase database;
		try {
			database = connection.getDatabase();
		} catch (Exception e) {
			throw ClientApiException.olapUnavailable("Database of connection " + connection.getName() + " is not available: " + e.getMessage());
		}
		if (database == null) {
			throw ClientApiException.olapUnavailable("Database of connection " + connection.getName() + " is not available");
		}
		ManagedDimension managed = connection.managedDimension(dimensionName);
		IDimension engine = database.getDimensionByName(dimensionName);
		if (managed == null || engine == null) {
			throw ClientApiException.notFound("dimension_not_found", "dimension '" + dimensionName + "' not found");
		}
		String key = user.getId() + ":" + managed.getDynCacheKey();
		Set<Long> groups = user.getGroups().stream().map(ColibriGroup::getId).collect(Collectors.toSet());
		Instant databaseModified = database.getLastModified();
		Tree tree = trees.get(key);
		if (tree != null && !DynamicElementChanges.changedSince(managed.getDynCacheKey(), tree.stamp) && tree.groups.equals(groups)
				&& !(databaseModified != null && tree.databaseModified != null && databaseModified.isAfter(tree.databaseModified))
				&& tree.built.plus(MAX_AGE).isAfter(Instant.now())) {
			return tree;
		}
		long stamp = DynamicElementChanges.now(); // before reading what is cached
		long start = System.currentTimeMillis();
		DynamicDimension dimension;
		try {
			dimension = managed.getDynamicDimension(user, null, true, new DynamicElementCache(), null);
		} catch (Exception e) {
			throw ClientApiException.olapUnavailable("dimension '" + dimensionName + "' could not be built: " + e.getMessage());
		}
		tree = new Tree(dimension, new ElementIndex(dimension, engine), stamp, databaseModified, groups);
		trees.put(key, tree);
		if (trees.size() > 5_000) { // users and dimensions not asked for a while
			Instant old = Instant.now().minus(MAX_AGE);
			trees.values().removeIf(t -> t.built.isBefore(old));
		}
		LOG.debugf("Client API: tree %s for %s built in %d ms (%d elements)", key, user.getUsername(), System.currentTimeMillis() - start,
				tree.index.items.size());
		return tree;
	}

	/** One requested path, resolved: element names per cube dimension. */
	record Path(int index, String[] names) {
	}

	/**
	 * The values at the paths (element names or ids per cube dimension, in cube order), in the order asked; null for an
	 * empty cell. A name that isn't in the user's tree is refused with its position, the same way whether it doesn't
	 * exist or isn't allowed.
	 */
	public List<Object> values(ColibriUser user, Connection connection, ICube cube, List<List<Object>> paths) {
		return values(user, connection, cube, paths, null);
	}

	/** {@link #values(ColibriUser, Connection, ICube, List)} under a read control (time limit and cancel, shared by every group's read). */
	public List<Object> values(ColibriUser user, Connection connection, ICube cube, List<List<Object>> paths, ReadControl readControl) {
		if (paths.size() > MAX_PATHS) {
			throw ClientApiException.badRequest("too_many_cells", paths.size() + " cells are too many for one request (at most " + MAX_PATHS + ")");
		}
		IDimension[] dims = cube.getDimensions();
		Tree[] userTrees = new Tree[dims.length];
		for (int d = 0; d < dims.length; d++) {
			userTrees[d] = tree(user, connection, dims[d].getName());
		}
		List<Path> resolved = new ArrayList<>(paths.size());
		for (int i = 0; i < paths.size(); i++) {
			List<Object> p = paths.get(i);
			if (p == null || p.size() != dims.length) {
				throw ClientApiException.atIndex(Status.BAD_REQUEST, "wrong_path_length",
						"cube '" + cube.getName() + "' has " + dims.length + " dimensions, " + (p == null ? 0 : p.size()) + " elements given", i);
			}
			String[] names = new String[dims.length];
			for (int d = 0; d < dims.length; d++) {
				names[d] = resolve(p.get(d), userTrees[d].index);
				if (names[d] == null) {
					throw ClientApiException.atIndex(Status.NOT_FOUND, "element_not_found",
							"element '" + p.get(d) + "' not found in dimension '" + dims[d].getName() + "'", i);
				}
			}
			resolved.add(new Path(i, names));
		}
		Object[] values = new Object[paths.size()];
		for (List<Path> group : groups(resolved, dims.length)) {
			query(cube, userTrees, group, values, readControl);
		}
		return Arrays.asList(values);
	}

	private static String resolve(Object ref, ElementIndex index) {
		if (ref instanceof Number n) {
			return index.name(n.longValue());
		}
		String name = ref == null ? null : ref.toString();
		return name != null && index.contains(name) ? name : null;
	}

	/**
	 * Splits the paths into groups whose cartesian product (the distinct elements per dimension multiplied) stays
	 * within {@link #MAX_QUERY_CELLS} and not far above the cells asked for: a group too wide is split by the
	 * dimension with the fewest distinct elements.
	 */
	static List<List<Path>> groups(List<Path> paths, int dimensions) {
		List<List<Path>> result = new ArrayList<>();
		split(paths, dimensions, result);
		return result;
	}

	private static void split(List<Path> paths, int dimensions, List<List<Path>> result) {
		List<Set<String>> distinct = distinct(paths, dimensions);
		long product = 1;
		for (Set<String> s : distinct) {
			product = Math.min(product * s.size(), Long.MAX_VALUE / 1_000_000);
		}
		if (product <= MAX_QUERY_CELLS && product <= Math.max(1_000, 4L * paths.size())) {
			result.add(paths);
			return;
		}
		int by = -1;
		for (int d = 0; d < dimensions; d++) {
			if (distinct.get(d).size() > 1 && (by < 0 || distinct.get(d).size() < distinct.get(by).size())) {
				by = d;
			}
		}
		Map<String, List<Path>> parts = new LinkedHashMap<>();
		int dim = by;
		for (Path p : paths) {
			parts.computeIfAbsent(p.names()[dim], n -> new ArrayList<>()).add(p);
		}
		for (List<Path> part : parts.values()) {
			split(part, dimensions, result);
		}
	}

	private static List<Set<String>> distinct(List<Path> paths, int dimensions) {
		List<Set<String>> distinct = new ArrayList<>();
		for (int d = 0; d < dimensions; d++) {
			Set<String> s = new LinkedHashSet<>();
			for (Path p : paths) {
				s.add(p.names()[d]);
			}
			distinct.add(s);
		}
		return distinct;
	}

	/**
	 * One query: dimensions with one element are filters, the others rows (the first of them the column, OlapUtil
	 * wants one); copies of the user's trees carry the selection, the cached trees stay untouched.
	 */
	private void query(ICube cube, Tree[] userTrees, List<Path> group, Object[] values, ReadControl readControl) {
		int n = userTrees.length;
		List<Set<String>> distinct = distinct(group, n);
		List<DynamicDimension> filters = new ArrayList<>();
		List<DynamicDimension> columns = new ArrayList<>();
		List<DynamicDimension> rows = new ArrayList<>();
		List<Map<String, ElementWrapper>> wrappers = new ArrayList<>();
		List<Integer> varying = new ArrayList<>();
		for (int d = 0; d < n; d++) {
			if (distinct.get(d).size() > 1) {
				varying.add(d);
			}
		}
		int columnDim = !varying.isEmpty() ? varying.get(0) : 0;
		int rowDim = varying.size() > 1 ? -1 : (n > 1 ? (columnDim == 0 ? 1 : 0) : -1);
		for (int d = 0; d < n; d++) {
			DynamicDimension copy = new DynamicDimension(userTrees[d].dimension);
			Map<String, ElementWrapper> byName = new HashMap<>();
			for (String name : distinct.get(d)) {
				ElementWrapper w = new ElementWrapper();
				w.setElement(copy.getElementByName(name));
				w.setParentPath(new String[0]);
				byName.put(name, w);
				copy.getSelectionHandler().getSelectedElementObjects().add(w);
			}
			wrappers.add(byName);
			if (d == columnDim) {
				columns.add(copy);
			} else if (varying.contains(d) || d == rowDim) {
				rows.add(copy);
			} else {
				copy.getSelectionHandler().setSelectedFilterElement(byName.values().iterator().next());
				filters.add(copy);
			}
		}
		OlapUtil util = new OlapUtil(cube, filters, columns, rows, ViewFormats.DEFAULTFORMAT, Locale.ROOT, ZeroSupMode.NONE);
		util.resetLimits();
		util.setReadControl(readControl);
		CellsUtil cells = util.queryCells();
		for (Path p : group) {
			List<Integer> coordinates = new ArrayList<>(n);
			boolean complete = true;
			for (int d = 0; d < n; d++) {
				Long id = wrappers.get(d).get(p.names()[d]).getPaloElementId();
				if (id == null) {
					complete = false;
					break;
				}
				coordinates.add(id.intValue());
			}
			ICell cell = complete ? cells.getCell(coordinates) : null;
			Object value = cell != null ? cell.getValue() : null;
			values[p.index()] = value instanceof Number num && num.doubleValue() == 0.0 ? null : value;
		}
	}
}

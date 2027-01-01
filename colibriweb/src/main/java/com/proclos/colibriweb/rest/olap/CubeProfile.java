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

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.client.ClientOlapService.ElementItem;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.colibriweb.olap.CompositeAttributes;
import com.proclos.colibriweb.rest.client.ClientOlapService;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.persistence.EntityManager;

/**
 * The generated description of a cube for a model (plan ai-mcp-integration §7.3): what its structure, types and names
 * already say, no new data. Per dimension its type (dimension metadata TYPE), the designers' note of the connection's
 * managed dimension, its attributes, and its elements: a measure dimension and small dimensions completely with their
 * consolidations ("Total = A + B"), large ones by level with sample elements. Elements are shown by their name
 * attribute where there is one ("Heat pump (P-1001)"). Built from the user's tree of each dimension
 * ({@link ClientOlapService#tree}), so it shows only what the user may see in KJUB.
 */
final class CubeProfile {

	/** Dimensions up to this size are listed completely. */
	static final int FULL_LIST = 60;
	static final int SAMPLES = 5;
	static final int MAX_DEPTH = 5;
	/** Dynamic elements listed with their definitions per dimension. */
	static final int MAX_DYNAMIC = 20;

	/** The types whose key attribute (metadata MASTER) ties elements to the access restrictions. */
	private static final Set<DimensionMetadataUtil.DimensionTypes> RESTRICTION_TYPES = EnumSet.of(
			DimensionMetadataUtil.DimensionTypes.CUSTOMER, DimensionMetadataUtil.DimensionTypes.CUSTOMERDEP, DimensionMetadataUtil.DimensionTypes.SALES,
			DimensionMetadataUtil.DimensionTypes.TENANT, DimensionMetadataUtil.DimensionTypes.BILLING);

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

	private CubeProfile() {
	}

	/** Reads cell values, as the tools do (registered as an MCP read, the user's restrictions applied). */
	interface Cells {
		List<Object> read(List<List<Object>> paths) throws Exception;
	}

	/** What the profile learnt of a dimension: its type, the element to query it on (null: none clear), its elements. */
	record Shape(String name, DimensionMetadataUtil.DimensionTypes type, String total, List<ElementItem> items, Map<Long, ElementItem> byId) {
	}

	static String build(ColibriUser user, Connection connection, IDatabase database, ICube cube, ClientOlapService olap, List<View> views, Cells cells)
			throws Exception {
		return build(user, connection, database, cube, olap, views, cells, Map.of());
	}

	/**
	 * @param localDynamics per dimension the lines on the dynamic elements of single Views the caller may open
	 *            ({@link #localDynamicLines}); they are queried only with their View
	 */
	static String build(ColibriUser user, Connection connection, IDatabase database, ICube cube, ClientOlapService olap, List<View> views, Cells cells,
			Map<String, List<String>> localDynamics) throws Exception {
		ViewUsage usage = usage(database, cube, views);
		Map<String, String> dynamics = dynamicDefinitions(connection);
		Map<String, List<String>> composites = compositeAttributeLines(connection);
		StringBuilder out = new StringBuilder();
		out.append("# Cube ").append(cube.getName()).append('\n');
		out.append("Connection: ").append(OlapLookup.qualifiedName(connection)).append(" (OLAP database ").append(database.getName()).append(")\n");
		Instant modified = cube.getLastModified();
		if (modified != null) {
			out.append("Last loaded: ").append(TIME.format(modified)).append(" (server time)\n");
		}
		int dataUpTo = out.length();
		IDimension[] dimensions = cube.getDimensions();
		out.append("Dimensions, in the order of a cell's coordinates: ");
		List<String> names = new ArrayList<>();
		for (IDimension d : dimensions) {
			names.add(d.getName());
		}
		out.append(String.join(", ", names)).append("\n\n");
		out.append("Generated from the cube's structure, dimension types and names. \"Note\" lines are designers' notes, which may be"
				+ " outdated. Elements appear as \"readable name (element name)\" where the dimension has a name attribute; use the"
				+ " element name in queries.\n");
		if (usage.views() > 0) {
			out.append("\"Views\" parts count how the cube's ").append(usage.views()).append(" saved Views you may open show it (number of Views"
					+ " in brackets): a measure's format there gives its unit (a currency means its values are amounts in it), and the"
					+ " element Views filter a dimension on is the usual one to query.\n");
		}
		List<Shape> shapes = new ArrayList<>();
		for (IDimension d : dimensions) {
			shapes.add(dimension(out, user, connection, database, d, olap, usage, dynamics, localDynamics.getOrDefault(d.getName(), List.of()),
					composites.getOrDefault(d.getName(), List.of())));
		}
		String upTo = dataUpTo(shapes, cells);
		if (upTo != null) {
			out.insert(dataUpTo, upTo);
		}
		return out.toString();
	}

	/**
	 * "Data up to: <date dimension> <last date> …": per TIME dimension the last date with a value, every other dimension at
	 * its total, which tells how far the data reach better than the time of the last write. From the top down, the last
	 * child with a value at each level (a few small reads); null where a dimension has no clear total.
	 */
	static String dataUpTo(List<Shape> shapes, Cells cells) {
		if (shapes.stream().anyMatch(s -> s.total() == null)
				|| shapes.stream().noneMatch(s -> s.type() == DimensionMetadataUtil.DimensionTypes.TIME)) {
			return null;
		}
		String measure = shapes.stream().filter(s -> s.type() == DimensionMetadataUtil.DimensionTypes.MEASURE).map(Shape::total).findFirst().orElse(null);
		List<String> found = new ArrayList<>();
		for (int t = 0; t < shapes.size(); t++) {
			Shape time = shapes.get(t);
			if (time.type() != DimensionMetadataUtil.DimensionTypes.TIME) {
				continue;
			}
			ElementItem current = time.items().stream().filter(e -> e.name().equals(time.total())).findFirst().orElse(null);
			String last = null;
			try {
				while (current != null && !current.children().isEmpty()) {
					List<ElementItem> children = new ArrayList<>();
					for (ClientOlapService.Child c : current.children()) {
						ElementItem child = time.byId().get(c.id());
						if (child != null) {
							children.add(child);
						}
					}
					if (children.isEmpty() || children.size() > 500) {
						break;
					}
					List<List<Object>> paths = new ArrayList<>();
					for (ElementItem child : children) {
						List<Object> path = new ArrayList<>();
						for (int d = 0; d < shapes.size(); d++) {
							path.add(d == t ? child.name() : shapes.get(d).total());
						}
						paths.add(path);
					}
					List<Object> values = cells.read(paths);
					ElementItem next = null;
					for (int i = children.size() - 1; i >= 0; i--) {
						if (values.get(i) instanceof Number n && n.doubleValue() != 0) {
							next = children.get(i);
							break;
						}
					}
					current = next;
					if (next != null) {
						last = next.name();
					}
				}
			} catch (Exception e) {
				last = null;
			}
			if (last != null) {
				found.add(time.name() + " " + last);
			}
		}
		if (found.isEmpty()) {
			return null;
		}
		return "Data up to: " + String.join("; ", found) + " (the latest date with a value" + (measure != null ? " of " + measure : "")
				+ ", every other dimension at its total; \"Last loaded\" is only when the cube was last written)\n";
	}

	/** The cube's saved Views, read for their formats and slices; a View whose layout doesn't parse is left out. */
	private static ViewUsage usage(IDatabase database, ICube cube, List<View> views) throws Exception {
		String measures = null;
		for (IDimension d : cube.getDimensions()) {
			if (new DimensionMetadataUtil(database, d.getName()).getDimensionType() == DimensionMetadataUtil.DimensionTypes.MEASURE) {
				measures = d.getName();
				break;
			}
		}
		ViewUsage usage = new ViewUsage();
		for (View v : views) {
			if (!cube.getName().equals(v.getType()) || v.getComponentXML() == null || v.getComponentXML().isBlank()) {
				continue;
			}
			try {
				usage.add(XMLUtil.stringTojdom(v.getComponentXML()), v.getNumberFormat(), v.getLocale(), measures);
			} catch (Exception e) {
				// a broken layout says nothing
			}
		}
		return usage;
	}

	private static Shape dimension(StringBuilder out, ColibriUser user, Connection connection, IDatabase database, IDimension dim, ClientOlapService olap,
			ViewUsage usage, Map<String, String> dynamics, List<String> localDynamics, List<String> composites) throws Exception {
		DimensionMetadataUtil meta = new DimensionMetadataUtil(database, dim.getName());
		DimensionMetadataUtil.DimensionTypes type = meta.getDimensionType();
		out.append("\n## ").append(dim.getName()).append(" (type ").append(type.name()).append(")\n");
		Object master = meta.getDimensionMetaValues().get(DimensionMetadataUtil.MetaKeys.MASTER.toString());
		if (master != null && !master.toString().isBlank() && RESTRICTION_TYPES.contains(type)) {
			out.append("Key attribute of the type: ").append(master).append('\n');
		}
		ManagedDimension managed = connection.getDimensionByName(dim.getName(), false);
		if (managed != null && managed.getDescription() != null && !managed.getDescription().isBlank()) {
			out.append("Note: ").append(managed.getDescription().trim().replaceAll("\\s+", " ")).append('\n');
		}
		IAttribute nameAttribute = null;
		List<String> attributes = new ArrayList<>();
		for (IAttribute a : dim.getAttributes()) {
			if (a.getName().startsWith(NamingUtil.internalPrefix())) {
				continue;
			}
			attributes.add(a.getName());
			if (nameAttribute == null && "name".equalsIgnoreCase(a.getName())) {
				nameAttribute = a;
			}
		}
		if (!attributes.isEmpty()) {
			out.append("Attributes: ").append(String.join(", ", attributes)).append('\n');
		}
		if (!composites.isEmpty()) {
			out.append("Composite attributes (a View shows one in place of the names; read_attributes gives their values):\n");
			composites.forEach(line -> out.append("- ").append(line).append('\n'));
		}

		List<ElementItem> all = olap.tree(user, connection, dim.getName()).index().items();
		List<ElementItem> items = new ArrayList<>();
		List<String> dynamic = new ArrayList<>();
		Set<Long> dynamicIds = new HashSet<>();
		for (ElementItem e : all) {
			if (e.name().startsWith(DimensionMetadataUtil.DYNPREFIX) || e.name().startsWith(DimensionMetadataUtil.SYNPREFIX)) {
				dynamic.add(e.name());
				dynamicIds.add(e.id());
			}
		}
		for (ElementItem e : all) { // the cube's own elements, with only the cube's own parents (dynamic ones are KJUB's)
			if (!dynamicIds.contains(e.id())) {
				items.add(new ElementItem(e.id(), e.name(), e.type(), e.position(), e.level(),
						e.parents().stream().filter(p -> !dynamicIds.contains(p)).toList(), e.children()));
			}
		}
		long base = items.stream().filter(e -> e.children().isEmpty()).count();
		out.append("Elements: ").append(items.size()).append(" (").append(base).append(" base elements)\n");
		Map<Long, ElementItem> byId = new HashMap<>();
		for (ElementItem e : items) {
			byId.put(e.id(), e);
		}
		Labeller label = new Labeller(dim, nameAttribute);
		long shared = items.stream().filter(e -> e.parents().size() > 1).count();
		long tops = items.stream().filter(e -> e.parents().isEmpty()).count();
		if (shared > 0) {
			out.append("Parallel hierarchies: ").append(shared).append(shared == 1 ? " element has" : " elements have")
					.append(" several parents (").append(tops).append(" top elements); never add up elements of different branches, that counts twice.\n");
		}
		List<ElementItem> topItems = items.stream().filter(e -> e.parents().isEmpty()).toList();
		String total = type == DimensionMetadataUtil.DimensionTypes.MEASURE || tops == 1 ? (topItems.isEmpty() ? null : topItems.get(0).name()) : null;
		if (tops > 1 && type != DimensionMetadataUtil.DimensionTypes.MEASURE) {
			String suggested = suggestedTotal(items, byId);
			String dominant = usage.dominantSlice(dim.getName());
			total = suggested != null ? suggested : dominant != null && byName(items, dominant) ? dominant : null;
			if (suggested != null) {
				out.append("Total for queries: ").append(label.of(suggested))
						.append(" (the top element that covers the most base elements; the other tops are partial views)\n");
			} else if (dominant != null && byName(items, dominant)) {
				out.append("Total for queries: ").append(label.of(dominant)).append(" (the element most Views filter on; the tops are alternative totals)\n");
			}
			String slices = usage.slices(dim.getName(), label::of);
			if (slices != null) {
				out.append("Views filter it on: ").append(slices).append('\n');
			}
		}
		IAttribute format = type == DimensionMetadataUtil.DimensionTypes.MEASURE ? attribute(dim, DimensionMetadataUtil.ATT_MEASUREFORMAT.getName()) : null;
		if (type == DimensionMetadataUtil.DimensionTypes.MEASURE || items.size() <= FULL_LIST) {
			complete(out, items, byId, label, dim, format, type == DimensionMetadataUtil.DimensionTypes.MEASURE ? usage : null);
		} else {
			byLevel(out, items, byId, label);
		}
		meanings(out, dim, items, label);
		if (!dynamic.isEmpty()) {
			out.append("Dynamic elements (defined in KJUB, calculated when read; query them by these names):\n");
			for (int i = 0; i < dynamic.size(); i++) {
				if (i == MAX_DYNAMIC) {
					out.append("- … ").append(dynamic.size() - MAX_DYNAMIC).append(" more\n");
					break;
				}
				String definition = dynamics.get(dynamicKey(dim.getName(), dynamic.get(i)));
				out.append("- ").append(dynamic.get(i)).append(definition != null && !definition.isEmpty() ? ": " + definition : "").append('\n');
			}
		}
		if (!localDynamics.isEmpty()) {
			out.append("Dynamic elements of single Views (usable only with their View: get_view shows them, preview_view takes them with "
					+ "that View as view, run_view runs it; a dashboard's Views and their ids: list_dashboards):\n");
			localDynamics.forEach(l -> out.append(l).append('\n'));
		}
		return new Shape(dim.getName(), type, total, items, byId);
	}

	/**
	 * Per dimension, the lines on the dynamic elements of single Views: the elements with the same owners in one line, the
	 * owners as "View name" and "dashboard name" ({@code owners} per dimension and tree name, in order).
	 */
	static Map<String, List<String>> localDynamicLines(Map<String, Map<String, SortedSet<String>>> owners) {
		Map<String, List<String>> lines = new LinkedHashMap<>();
		owners.forEach((dimension, byName) -> {
			Map<String, List<String>> byOwners = new LinkedHashMap<>();
			byName.forEach((name, who) -> byOwners.computeIfAbsent(String.join(", ", who.stream().limit(6).toList()) + (who.size() > 6 ? ", … (" + who.size() + ")" : ""),
					k -> new ArrayList<>()).add(name));
			List<String> out = new ArrayList<>();
			byOwners.forEach((who, names) -> out.add("- " + String.join(", ", names.subList(0, Math.min(names.size(), MAX_DYNAMIC)))
					+ (names.size() > MAX_DYNAMIC ? ", … " + names.size() : "") + ": " + who));
			lines.put(dimension, out);
		});
		return lines;
	}

	static String dynamicKey(String dimension, String treeName) {
		return dimension + '\u0000' + treeName;
	}

	/**
	 * What the connection's global dynamic elements compute, by dimension and tree name ({@link #dynamicKey}), read in a
	 * transaction of its own (the tools run without one). Empty when they can't be read: the profile then lists names only.
	 */
	static Map<String, String> dynamicDefinitions(Connection connection) {
		if (connection == null || connection.getId() == null) {
			return Map.of();
		}
		try {
			return QuarkusTransaction.requiringNew().call(() -> {
				var em = Arc.container().instance(EntityManager.class).get();
				Connection stored = em.find(Connection.class, connection.getId());
				Map<String, String> result = new HashMap<>();
				if (stored != null) {
					for (ManagedDimension md : stored.getDimensions()) {
						for (DynamicElement de : md.getDynamicElements()) {
							if (de.getView() == null && !Boolean.FALSE.equals(de.getActive())) {
								List<String[]> parts = new ArrayList<>();
								for (ElementAccess ea : de.getElementFilters()) {
									if (!Boolean.FALSE.equals(ea.getActive())) {
										parts.add(new String[] { ea.getValue(), ea.getWeight() != null ? String.valueOf(ea.getWeight()) : null });
									}
								}
								result.put(dynamicKey(md.getName(), de.getTreeName()),
										definition(de.getType(), de.getOperation(), de.getDescription(), de.getScript(), parts));
							}
						}
					}
				}
				return result;
			});
		} catch (Exception e) {
			return Map.of();
		}
	}

	/**
	 * Per dimension of the connection a line on each active composite attribute: its name, how it shows (one label of
	 * which pieces, joined by what; or one column per piece) and its description. Read in a transaction of its own, as
	 * {@link #dynamicDefinitions}; empty when they can't be read.
	 */
	static Map<String, List<String>> compositeAttributeLines(Connection connection) {
		if (connection == null || connection.getId() == null) {
			return Map.of();
		}
		try {
			return QuarkusTransaction.requiringNew().call(() -> {
				var em = Arc.container().instance(EntityManager.class).get();
				Connection stored = em.find(Connection.class, connection.getId());
				Map<String, List<String>> result = new HashMap<>();
				if (stored != null) {
					for (ManagedDimension md : stored.getDimensions()) {
						for (ManagedAttribute ma : md.getSyntheticAttributes()) {
							if (!Boolean.FALSE.equals(ma.getActive())) {
								result.computeIfAbsent(md.getName(), k -> new ArrayList<>()).add(compositeLine(ma));
							}
						}
					}
				}
				return result;
			});
		} catch (Exception e) {
			return Map.of();
		}
	}

	/** "Product sheet (id 7): columns Product (the element's name), Article number, kWp — description". */
	static String compositeLine(ManagedAttribute ma) {
		List<String> pieces = new ArrayList<>();
		boolean multi = Boolean.TRUE.equals(ma.getMultiColumn());
		for (AttributePiece p : CompositeAttributes.pieces(ma.getXml())) {
			String attribute = p.getValue() == null || p.getValue().isBlank() ? "the element's name" : p.getValue();
			String label = p.getLabel() != null && !p.getLabel().isBlank() && !p.getLabel().equals(p.getValue()) ? p.getLabel() : null;
			String piece = multi && label != null ? label + " (" + attribute + ")" : attribute;
			if (p.getDateOutputFormat() != null || p.getDateInputFormat() != null) {
				piece += " as a date " + (p.getDateOutputFormat() != null ? p.getDateOutputFormat() : "dd.MM.yyyy");
			}
			pieces.add(piece);
		}
		String delimiter = ma.getDelimiter() == null || ma.getDelimiter().isEmpty() ? " " : ma.getDelimiter();
		StringBuilder line = new StringBuilder(ma.getName()).append(" (id ").append(ma.getId()).append("): ");
		if (multi) {
			line.append("columns ").append(String.join(", ", pieces));
		} else {
			line.append("one label of ").append(String.join(" + ", pieces)).append(", joined by \"").append(delimiter).append('"');
		}
		if (ma.getDescription() != null && !ma.getDescription().isBlank()) {
			line.append(" — ").append(ma.getDescription().strip().replaceAll("\\s+", " "));
		}
		return line.toString();
	}

	/**
	 * One line on what a dynamic element computes: its description, and for an Element Selection or Composition its
	 * elements with their weights, for a SCRIPT the formula (without comment lines) and the elements it uses.
	 *
	 * @param elements per selected element its name and weight (null: 1)
	 */
	static String definition(DynamicType type, IElement.ElementOperation operation, String description, String script, List<String[]> elements) {
		List<String> out = new ArrayList<>();
		if (description != null && !description.isBlank()) {
			out.add(description.strip().replaceAll("\\s*\\R\\s*", " ").replaceAll("[.\\s]+$", ""));
		}
		String label = type != null ? type.getLabel() : "Dynamic element";
		List<String> names = new ArrayList<>();
		for (String[] e : elements) {
			if (e[0] == null || e[0].isBlank()) {
				continue;
			}
			double w = e[1] == null ? 1 : Double.parseDouble(e[1]);
			names.add(w == 1 ? e[0] : (w == -1 ? "−" + e[0] : w + " × " + e[0]));
		}
		if (operation == IElement.ElementOperation.SCRIPT) {
			String formula = script == null ? "" : Arrays.stream(script.split("\\R")).map(String::strip)
					.filter(l -> !l.isEmpty() && !l.startsWith("//")).reduce((a, b) -> a + "; " + b).orElse("");
			out.add("Formula `" + formula + "` over " + String.join(", ", names)
					+ " (each a variable named as the element, spaces as _; computed from the summed values of every cell)");
		} else if (type == DynamicType.EXPLICIT || type == DynamicType.COMPOSITION) {
			String op = operation == null || operation == IElement.ElementOperation.SUM ? "" : " (" + operation.name() + ")";
			out.add(label + op + " of " + String.join(", ", names));
		} else {
			out.add(label + (operation != null && operation != IElement.ElementOperation.SUM ? ", " + operation.name() : ""));
		}
		return String.join(". ", out);
	}

	/**
	 * Every element: a consolidated one with its formula, a base element on its own only where no formula names it; a
	 * measure with its number format.
	 */
	private static void complete(StringBuilder out, List<ElementItem> items, Map<Long, ElementItem> byId, Labeller label, IDimension dim, IAttribute format,
			ViewUsage usage) {
		Set<Long> named = new HashSet<>();
		for (ElementItem e : items) {
			e.children().forEach(c -> named.add(c.id()));
		}
		for (ElementItem e : items) {
			String shown = usage == null ? null : usage.formats(e.name());
			if (e.children().isEmpty() && named.contains(e.id()) && format == null && shown == null) {
				continue;
			}
			out.append("- ").append(label.of(e.name()));
			String f = format == null ? null : attributeText(dim, e.name(), format);
			if (f != null) {
				out.append(" [format ").append(f).append(']');
			}
			if (!e.children().isEmpty()) {
				out.append(" = ");
				boolean first = true;
				for (ClientOlapService.Child c : e.children()) {
					ElementItem child = byId.get(c.id());
					String name = child != null ? label.of(child.name()) : "?";
					double w = c.weight();
					if (w == 1.0) {
						out.append(first ? "" : " + ").append(name);
					} else if (w == -1.0) {
						out.append(first ? "- " : " - ").append(name);
					} else {
						out.append(first ? "" : " + ").append(w).append(" × ").append(name);
					}
					first = false;
				}
			}
			if (shown != null) {
				out.append(" — Views: ").append(shown);
			}
			String inherited = usage == null || usage.currency(e.name()) != null ? null : inheritedCurrency(e, byId, usage);
			if (inherited != null) {
				out.append(" — an amount in ").append(inherited);
			}
			out.append('\n');
		}
	}

	/** Levels from the top: how many elements each has, with samples. */
	private static void byLevel(StringBuilder out, List<ElementItem> items, Map<Long, ElementItem> byId, Labeller label) {
		Map<Integer, List<ElementItem>> levels = new LinkedHashMap<>();
		Map<Long, Integer> depth = new HashMap<>();
		List<ElementItem> current = items.stream().filter(e -> e.parents().isEmpty()).toList();
		if (current.isEmpty()) { // every element has a parent (a cycle through dynamic elements): start at the highest
			int top = items.stream().mapToInt(ElementItem::level).max().orElse(0);
			current = items.stream().filter(e -> e.level() == top).toList();
		}
		int d = 0;
		while (!current.isEmpty() && d < MAX_DEPTH) {
			levels.put(d, current);
			List<ElementItem> next = new ArrayList<>();
			for (ElementItem e : current) {
				depth.putIfAbsent(e.id(), d);
				for (ClientOlapService.Child c : e.children()) {
					ElementItem child = byId.get(c.id());
					if (child != null && !depth.containsKey(child.id())) {
						depth.put(child.id(), d + 1);
						next.add(child);
					}
				}
			}
			current = next;
			d++;
		}
		for (Map.Entry<Integer, List<ElementItem>> level : levels.entrySet()) {
			List<ElementItem> list = level.getValue();
			out.append("- Level ").append(level.getKey() + 1).append(" from the top: ").append(list.size()).append(list.size() == 1 ? " element" : " elements");
			out.append(", e.g. ");
			List<String> samples = new ArrayList<>();
			for (ElementItem e : list.subList(0, Math.min(SAMPLES, list.size()))) {
				samples.add(label.of(e.name()));
			}
			out.append(String.join("; ", samples)).append('\n');
		}
		if (!current.isEmpty()) {
			out.append("- … deeper levels not shown\n");
		}
	}

	/**
	 * Among several top elements the one covering clearly the most base elements: at least 90 % of them and more than
	 * any other top; null when tops overlap like alternative totals (then the notes must say which to use).
	 */
	static String suggestedTotal(List<ElementItem> items, Map<Long, ElementItem> byId) {
		long bases = items.stream().filter(e -> e.children().isEmpty()).count();
		String best = null;
		long bestCount = -1;
		long second = -1;
		for (ElementItem top : items) {
			if (!top.parents().isEmpty()) {
				continue;
			}
			Set<Long> seen = new HashSet<>();
			ArrayDeque<ElementItem> todo = new ArrayDeque<>();
			todo.add(top);
			long count = 0;
			while (!todo.isEmpty()) {
				ElementItem e = todo.poll();
				if (!seen.add(e.id())) {
					continue;
				}
				if (e.children().isEmpty()) {
					count++;
				}
				for (ClientOlapService.Child c : e.children()) {
					ElementItem child = byId.get(c.id());
					if (child != null) {
						todo.add(child);
					}
				}
			}
			if (count > bestCount) {
				second = bestCount;
				bestCount = count;
				best = top.name();
			} else if (count > second) {
				second = count;
			}
		}
		return best != null && bestCount > second && bestCount >= bases * 0.9 ? best : null;
	}

	/** Meanings at most listed per dimension. */
	static final int MEANINGS = 100;

	/** The elements' meanings ({@link DimensionMetadataUtil#ATT_MEANING}), where the ETL gives them. */
	private static void meanings(StringBuilder out, IDimension dim, List<ElementItem> items, Labeller label) {
		IAttribute meaning = attribute(dim, DimensionMetadataUtil.ATT_MEANING.getName());
		if (meaning == null) {
			return;
		}
		List<String> lines = new ArrayList<>();
		for (ElementItem e : items) {
			String text = attributeText(dim, e.name(), meaning);
			if (text != null) {
				if (lines.size() == MEANINGS) {
					lines.add("- … more elements have a meaning; find_elements shows them");
					break;
				}
				lines.add("- " + label.of(e.name()) + ": " + text.replaceAll("\\s+", " "));
			}
		}
		if (!lines.isEmpty()) {
			out.append("Meanings (given by the designers, for elements whose names don't say it):\n");
			lines.forEach(l -> out.append(l).append('\n'));
		}
	}

	/** "€ like Total": the currency of a consolidation the element is a part of (weight ±1), where its Views show one. */
	private static String inheritedCurrency(ElementItem e, Map<Long, ElementItem> byId, ViewUsage usage) {
		for (Long p : e.parents()) {
			ElementItem parent = byId.get(p);
			if (parent == null || parent.children().stream().noneMatch(c -> c.id() == e.id() && Math.abs(c.weight()) == 1.0)) {
				continue;
			}
			String currency = usage.currency(parent.name());
			if (currency != null) {
				return currency + " like " + parent.name();
			}
		}
		return null;
	}

	private static boolean byName(List<ElementItem> items, String name) {
		return items.stream().anyMatch(e -> e.name().equals(name));
	}

	static IAttribute attribute(IDimension dim, String name) {
		try {
			for (IAttribute a : dim.getAttributes()) {
				if (a.getName().equals(name)) {
					return a;
				}
			}
		} catch (Exception e) {
			// none
		}
		return null;
	}

	static String attributeText(IDimension dim, String element, IAttribute attribute) {
		try {
			String v = ElementNames.attributeText(dim.getElementByName(element), attribute);
			return v.isEmpty() ? null : v;
		} catch (Exception ex) {
			return null;
		}
	}

	/** An element as the profile shows it: its name attribute's value with the element name, or the name alone. */
	private static final class Labeller {
		private final IDimension dimension;
		private final IAttribute nameAttribute;

		Labeller(IDimension dimension, IAttribute nameAttribute) {
			this.dimension = dimension;
			this.nameAttribute = nameAttribute;
		}

		String of(String name) {
			if (nameAttribute == null) {
				return name;
			}
			try {
				IElement e = dimension.getElementByName(name);
				String text = ElementNames.attributeText(e, nameAttribute);
				return text.isEmpty() || text.equals(name) ? name : text + " (" + name + ")";
			} catch (Exception ex) {
				return name;
			}
		}
	}
}

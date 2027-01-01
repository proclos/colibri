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

package com.proclos.colibriweb.rest.etl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.util.NumberText;

/**
 * The dry run of a {@code Cube} load for the ETL MCP server (plan ai-mcp-integration §6.3): the load's settings
 * ({@link CubeLoadSpec}), the rows of its source as the load would map them ({@link #add}), and the comparison with the target
 * database ({@link #report}). Kept free of OLAP calls: the caller reads the dimensions into {@link Target}s.
 */
final class CubeLoadCheck {

	/** Distinct values per dimension column are kept up to this many. */
	static final int DISTINCT_CAP = 200_000;
	/** Coordinates are followed up to this many distinct ones (duplicates, cells). */
	static final int TUPLE_CAP = 2_000_000;
	private static final int EXAMPLES = 8;

	/** A dimension of the target database: element name → consolidated, its type, a few base elements as examples. */
	record Target(String name, Map<String, Boolean> elements, String type, List<String> baseExamples) {
	}

	/** The cube as it exists (null: not yet). */
	record Cube(String name, List<String> dimensions) {
	}

	private final CubeLoadSpec spec;
	private final List<String> header;
	/** Index of each dimension column in the row → the dimension's name as the load gives it. */
	private final Map<Integer, String> dimensionColumns = new LinkedHashMap<>();
	private final List<String> mappedButMissing = new ArrayList<>();
	private final int valueColumn;
	private final List<Integer> otherColumns = new ArrayList<>();
	/** Per dimension column: value → rows. */
	private final Map<Integer, Map<String, Long>> values = new HashMap<>();
	private final Set<Integer> overflow = new HashSet<>();
	private final Set<List<String>> tuples = new HashSet<>();
	private boolean tuplesOverflow;
	private long rows;
	private long numbers;
	private long empty;
	private final List<String> notNumeric = new ArrayList<>();
	private long notNumericCount;
	private BigDecimal total = BigDecimal.ZERO;
	/** What {@link #report} found. */
	private final List<String> problems = new ArrayList<>();
	private final List<String> notes = new ArrayList<>();
	private final List<EtlPayloads.CheckedColumn> columns = new ArrayList<>();

	CubeLoadCheck(CubeLoadSpec spec, List<String> header) {
		this.spec = spec;
		this.header = List.copyOf(header);
		this.valueColumn = header.size() - 1;
		dimensionColumns.putAll(spec.dimensionColumns(this.header));
		if (!spec.mapping().isEmpty()) {
			List<String> inputs = this.header.subList(0, Math.max(valueColumn, 0)).stream().map(h -> h.toLowerCase(Locale.ROOT)).toList();
			spec.mapping().keySet().stream().filter(m -> !inputs.contains(m.toLowerCase(Locale.ROOT))).forEach(mappedButMissing::add);
			for (int i = 0; i < valueColumn; i++) {
				if (!dimensionColumns.containsKey(i)) {
					otherColumns.add(i);
				}
			}
		}
		for (int i : dimensionColumns.keySet()) {
			values.put(i, new HashMap<>());
		}
	}

	/** The dimensions the source fills, by the load's names, in the order of the columns. */
	List<String> dimensions() {
		return new ArrayList<>(dimensionColumns.values());
	}

	void add(List<?> row) {
		rows++;
		List<String> tuple = tuplesOverflow ? null : new ArrayList<>(dimensionColumns.size());
		for (Map.Entry<Integer, String> d : dimensionColumns.entrySet()) {
			Object v = d.getKey() < row.size() ? row.get(d.getKey()) : null;
			String text = v == null ? "" : v.toString().trim();
			if (!overflow.contains(d.getKey())) {
				Map<String, Long> m = values.get(d.getKey());
				m.merge(text, 1L, Long::sum);
				if (m.size() > DISTINCT_CAP) {
					overflow.add(d.getKey());
					m.clear();
				}
			}
			if (tuple != null) {
				tuple.add(text);
			}
		}
		if (tuple != null) {
			tuples.add(tuple);
			if (tuples.size() > TUPLE_CAP) {
				tuplesOverflow = true;
				tuples.clear();
			}
		}
		Object v = valueColumn >= 0 && valueColumn < row.size() ? row.get(valueColumn) : null;
		String text = v == null ? "" : v.toString().trim();
		if (text.isEmpty()) {
			empty++;
			return;
		}
		BigDecimal n = v instanceof Number num ? decimal(num) : NumberText.parse(text);
		if (n == null) {
			notNumericCount++;
			if (notNumeric.size() < 3) {
				notNumeric.add(text.length() > 40 ? text.substring(0, 40) + "…" : text);
			}
			return;
		}
		numbers++;
		total = total.add(n);
	}

	private static BigDecimal decimal(Number n) {
		try {
			return n instanceof BigDecimal b ? b : new BigDecimal(n.toString());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	long rows() {
		return rows;
	}

	/**
	 * The report: {@code targets} by the dimension's name in lower case (missing: no such dimension), {@code cube} the
	 * existing cube or null, {@code complete} whether every row was read.
	 */
	String report(Map<String, Target> targets, Cube cube, boolean complete, String stoppedBy) {
		problems.clear();
		notes.clear();
		columns.clear();
		StringBuilder dims = new StringBuilder();
		for (String m : mappedButMissing) {
			problems.add("cube/dimensions maps the column " + m + ", which the source doesn't have");
		}
		boolean lenient = "mapToDefault".equals(spec.defaultType()) || "createUnderDefault".equals(spec.defaultType());
		for (Map.Entry<Integer, String> d : dimensionColumns.entrySet()) {
			String column = header.get(d.getKey());
			Target t = targets.get(d.getValue().toLowerCase(Locale.ROOT));
			EtlPayloads.CheckedColumn checked = new EtlPayloads.CheckedColumn();
			checked.column = column;
			checked.dimension = d.getValue();
			checked.exists = t != null;
			columns.add(checked);
			dims.append("- column ").append(column);
			if (!column.equalsIgnoreCase(d.getValue())) {
				dims.append(" → dimension ").append(d.getValue());
			}
			if (t == null) {
				dims.append(": **no such dimension** in the database\n");
				problems.add("dimension " + d.getValue() + " doesn't exist (run its dimension load first, or the column is no dimension: map the "
						+ "dimension columns with cube/dimensions)");
				continue;
			}
			dims.append(t.type() != null && !"NORMAL".equals(t.type()) ? " [" + t.type() + "]" : "");
			if (overflow.contains(d.getKey())) {
				dims.append(": more than ").append(DISTINCT_CAP).append(" distinct values, not compared\n");
				continue;
			}
			Map<String, Long> v = values.get(d.getKey());
			Map<String, Long> unknown = new LinkedHashMap<>();
			Map<String, Long> caseOnly = new LinkedHashMap<>();
			Map<String, Long> consolidated = new LinkedHashMap<>();
			Map<String, String> lower = new HashMap<>();
			t.elements().keySet().forEach(e -> lower.putIfAbsent(e.toLowerCase(Locale.ROOT), e));
			v.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).forEach(e -> {
				Boolean cons = t.elements().get(e.getKey());
				if (cons == null) {
					String other = lower.get(e.getKey().toLowerCase(Locale.ROOT));
					if (other != null) {
						caseOnly.put(e.getKey(), e.getValue());
						cons = t.elements().get(other);
					} else {
						unknown.put(e.getKey(), e.getValue());
						return;
					}
				}
				if (Boolean.TRUE.equals(cons)) {
					consolidated.put(e.getKey(), e.getValue());
				}
			});
			dims.append(": ").append(v.size()).append(" distinct values");
			checked.values = v.size();
			checked.unknown = values(unknown);
			checked.consolidated = values(consolidated);
			checked.caseOnly = values(caseOnly);
			checked.baseExamples = unknown.isEmpty() ? null : t.baseExamples();
			if (unknown.isEmpty() && consolidated.isEmpty()) {
				dims.append(", all base elements");
			}
			dims.append('\n');
			if (!unknown.isEmpty()) {
				long r = unknown.values().stream().mapToLong(Long::longValue).sum();
				dims.append("  - not elements: ").append(unknown.size()).append(" values in ").append(r).append(" rows: ").append(examples(unknown)).append('\n');
				dims.append("  - the dimension's base elements look like: ").append(String.join(", ", t.baseExamples())).append('\n');
				if (lenient) {
					notes.add(d.getValue() + ": " + unknown.size() + " values that are no elements go "
							+ ("mapToDefault".equals(spec.defaultType()) ? "to" : "below") + " the default element " + spec.defaultElement());
				} else {
					problems.add(d.getValue() + ": " + unknown.size() + " values that are no elements; their " + r + " rows are not written ("
							+ spec.defaultType() + ")");
				}
			}
			if (!caseOnly.isEmpty()) {
				dims.append("  - differ from an element only in upper/lower case: ").append(examples(caseOnly)).append('\n');
			}
			if (!consolidated.isEmpty()) {
				long r = consolidated.values().stream().mapToLong(Long::longValue).sum();
				dims.append("  - consolidated elements: ").append(consolidated.size()).append(" values in ").append(r).append(" rows: ")
						.append(examples(consolidated)).append('\n');
				if ("delete".equals(spec.mode())) {
					// a delete clears every cell below a consolidated coordinate: intended
				} else if ("disabled".equals(spec.splash())) {
					problems.add(d.getValue() + ": " + r + " rows address consolidated elements; with splash disabled they are not written");
				}
			}
		}
		// the cube
		StringBuilder cubeText = new StringBuilder();
		List<String> loadDims = dimensions();
		if (cube == null) {
			cubeText.append("Cube ").append(spec.cube()).append(" doesn't exist: the load creates it with the dimensions ").append(loadDims).append(".\n");
		} else {
			cubeText.append("Cube ").append(cube.name()).append(" exists with the dimensions ").append(cube.dimensions()).append(".\n");
			List<String> cubeLower = cube.dimensions().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
			List<String> notInCube = loadDims.stream().filter(s -> !cubeLower.contains(s.toLowerCase(Locale.ROOT))).toList();
			if ("delete".equals(spec.mode())) {
				if (!notInCube.isEmpty()) {
					problems.add("columns for dimensions the cube doesn't have: " + notInCube);
				}
			} else if (loadDims.size() != cube.dimensions().size()) {
				problems.add("the source fills " + loadDims.size() + " dimensions, the cube has " + cube.dimensions().size()
						+ ": the load switches to mode create and recreates the cube with " + loadDims);
			} else if (!notInCube.isEmpty()) {
				problems.add("dimensions not in the existing cube: " + notInCube + " (mode create recreates the cube)");
			}
		}
		// the value column
		StringBuilder value = new StringBuilder();
		value.append("Value column ").append(valueColumn >= 0 ? header.get(valueColumn) : "(none)").append(" (the last): ").append(numbers)
				.append(" numbers, total ").append(total.stripTrailingZeros().toPlainString());
		if (empty > 0) {
			value.append(", ").append(empty).append(" empty");
		}
		if (notNumericCount > 0) {
			value.append(", ").append(notNumericCount).append(" not numeric (").append(String.join(", ", notNumeric)).append(")");
			notes.add(notNumericCount + " values are not numbers: written only to string cells (a string element), else as 0");
		}
		value.append(".\n");
		// other columns, drill-through
		StringBuilder other = new StringBuilder();
		List<String> others = otherColumns.stream().map(header::get).toList();
		if (!others.isEmpty()) {
			if (spec.drillthrough()) {
				other.append("Other columns, stored with the drill-through rows: ").append(others).append(".\n");
			} else {
				other.append("Other columns, not loaded: ").append(others)
						.append(". References outside the dimensions (order or booking numbers, texts) are candidates for drill-through.\n");
			}
		}
		if (spec.drillthrough() && !spec.drillIds()) {
			problems.add("drill-through without ids=\"true\": element names in drill-through tables are deprecated");
		}
		if (spec.sourceFormat() != null) {
			notes.add("the source is read as a tree (format " + spec.sourceFormat() + "); this check reads it as rows");
		}
		// summary
		StringBuilder out = new StringBuilder();
		out.append("# Check of the cube load").append(spec.loadName() != null ? " " + spec.loadName() : "").append("\n\n");
		out.append(rows).append(" rows ").append(complete ? "(all there are)" : "read (" + stoppedBy + "; the figures are of these rows)");
		if (!tuplesOverflow) {
			out.append(", ").append(tuples.size()).append(" cells");
			if (tuples.size() < rows) {
				out.append(" (").append(rows - tuples.size()).append(" rows share coordinates with another; the load sums them")
						.append("insert".equals(spec.mode()) ? ", except in mode insert, where the last one wins" : "").append(')');
			}
		}
		out.append(". Mode ").append(spec.mode()).append(", unknown elements: ").append(spec.defaultType())
				.append(spec.defaultElement() != null && !spec.defaultElement().isEmpty() ? " (" + spec.defaultElement() + ")" : "")
				.append(", splash ").append(spec.splash()).append(", drill-through ")
				.append(spec.drillthrough() ? (spec.drillIds() ? "on, with ids" : "on, with names") : "off").append(".\n\n");
		if (problems.isEmpty()) {
			out.append("**No problems found.**\n\n");
		} else {
			out.append("**Problems:**\n\n");
			problems.forEach(p -> out.append("- ").append(p).append('\n'));
			out.append('\n');
		}
		if (!notes.isEmpty()) {
			out.append("Notes:\n\n");
			notes.forEach(n -> out.append("- ").append(n).append('\n'));
			out.append('\n');
		}
		out.append("## Dimensions\n\n").append(dims).append('\n');
		out.append("## Cube\n\n").append(cubeText).append('\n');
		out.append("## Values\n\n").append(value);
		if (!other.isEmpty()) {
			out.append('\n').append(other);
		}
		return out.toString();
	}

	/** The outcome of the last {@link #report}, with its text. */
	EtlPayloads.LoadCheck result(String report, boolean complete) {
		EtlPayloads.LoadCheck r = new EtlPayloads.LoadCheck();
		r.cube = spec.cube();
		r.ok = problems.isEmpty();
		r.complete = complete;
		r.problems = problems;
		r.notes = notes;
		r.rows = rows;
		r.cells = tuplesOverflow ? null : (long) tuples.size();
		r.total = total;
		r.columns = columns;
		r.report = report;
		return r;
	}

	private static EtlPayloads.CheckedValues values(Map<String, Long> found) {
		if (found.isEmpty()) {
			return null;
		}
		EtlPayloads.CheckedValues v = new EtlPayloads.CheckedValues();
		v.count = found.size();
		v.rows = found.values().stream().mapToLong(Long::longValue).sum();
		v.examples = found.keySet().stream().limit(EXAMPLES).toList();
		return v;
	}

	private static String examples(Map<String, Long> values) {
		StringBuilder s = new StringBuilder();
		int n = 0;
		for (Map.Entry<String, Long> e : values.entrySet()) {
			if (n++ == EXAMPLES) {
				s.append(", …");
				break;
			}
			if (n > 1) {
				s.append(", ");
			}
			s.append(e.getKey().isEmpty() ? "(empty)" : e.getKey()).append(" (").append(e.getValue()).append(')');
		}
		return s.toString();
	}
}

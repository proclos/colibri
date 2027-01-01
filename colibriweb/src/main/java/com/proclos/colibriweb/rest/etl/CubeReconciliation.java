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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.util.NumberText;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Errors;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Compares a cube load's source with the cube's base cells, summed per measure and, if asked, per element of one more
 * dimension: {@code POST …/loads/{name}/reconcile} and the ETL MCP server's {@code reconcile_cube}. Reads only, each side
 * as an execution of its own; not in a transaction, as {@link DataResource}. What the caller may read is checked where the
 * project is looked up and in {@link DataResource#readRows}.
 */
@ApplicationScoped
public class CubeReconciliation {

	/** Rows read from the source and from the cube at most, also the default. */
	public static final int MAX_ROWS = 5_000_000;
	private static final int DEFAULT_SECONDS = 300;
	private static final int MAX_SECONDS = 600;

	@Inject
	EtlRestSupport support;

	@Inject
	DataResource data;

	/** One group: its elements (in the order of the dimensions grouped by) and the sums; {@code source} or {@code cube} null: not there. */
	public record Group(List<String> key, BigDecimal source, BigDecimal cube) {
		public BigDecimal difference() {
			return (cube == null ? BigDecimal.ZERO : cube).subtract(source == null ? BigDecimal.ZERO : source);
		}

		boolean agrees() {
			BigDecimal tolerance = (source == null ? BigDecimal.ONE : source.abs().max(BigDecimal.ONE)).multiply(new BigDecimal("0.000001"));
			return difference().abs().compareTo(tolerance) <= 0;
		}
	}

	/** The source's groups that differ (largest difference first) and agree, and the groups only in the cube; totals of the source's groups in both. */
	public record Comparison(List<Group> differing, List<Group> agreeing, List<Group> onlyInCube, BigDecimal sourceTotal, BigDecimal cubeTotal,
			BigDecimal onlyInCubeTotal) {
	}

	/** One side's read; not {@code complete}: the row limit, the time limit or an error ended it. */
	public record Read(Long execution, int rows, boolean complete, String error) {
	}

	public record Result(String cube, String measureDimension, List<String> groupedBy, Read sourceRead, Read cubeRead, Comparison comparison) {
	}

	private record Target(List<String> dimensions, String measure) {
	}

	public Result reconcile(String project, String name, String by, Map<String, String> variables, Integer maxRows, Integer timeoutSeconds) throws Exception {
		CubeLoadSpec spec = spec(project, name);
		int rows = maxRows == null || maxRows <= 0 ? MAX_ROWS : Math.min(maxRows, MAX_ROWS);
		int seconds = timeoutSeconds == null || timeoutSeconds <= 0 ? DEFAULT_SECONDS : Math.min(timeoutSeconds, MAX_SECONDS);
		Target target = QuarkusTransaction.requiringNew().call(() -> target(database(project, spec), spec.cube()));
		List<String> groupedBy = new ArrayList<>();
		if (target.measure() != null) {
			groupedBy.add(target.measure());
		}
		if (by != null && !by.isBlank()) {
			String dimension = target.dimensions().stream().filter(d -> d.equalsIgnoreCase(by.trim())).findFirst()
					.orElseThrow(() -> EtlApiException.badRequest("Cube " + spec.cube() + " has no dimension " + by + "; it has " + target.dimensions()));
			if (!dimension.equals(target.measure())) {
				groupedBy.add(dimension);
			}
		}
		Sums source = new Sums(groupedBy, true, spec);
		Read sourceRead = read("source", source, readSource(project, spec, variables, rows, seconds, source));
		// the cube's base cells, through a Cube extract that is not stored
		EtlPayloads.AdhocDataRequest cells = new EtlPayloads.AdhocDataRequest();
		cells.xml = "<extract name=\"reconcile\" type=\"Cube\"><connection nameref=\"" + xmlAttribute(spec.connection()) + "\" />"
				+ "<query celltype=\"only_numeric\" ignoreEmptyCells=\"true\" defaultMode=\"onlyBases\"><cube name=\"" + xmlAttribute(spec.cube())
				+ "\" /></query></extract>";
		Sums cube = new Sums(groupedBy, false, spec);
		Read cubeRead = read("cube", cube, data.readOwn(project, cells, rows, seconds, cube));
		return new Result(spec.cube(), target.measure(), groupedBy, sourceRead, cubeRead, compare(source.sums, cube.sums));
	}

	/** Sums the rows of a read per group. */
	private static final class Sums implements DataResource.RowSink {
		private final Map<List<String>, BigDecimal> sums = new HashMap<>();
		private final List<String> groupedBy;
		private final boolean ofSource;
		private final CubeLoadSpec spec;
		private int[] index;

		Sums(List<String> groupedBy, boolean ofSource, CubeLoadSpec spec) {
			this.groupedBy = groupedBy;
			this.ofSource = ofSource;
			this.spec = spec;
		}

		@Override
		public void header(Row template) {
			List<String> names = template.getColumnNames();
			Map<Integer, String> mapped = ofSource ? spec.dimensionColumns(names) : null;
			ToIntFunction<String> column = dimension -> {
				for (int i = 0; i < names.size(); i++) {
					if (dimension.equalsIgnoreCase(mapped != null ? mapped.get(i) : names.get(i))) {
						return i;
					}
				}
				return -1;
			};
			index = groupedBy.stream().mapToInt(column).toArray();
		}

		@Override
		public void row(Row row) {
			addGroup(sums, values(row), index);
		}
	}

	private static Read read(String what, Sums sums, DataResource.RowsRead read) {
		EtlPayloads.Execution e = read.execution();
		boolean failed = e.errors != null && e.errors > 0 && !read.timedOut() && !read.truncated();
		if (sums.index == null || (failed && read.rows() == 0)) {
			throw EtlApiException.conflict("The " + what + " could not be read: " + (read.timedOut() ? "stopped by the time limit" : e.firstError != null ? e.firstError : "no rows") + " (execution " + e.id + ")");
		}
		String error = read.timedOut() ? "stopped by the time limit" : read.truncated() ? "stopped by the row limit" : failed ? e.firstError : null;
		return new Read(e.id, read.rows(), !failed && !read.timedOut() && !read.truncated(), error);
	}

	private static Target target(IDatabase database, String name) {
		ICube cube = database == null ? null : database.getCubeByName(name);
		if (cube == null) {
			throw EtlApiException.conflict("Cube " + name + " doesn't exist: run the load first");
		}
		List<String> dimensions = Arrays.stream(cube.getDimensions()).map(IDimension::getName).toList();
		String measure = dimensions.stream()
				.filter(d -> new DimensionMetadataUtil(database, d).getDimensionType() == DimensionMetadataUtil.DimensionTypes.MEASURE).findFirst().orElse(null);
		return new Target(dimensions, measure);
	}

	/** The settings of a stored Cube load. */
	public CubeLoadSpec spec(String project, String name) {
		if (name == null || name.isBlank()) {
			throw EtlApiException.badRequest("Give the name of a stored Cube load, or its xml");
		}
		return parse(QuarkusTransaction.requiringNew().call(() -> support.component(support.project(project), Scope.loads, name).getComponentXML()));
	}

	public static CubeLoadSpec parse(String xml) {
		try {
			return CubeLoadSpec.parse(xml);
		} catch (IllegalArgumentException e) {
			throw EtlApiException.badRequest(e.getMessage());
		}
	}

	/** Reads the load's source, an extract or a transform of the project. */
	public DataResource.RowsRead readSource(String project, CubeLoadSpec spec, Map<String, String> variables, int rows, int seconds,
			DataResource.RowSink sink) throws Exception {
		if (spec.source() == null || spec.source().isBlank()) {
			throw EtlApiException.conflict("The load names no source.");
		}
		Scope scope = QuarkusTransaction.requiringNew().call(() -> {
			Project p = support.project(project);
			for (Scope s : List.of(Scope.extracts, Scope.transforms)) {
				if (support.findComponent(p, s, spec.source()) != null) {
					return s;
				}
			}
			throw EtlApiException.conflict("The load's source " + spec.source() + " is no extract or transform of project " + project + ".");
		});
		return data.readRows(project, scope.name(), spec.source(), null, variables, rows, seconds, sink);
	}

	/** The OLAP database the load writes to, null if it doesn't exist yet; called in a transaction. */
	public IDatabase database(String project, CubeLoadSpec spec) {
		Project p = support.project(project);
		var component = spec.connection() == null || spec.connection().isBlank() ? null : support.findComponent(p, Scope.connections, spec.connection());
		if (!(component instanceof Connection c) || !c.isOlap()) {
			throw EtlApiException.conflict("The load's connection " + spec.connection() + " is no OLAP connection of project " + project + ".");
		}
		try {
			return c.getDatabase();
		} catch (Exception e) {
			throw EtlApiException.conflict("The OLAP database of " + c.getName() + " is not readable: " + Errors.describe(e));
		}
	}

	/** Adds a row's number (its last column) to the sum of its group (the row's values at {@code index}); a row without a number is skipped. */
	static void addGroup(Map<List<String>, BigDecimal> sums, List<Object> row, int[] index) {
		if (row.isEmpty()) {
			return;
		}
		Object v = row.get(row.size() - 1);
		BigDecimal n = v instanceof Number num ? new BigDecimal(num.toString()) : v == null ? null : NumberText.parse(v.toString().trim());
		if (n == null) {
			return;
		}
		List<String> key = new ArrayList<>(index.length);
		for (int i : index) {
			key.add(i >= 0 && i < row.size() && row.get(i) != null ? row.get(i).toString().trim() : "");
		}
		sums.merge(key, n, BigDecimal::add);
	}

	/** Source and cube per group: the source's groups that differ and agree, the groups only in the cube apart. */
	public static Comparison compare(Map<List<String>, BigDecimal> source, Map<List<String>, BigDecimal> cube) {
		List<Group> differing = new ArrayList<>();
		List<Group> agreeing = new ArrayList<>();
		List<Group> onlyInCube = new ArrayList<>();
		source.forEach((k, v) -> {
			Group g = new Group(k, v, cube.get(k));
			(g.agrees() ? agreeing : differing).add(g);
		});
		cube.forEach((k, v) -> {
			if (!source.containsKey(k)) {
				onlyInCube.add(new Group(k, null, v));
			}
		});
		Comparator<Group> byKey = Comparator.comparing(g -> String.join("\u0000", g.key()));
		differing.sort(Comparator.comparing((Group g) -> g.difference().abs()).reversed().thenComparing(byKey));
		agreeing.sort(byKey);
		onlyInCube.sort(byKey);
		return new Comparison(differing, agreeing, onlyInCube, sum(source.values()),
				source.keySet().stream().map(k -> cube.getOrDefault(k, BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add),
				sum(onlyInCube.stream().map(Group::cube).toList()));
	}

	private static BigDecimal sum(java.util.Collection<BigDecimal> values) {
		return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	/** A row's values, in the order of its columns. */
	public static List<Object> values(Row row) {
		List<Object> values = new ArrayList<>(row.size());
		for (var c : row.getColumns()) {
			values.add(c.getValue());
		}
		return values;
	}

	private static String xmlAttribute(String s) {
		return s == null ? "" : s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
	}
}

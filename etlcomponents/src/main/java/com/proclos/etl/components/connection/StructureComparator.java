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

package com.proclos.etl.components.connection;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.core.CellExportContext;

/**
 * Structural comparison between two {@link IDatabase}s -- a Palo database and
 * its fluxolap copy, invoked explicitly from a script step via
 * {@code OlapAPI.compareStructures}, not an ETL component (rows produced by
 * a dedicated extract component aren't the right shape for this: it's a
 * point-in-time structural assertion about the whole database, not data to
 * feed downstream).
 *
 * <p>Cells are matched by their path expressed as element <b>names</b>, not
 * ids -- the two backends assign wire ids independently, so ids are never a
 * valid correlation key across them (confirmed repeatedly while building
 * the fluxolap FFI). This mirrors the outer-join diff design originally
 * worked out for the (since dropped) {@code CubeDiffExtract} component:
 * materialize one side into a name-keyed map, stream the other side against
 * it, then whatever's left in the map was only on the first side.
 */
public final class StructureComparator {

	private StructureComparator() {
	}

	/**
	 * Compares dimensions and cubes between {@code legacy} and {@code flux}.
	 * {@code dimensionFilter}/{@code cubeFilter}: compare only that one if
	 * non-null/non-empty, otherwise every dimension/cube in the database.
	 * {@code numericTolerance}: absolute difference allowed between two
	 * numeric cell values before they count as a mismatch -- different
	 * summation order between the two consolidation implementations can
	 * legitimately produce tiny floating-point differences.
	 *
	 * @return a human-readable report; empty (blank) if no differences were found.
	 */
	public static String compare(IDatabase legacy, IDatabase flux, String dimensionFilter, String cubeFilter, double numericTolerance)
			throws OlapException, JocException {
		StringBuilder report = new StringBuilder();

		for (IDimension dim : selectDimensions(legacy, dimensionFilter)) {
			compareDimension(report, dim, flux.getDimensionByName(dim.getName()));
		}
		for (ICube cube : selectCubes(legacy, cubeFilter)) {
			compareCube(report, cube, flux.getCubeByName(cube.getName()), numericTolerance);
		}

		return report.toString();
	}

	/**
	 * Same comparison as {@link #compare(IDatabase, IDatabase, String, String, double)},
	 * but over every {@code DATABASE_NORMAL} database on {@code legacy} whose
	 * name fully matches {@code databaseNameRegex} ({@link Pattern#matches})
	 * -- mirrors {@code PaloToFluxMigrator.migrate}'s database selection, so
	 * a whole migration batch can be verified in one call instead of one
	 * database at a time.
	 *
	 * @return a human-readable report, one paragraph per matched database; empty (blank) if none matched and nothing differed
	 */
	public static String compare(IConnection legacy, IConnection flux, String databaseNameRegex, String dimensionFilter, String cubeFilter,
			double numericTolerance) throws OlapException, JocException {
		Pattern pattern;
		try {
			pattern = Pattern.compile(databaseNameRegex);
		} catch (PatternSyntaxException e) {
			throw new JocException("Invalid database name regex '" + databaseNameRegex + "': " + e.getMessage());
		}

		StringBuilder report = new StringBuilder();
		int matched = 0;
		for (IDatabase legacyDb : legacy.getDatabases()) {
			if (legacyDb.getType() != DatabaseType.DATABASE_NORMAL) {
				continue; // internal/system/userinfo database -- never a comparison target
			}
			if (!pattern.matcher(legacyDb.getName()).matches()) {
				continue;
			}
			matched++;
			IDatabase fluxDb = flux.getDatabaseByName(legacyDb.getName());
			if (fluxDb == null) {
				report.append("Database ").append(legacyDb.getName()).append(": missing entirely on flux\n");
				continue;
			}
			// legacy.getDatabases() (unlike Connection.getDatabaseByName) returns
			// databases as-is with no load check -- an unloaded legacy Database's
			// getDimensions()/getCubes() come back empty, which would make this
			// silently "compare" nothing instead of throwing or reporting anything.
			IDatabase loadedLegacyDb = legacyDb.isLoaded() ? legacyDb : legacyDb.load();
			report.append(compare(loadedLegacyDb, fluxDb, dimensionFilter, cubeFilter, numericTolerance));
		}
		if (matched == 0) {
			report.append("No normal database matched '").append(databaseNameRegex).append("'.\n");
		}
		return report.toString();
	}

	/**
	 * With no explicit filter, only {@code DIMENSION_NORMAL} dimensions are
	 * compared -- system/attribute/userinfo dimensions (e.g. {@code
	 * "#_DIMENSION_"}, {@code "#_<name>_"}) are each backend's own
	 * auto-provisioned implementation detail, deliberately never copied by
	 * {@link PaloToFluxMigrator} (see its class doc), so comparing them is a
	 * category error that always reports "differences" regardless of whether
	 * the migration actually succeeded. An explicit {@code dimensionFilter}
	 * still reaches any dimension by name, system ones included.
	 */
	private static IDimension[] selectDimensions(IDatabase db, String dimensionFilter) throws OlapException, JocException {
		if (dimensionFilter != null && !dimensionFilter.isBlank()) {
			IDimension d = db.getDimensionByName(dimensionFilter);
			if (d == null) {
				throw new JocException("Dimension " + dimensionFilter + " does not exist in database " + db.getName() + ".");
			}
			return new IDimension[] { d };
		}
		return Arrays.stream(db.getDimensions()).filter(d -> d.getType() == DimensionType.DIMENSION_NORMAL).toArray(IDimension[]::new);
	}

	/** Same {@code CUBE_NORMAL}-only default as {@link #selectDimensions}, for the same reason. */
	private static ICube[] selectCubes(IDatabase db, String cubeFilter) throws OlapException, JocException {
		if (cubeFilter != null && !cubeFilter.isBlank()) {
			ICube c = db.getCubeByName(cubeFilter);
			if (c == null) {
				throw new JocException("Cube " + cubeFilter + " does not exist in database " + db.getName() + ".");
			}
			return new ICube[] { c };
		}
		return Arrays.stream(db.getCubes()).filter(c -> c.getType() == CubeType.CUBE_NORMAL).toArray(ICube[]::new);
	}

	private static void compareDimension(StringBuilder report, IDimension legacy, IDimension flux) throws OlapException, JocException {
		String label = "Dimension " + legacy.getName();
		if (flux == null) {
			report.append(label).append(": missing entirely on flux\n");
			return;
		}

		// Database.load() (see compare(IConnection, ...)) only discovers which
		// dimensions exist -- it never loads each Dimension's own elements, which
		// has its own independent loaded/load() state (Database.getDimensionByName
		// checkLoaded()s it, but the plural Database.getDimensions() used to reach
		// here does not). Without this, every element legitimately migrated to
		// flux reads back as "only in flux" simply because legacy came back empty.
		legacy = legacy.isLoaded() ? legacy : legacy.load();

		Map<String, IElement> legacyByName = new HashMap<>();
		for (IElement e : legacy.getElements()) {
			legacyByName.put(e.getName(), e);
		}
		Map<String, IElement> fluxByName = new HashMap<>();
		for (IElement e : flux.getElements()) {
			fluxByName.put(e.getName(), e);
		}

		Set<String> onlyLegacy = new TreeSet<>(legacyByName.keySet());
		onlyLegacy.removeAll(fluxByName.keySet());
		Set<String> onlyFlux = new TreeSet<>(fluxByName.keySet());
		onlyFlux.removeAll(legacyByName.keySet());
		if (!onlyLegacy.isEmpty()) {
			report.append(label).append(": elements only in legacy: ").append(onlyLegacy).append("\n");
		}
		if (!onlyFlux.isEmpty()) {
			report.append(label).append(": elements only in flux: ").append(onlyFlux).append("\n");
		}

		for (Map.Entry<String, IElement> entry : legacyByName.entrySet()) {
			IElement fluxElement = fluxByName.get(entry.getKey());
			if (fluxElement == null) {
				continue; // already reported above
			}
			Map<String, Double> legacyChildren = childWeightsByName(entry.getValue());
			Map<String, Double> fluxChildren = childWeightsByName(fluxElement);
			if (!legacyChildren.equals(fluxChildren)) {
				report.append(label).append(" element ").append(entry.getKey()).append(": children differ. legacy=").append(legacyChildren)
						.append(" flux=").append(fluxChildren).append("\n");
			}
		}
	}

	private static Map<String, Double> childWeightsByName(IElement element) throws OlapException, JocException {
		Map<String, Double> weights = new TreeMap<>();
		for (IElement child : element.getChildren()) {
			weights.put(child.getName(), child.getWeight(element));
		}
		return weights;
	}

	private static void compareCube(StringBuilder report, ICube legacy, ICube flux, double numericTolerance) throws OlapException, JocException {
		String label = "Cube " + legacy.getName();
		if (flux == null) {
			report.append(label).append(": missing entirely on flux\n");
			return;
		}

		Map<List<String>, Object> fluxValues = new HashMap<>();
		ICellsExporter fluxExporter = flux.getCellsExporter(new IElement[flux.getDimensions().length][], defaultExportContext());
		while (fluxExporter.hasNext()) {
			ICell c = fluxExporter.next();
			fluxValues.put(Arrays.asList(c.getPathNames()), c.getValue());
		}

		int mismatches = 0;
		int missingInFlux = 0;
		Set<List<String>> seenInLegacy = new HashSet<>();
		ICellsExporter legacyExporter = legacy.getCellsExporter(new IElement[legacy.getDimensions().length][], defaultExportContext());
		while (legacyExporter.hasNext()) {
			ICell c = legacyExporter.next();
			List<String> path = Arrays.asList(c.getPathNames());
			seenInLegacy.add(path);
			if (!fluxValues.containsKey(path)) {
				missingInFlux++;
				report.append(label).append(" path ").append(path).append(": missing in flux (legacy=").append(c.getValue()).append(")\n");
			} else if (!valuesMatch(c.getValue(), fluxValues.get(path), numericTolerance)) {
				mismatches++;
				report.append(label).append(" path ").append(path).append(": legacy=").append(c.getValue()).append(" flux=")
						.append(fluxValues.get(path)).append("\n");
			}
		}

		int missingInLegacy = 0;
		for (Map.Entry<List<String>, Object> entry : fluxValues.entrySet()) {
			if (!seenInLegacy.contains(entry.getKey())) {
				missingInLegacy++;
				report.append(label).append(" path ").append(entry.getKey()).append(": missing in legacy (flux=").append(entry.getValue()).append(")\n");
			}
		}

		if (mismatches > 0 || missingInFlux > 0 || missingInLegacy > 0) {
			report.append(label).append(": ").append(mismatches).append(" mismatches, ").append(missingInFlux).append(" missing in flux, ")
					.append(missingInLegacy).append(" missing in legacy\n");
		}
	}

	private static boolean valuesMatch(Object legacyValue, Object fluxValue, double tolerance) {
		if (legacyValue instanceof Number legacyNum && fluxValue instanceof Number fluxNum) {
			return Math.abs(legacyNum.doubleValue() - fluxNum.doubleValue()) <= tolerance;
		}
		return Objects.equals(legacyValue, fluxValue);
	}

	/**
	 * {@code useRules=false, onlyBases=true}: raw stored base cells only,
	 * matching exactly what {@link PaloToFluxMigrator} actually copies. This
	 * is deliberate, not just an optimization: {@code onlyBases=false} would
	 * force each backend to materialize every consolidated cell -- the
	 * cross-product of consolidated-element counts across all dimensions,
	 * not the linear stored-cell count -- which pins legacy Palo's
	 * single-threaded consolidation walk for the whole comparison and checks
	 * "do both engines' consolidation math agree" rather than "did the
	 * migration copy what it promised to copy."
	 */
	private static CellExportContext defaultExportContext() {
		return new CellExportContext(CellsExportType.BOTH, 1_000_000, false, true, true);
	}
}

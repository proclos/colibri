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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellExportContext;
import com.proclos.joc.ICellLoadContext;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.IConnection;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.ICube.SplashMode;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.core.CellExportContext;
import com.proclos.etl.core.util.DimensionMetadataUtil;

/**
 * One-time, direct structure+data copy of legacy Palo databases into the
 * embedded fluxolap engine -- for databases that must be migrated as-is
 * rather than rebuilt by rerunning (possibly since-changed) ETL logic --
 * a frozen archive nobody writes to again. Called by
 * {@code OlapAPI.migrateToFlux} with a Palo connection and the embedded
 * fluxolap connection.
 *
 * <p>Talks to each backend's palojlib interfaces directly, the same way
 * {@link StructureComparator} does -- no ETL job/transformation engine
 * involved, so there is no per-row execution-logging/transformation-graph
 * overhead, and critically, no risk of today's transform logic silently
 * recomputing values that must be preserved exactly as they were.
 *
 * <p><b>What gets copied</b>: normal dimensions (elements, hierarchy,
 * attributes) and normal cubes' raw stored cell values (base numeric/string
 * cells plus string cells stored directly on a non-leaf coordinate -- see
 * {@link #exportContext()}). System/attribute/userinfo dimensions and cubes
 * are deliberately <b>not</b> copied wholesale: both backends auto-provision
 * their own {@code "#_DIMENSION_"} system dimension and each normal
 * dimension's own {@code "#_<name>_"} attribute dimension/cube as a side
 * effect of creating the dimension itself (server-side in fluxolap's HTTP
 * handlers, client-side in {@code FluxolapDatabase} for this embedded path --
 * see {@code fluxolap-architecture.md} §8), so recreating them again
 * explicitly would either collide or double up. The one thing that *is*
 * copied out of the system dimension is business metadata attached via
 * {@link DimensionMetadataUtil} (dimension type and any other custom key) --
 * see {@link #migrateDimensionMeta}: only the attribute values, onto the
 * element each backend already auto-provisioned under the same name, never
 * the dimension's own structure.
 *
 * <p><b>Element ids are preserved</b> (normal dimensions): each element is recreated on fluxolap with its original Palo id, verified
 * after creation -- see {@link #migrateElements}. Dimension and cube ids are not preserved.
 *
 * <p><b>What does not get copied, by design</b>: rule-computed cell values
 * (fluxolap has no rule engine at all -- copying only raw stored values,
 * never rule output, is what keeps this a faithful "preserve what was
 * actually stored" migration rather than silently baking today's rule
 * evaluation into frozen archive data). A cube with active rules is called
 * out per-cube in the returned report so this is never a silent gap.
 *
 * <p>Not parallelized across cubes in this version -- correctness mattered
 * more than throughput for a one-shot archival copy that only ever runs
 * once per database. fluxolap's per-cube lock sharding (see
 * {@code fluxolap-architecture.md} §4) makes concurrent per-cube
 * migration safe on the write side if this ever needs to be faster; the
 * legacy connector's network-paged {@link ICellsExporter} on the read side
 * would be the actual throughput limit to check first.
 */
public final class PaloToFluxMigrator {

	/** Cells per {@code loadCells}/{@code getCellsExporter} round trip. */
	private static final int BATCH_SIZE = 50_000;

	private PaloToFluxMigrator() {
	}

	/**
	 * Migrates every normal database on {@code legacy} whose name fully
	 * matches {@code databaseNameRegex} into {@code flux}. Skips
	 * {@code DATABASE_SYSTEM}/{@code DATABASE_USERINFO} databases (e.g.
	 * Palo's own "System" admin database) unconditionally -- these are
	 * never valid migration targets regardless of the regex.
	 *
	 * @param legacy            the source connection (the real Palo server)
	 * @param flux              the destination connection (the embedded fluxolap engine)
	 * @param databaseNameRegex full-match regex ({@link Pattern#matches}) against each normal database's name
	 * @param overwrite         if true, an already-existing destination database is destroyed and recreated from scratch; if false, it is left untouched and reported as skipped
	 * @param progress          called with one summary line per database as it finishes (success or failure) -- pass {@code null} if not needed
	 * @return a human-readable per-database report, one paragraph per matched database
	 */
	public static String migrate(IConnection legacy, IConnection flux, String databaseNameRegex, boolean overwrite, Consumer<String> progress)
			throws OlapException, JocException {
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
				continue; // internal/system/userinfo database -- never a migration target
			}
			if (!pattern.matcher(legacyDb.getName()).matches()) {
				continue;
			}
			matched++;
			// legacy.getDatabases() returns databases as-is with no load check --
			// an unloaded legacy Database's getDimensions()/getCubes() come back
			// empty, which would silently migrate nothing instead of failing.
			IDatabase loadedLegacyDb = legacyDb.isLoaded() ? legacyDb : legacyDb.load();
			String summary = migrateDatabase(loadedLegacyDb, flux, overwrite);
			report.append(summary);
			if (progress != null) {
				progress.accept(summary.stripTrailing());
			}
		}
		if (matched == 0) {
			report.append("No normal database matched '").append(databaseNameRegex).append("'.\n");
		}
		return report.toString();
	}

	private static String migrateDatabase(IDatabase legacyDb, IConnection flux, boolean overwrite) {
		String name = legacyDb.getName();
		StringBuilder para = new StringBuilder();
		try {
			IDatabase existing = flux.getDatabaseByName(name);
			if (existing != null) {
				if (!overwrite) {
					return "Database " + name + ": already exists on flux, skipped (pass overwrite=true to replace)\n";
				}
				flux.removeDatabase(existing);
			}
			IDatabase fluxDb = flux.addDatabase(name, DatabaseType.DATABASE_NORMAL);

			Map<String, IDimension> fluxDimByName = new HashMap<>();
			int dimCount = 0;
			int elementCount = 0;
			int attributeCount = 0;
			int metaCount = 0;
			for (IDimension legacyDim : legacyDb.getDimensions()) {
				if (legacyDim.getType() != DimensionType.DIMENSION_NORMAL) {
					continue; // system/attribute/userinfo dimension -- auto-provisioned already, see class doc
				}
				// Database.getDimensions() hands back each Dimension exactly as
				// discovered by Database.load() -- it never loads the dimension's
				// own elements/attributes (that's a separate, per-Dimension
				// loaded/load() state; see StructureComparator.compareDimension's
				// identical fix). Without this, a Dimension object that happens to
				// be unloaded silently migrates zero elements instead of failing.
				legacyDim = legacyDim.isLoaded() ? legacyDim : legacyDim.load();
				IDimension fluxDim = fluxDb.addDimension(legacyDim.getName(), DimensionType.DIMENSION_NORMAL);
				fluxDimByName.put(legacyDim.getName(), fluxDim);
				dimCount++;
				elementCount += migrateElements(legacyDim, fluxDim);
				attributeCount += migrateAttributes(legacyDim, fluxDim);
				if (migrateDimensionMeta(legacyDb, fluxDb, legacyDim.getName())) {
					metaCount++;
				}
				// No-op on legacy Palo; on flux, folds this dimension's backing
				// attribute cube's hot tier into its compressed cold tier -- without
				// this, a dimension whose attribute-cell count never crosses the
				// size-based auto-compaction trigger (true for most dimensions) sits
				// in the markedly more expensive hot-tier format forever.
				fluxDim.compact();
			}

			int cubeCount = 0;
			long cellCount = 0;
			for (ICube legacyCube : legacyDb.getCubes()) {
				if (legacyCube.getType() != CubeType.CUBE_NORMAL) {
					continue; // system/attribute/userinfo/gpu cube -- auto-provisioned already, see class doc
				}
				IDimension[] fluxDims = resolveCubeDimensions(legacyCube, fluxDimByName);
				ICube fluxCube = fluxDb.addCube(legacyCube.getName(), fluxDims, CubeType.CUBE_NORMAL);
				cubeCount++;
				cellCount += migrateCells(legacyCube, fluxCube, fluxDims, para);
				// No-op on legacy Palo; on flux, folds this cube's hot tier into its
				// compressed cold tier -- same reasoning as fluxDim.compact() above,
				// for the main cube's own cells (typically the majority of a migrated
				// database's cell count, and the one most likely to actually cross the
				// auto-compaction trigger on its own for a large database -- but small
				// databases' main cubes need this just as much as their attribute cubes do).
				fluxCube.compact();
				int ruleCount = legacyCube.getRules() == null ? 0 : legacyCube.getRules().length;
				if (ruleCount > 0) {
					para.append("Cube ").append(legacyCube.getName()).append(": ").append(ruleCount)
							.append(" rule(s) present on legacy -- fluxolap has no rule engine, only raw stored cell values were migrated.\n");
				}
			}

			// fluxolap persists per-database dirty state, but only actually
			// flushes it to disk for all databases at once (handle.saveAll());
			// an explicit save here (rather than waiting
			// for the next idle-eviction cycle, hours away by default) is
			// what makes this migration durable across a restart before
			// that.
			flux.save(true);
			// save() only flushes to disk -- it does not evict fluxDb from
			// fluxolap's in-memory loaded-database map (that only otherwise
			// happens hours later, on the idle-eviction cycle). Without this
			// explicit unload, migrate()'s per-database loop leaves every
			// already-migrated database's dimensions/cubes/cells resident in
			// native memory for the rest of the run, so a multi-database
			// migration accumulates memory unboundedly and can OOM-kill the
			// JVM well before it finishes.
			fluxDb.unload();
			para.append("Database ").append(name).append(": migrated ").append(dimCount).append(" dimensions (").append(elementCount)
					.append(" elements, ").append(attributeCount).append(" attributes, ").append(metaCount).append(" with dimension metadata), ")
					.append(cubeCount).append(" cubes, ").append(cellCount).append(" cells.\n");
		} catch (Exception e) {
			para.append("Database ").append(name).append(": migration FAILED: ").append(e).append("\n");
		}
		return para.toString();
	}

	private static IDimension[] resolveCubeDimensions(ICube legacyCube, Map<String, IDimension> fluxDimByName) throws OlapException, JocException {
		IDimension[] legacyDims = legacyCube.getDimensions();
		IDimension[] fluxDims = new IDimension[legacyDims.length];
		for (int i = 0; i < legacyDims.length; i++) {
			IDimension d = fluxDimByName.get(legacyDims[i].getName());
			if (d == null) {
				throw new JocException("cube " + legacyCube.getName() + " uses dimension " + legacyDims[i].getName()
						+ ", which was not migrated (not a normal dimension) -- cannot recreate this cube on flux.");
			}
			fluxDims[i] = d;
		}
		return fluxDims;
	}

	/**
	 * Two-phase element creation, mirroring real Palo's own dimension-reload
	 * sequence (ElementLoad, then ConsolidationLoad) -- see {@code
	 * Dimension.change_element_type}'s doc comment in the fluxolap engine for
	 * why this exact split is what makes it idempotent and correct: every
	 * element is first created flat, using its real leaf type for a genuine
	 * base element or a NUMERIC placeholder for a to-be-consolidated one
	 * (there is no "give me a consolidated placeholder" bucket -- a
	 * consolidated type only ever arises from actually attaching children),
	 * then every parent/child/weight edge is attached in one second pass.
	 */
	private static int migrateElements(IDimension legacyDim, IDimension fluxDim) throws OlapException, JocException {
		IElement[] legacyElements = legacyDim.getElements();
		// addElements (bulk) over a loop of addBaseElement matters a lot
		// here: on the flux backend, addBaseElement reloads the *entire*
		// dimension from the native engine after every single call
		// (FluxolapDimension.addBaseElement -> reloadAll), so creating N
		// elements one at a time costs O(N^2) -- confirmed live as an
		// actual multi-hour hang migrating a real ~80,000-element
		// dimension. addElements does every native create first and
		// reloads once at the end.
		//
		// Every element keeps its Palo id: ids leak out of the OLAP engine --
		// notably into id-mode drillthrough tables (see CubeProcessorBuilder),
		// which would silently point at the wrong elements if ids were
		// reassigned sequentially. Creation order is still the legacy element
		// order, so positions are unaffected; ids need not be dense or
		// ascending. Only normal dimensions are migrated here, which is the
		// only kind those tables reference.
		String[] names = new String[legacyElements.length];
		ElementType[] types = new ElementType[legacyElements.length];
		int[] ids = new int[legacyElements.length];
		for (int i = 0; i < legacyElements.length; i++) {
			names[i] = legacyElements[i].getName();
			types[i] = legacyElements[i].getType() == ElementType.ELEMENT_STRING ? ElementType.ELEMENT_STRING : ElementType.ELEMENT_NUMERIC;
			ids[i] = legacyElements[i].getId().intValue();
		}
		if (legacyElements.length > 0) {
			fluxDim.addElements(names, types, ids);
			// The engine already rejects an id collision, but verify the outcome
			// rather than trust it -- a silent id drift here corrupts drillthrough
			// lookups long after the migration report said "ok".
			for (int i = 0; i < legacyElements.length; i++) {
				IElement created = fluxDim.getElementByName(names[i]);
				if (created == null || created.getId().intValue() != ids[i]) {
					throw new JocException("dimension " + legacyDim.getName() + ": element '" + names[i] + "' should have id " + ids[i] + " on flux but has "
							+ (created == null ? "no id (element missing)" : String.valueOf(created.getId())) + ".");
				}
			}
		}

		List<IConsolidation> consolidations = new ArrayList<>();
		for (IElement parent : legacyElements) {
			IElement[] children = parent.getChildren();
			if (children.length == 0) {
				continue;
			}
			IElement fluxParent = fluxDim.getElementByName(parent.getName());
			for (IElement child : children) {
				IElement fluxChild = fluxDim.getElementByName(child.getName());
				consolidations.add(fluxDim.newConsolidation(fluxParent, fluxChild, child.getWeight(parent)));
			}
		}
		if (!consolidations.isEmpty()) {
			fluxDim.updateConsolidations(consolidations.toArray(new IConsolidation[0]));
		}
		return legacyElements.length;
	}

	private static int migrateAttributes(IDimension legacyDim, IDimension fluxDim) throws OlapException, JocException {
		IAttribute[] attributes = legacyDim.getAttributes();
		if (attributes == null || attributes.length == 0) {
			return 0;
		}
		IElement[] legacyElements = legacyDim.getElements();
		for (IAttribute legacyAttr : attributes) {
			IAttribute fluxAttr = fluxDim.addAttribute(legacyAttr.getName(), legacyAttr.getType());
			IElement[] fluxElements = new IElement[legacyElements.length];
			Object[] values = new Object[legacyElements.length];
			for (int i = 0; i < legacyElements.length; i++) {
				fluxElements[i] = fluxDim.getElementByName(legacyElements[i].getName());
				values[i] = legacyElements[i].getAttributeValue(legacyAttr);
			}
			fluxDim.addAttributeValues(fluxAttr, fluxElements, values);
		}
		return attributes.length;
	}

	/**
	 * Copies this one dimension's business metadata (dimension type and any
	 * other custom key set via {@code DimensionMetadataUtil} -- see its own
	 * {@code MetaKeys}/{@code getDimensionType()}), stored as attributes on
	 * the matching element of the {@code "#_DIMENSION_"} system dimension.
	 * Deliberately does not migrate that system dimension itself: both
	 * backends already auto-provision it, and register one element per real
	 * dimension under the same name, as a side effect of creating the real
	 * dimension (see the class doc) -- by the time this runs, the matching
	 * element already exists on both sides, so there is only the attribute
	 * <i>values</i> left to carry over.
	 *
	 * @return true if this dimension had any metadata to copy
	 */
	private static boolean migrateDimensionMeta(IDatabase legacyDb, IDatabase fluxDb, String dimensionName) {
		Map<String, Object> meta = new DimensionMetadataUtil(legacyDb, dimensionName).getDimensionMetaValues();
		if (meta.isEmpty()) {
			return false;
		}
		new DimensionMetadataUtil(fluxDb, dimensionName).setDimensionMetaValues(meta);
		return true;
	}

	/**
	 * Raw stored cells only (no rule evaluation, no computed consolidated
	 * aggregates -- see {@link #exportContext()}), written with {@link
	 * SplashMode#SPLASH_NOSPLASHING} so each value lands exactly on the path
	 * it was read from with no redistribution. A path whose elements can't
	 * all be resolved on the flux side (only possible for a string value
	 * legitimately stored on a non-leaf coordinate, since {@code onlyBases}
	 * still includes those -- every genuine base path always resolves) is
	 * reported and skipped rather than aborting the whole cube.
	 */
	private static long migrateCells(ICube legacyCube, ICube fluxCube, IDimension[] fluxDims, StringBuilder report) throws OlapException, JocException {
		// A no-op on backends that don't benefit (see ICube.reserveCells's
		// doc comment) -- on flux, reserves this cube's cell storage for
		// its true final size up front, known from legacy Palo's own
		// count, rather than letting per-batch loadCells calls grow it via
		// repeated amortized-doubling reallocation. This is what actually
		// avoids the transient *peak* memory overshoot a long multi-batch
		// migration would otherwise hit, which per-batch reservation alone
		// does not (confirmed empirically via xtask membench).
		fluxCube.reserveCells(legacyCube.getNumberOfFilledCells().longValueExact());
		ICellsExporter exporter = legacyCube.getCellsExporter(new IElement[legacyCube.getDimensions().length][], exportContext());
		ICellLoadContext loadContext = fluxCube.getCellLoadContext(SplashMode.SPLASH_NOSPLASHING, BATCH_SIZE, false, false);

		List<IElement[]> paths = new ArrayList<>(BATCH_SIZE);
		List<Object> values = new ArrayList<>(BATCH_SIZE);
		long total = 0;
		while (exporter.hasNext()) {
			ICell cell = exporter.next();
			String[] names = cell.getPathNames();
			IElement[] path = new IElement[names.length];
			boolean resolved = true;
			for (int i = 0; i < names.length; i++) {
				path[i] = fluxDims[i].getElementByName(names[i]);
				if (path[i] == null) {
					resolved = false;
					break;
				}
			}
			if (!resolved) {
				report.append("Cube ").append(legacyCube.getName()).append(": skipped cell ").append(java.util.Arrays.toString(names))
						.append(" (element not found on flux side)\n");
				continue;
			}
			paths.add(path);
			values.add(cell.getValue());
			total++;
			if (paths.size() >= BATCH_SIZE) {
				fluxCube.loadCells(paths.toArray(new IElement[0][]), values.toArray(), loadContext, null);
				paths.clear();
				values.clear();
			}
		}
		if (!paths.isEmpty()) {
			fluxCube.loadCells(paths.toArray(new IElement[0][]), values.toArray(), loadContext, null);
		}
		return total;
	}

	/**
	 * {@code useRules=false}: raw stored values only, never rule output (see
	 * class doc). {@code onlyBases=true}: real base cells plus string values
	 * stored directly on a non-leaf coordinate, but never a computed numeric
	 * consolidated aggregate -- those are left for fluxolap's own
	 * consolidation math to recompute from the migrated leaves and
	 * hierarchy, exactly like every other cube it serves (writing directly
	 * onto a consolidated numeric coordinate would splash-distribute the
	 * value across children instead of storing it verbatim, which is never
	 * what a migration should do). {@code skipEmpty=true}: don't bother
	 * writing default/zero cells.
	 */
	private static ICellExportContext exportContext() {
		return new CellExportContext(CellsExportType.BOTH, BATCH_SIZE, false, true, true);
	}
}

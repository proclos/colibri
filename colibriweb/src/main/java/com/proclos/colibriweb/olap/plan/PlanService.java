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

package com.proclos.colibriweb.olap.plan;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.jboss.logging.Logger;

import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.PlanDimension;
import com.proclos.joc.CubeLock;
import com.proclos.joc.JocCapability;
import com.proclos.joc.JocUnsupportedException;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.core.CellExportContext;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.PlanWriteMode;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.etl.core.olap.ConnectionManager;

import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * Planning writes into cube views (OLAP planning, plan {@code olap-planning.md}). Every user write goes through here: it is
 * refused unless the cube has a plan dimension, the cell's plan element is an open variant, the user may plan and the database
 * is writable. Writes happen in an <i>edit session</i> per user session, cube and variant: the first write takes an area lock
 * on the variant's slice (others get "being edited by"), "save" commits it, "undo" rolls every write of the session back (the
 * engine's undo log). A session that ends or sits idle is committed. After a commit the engine is saved, not only at the end
 * of the next ETL run. Every action is in the audit ({@link PlanWrite}).
 */
@ApplicationScoped
@Unremovable // looked up programmatically (view editor, session listener): nothing injects it
public class PlanService {

	private static final Logger log = Logger.getLogger(PlanService.class);

	/** An edit session left alone this long is committed (its writes are kept) and its lock released. */
	static final Duration IDLE = Duration.ofMinutes(30);

	@Inject
	EntityManager em;

	/** An open edit session: the lock on one variant's slice of a cube. */
	public record Session(String sessionId, String user, String database, String cube, String variant, int lockId, Instant started,
			Instant lastWrite, int writes) {

		Session written() {
			return new Session(sessionId, user, database, cube, variant, lockId, started, Instant.now(), writes + 1);
		}
	}

	/** Why a cell can't be written, or why the request is fine (null). */
	public static class PlanRefusedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public PlanRefusedException(String message) {
			super(message);
		}
	}

	/** By database / cube / variant. */
	final Map<String, Session> sessions = new ConcurrentHashMap<>();

	private final ScheduledExecutorService background = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "olap-planning");
		t.setDaemon(true);
		return t;
	});
	private volatile ScheduledFuture<?> pendingSave;

	public PlanService() {
		background.scheduleWithFixedDelay(this::closeIdle, 1, 1, TimeUnit.MINUTES);
	}

	/**
	 * Commits the open sessions at shutdown (and at a dev-mode reload) before {@code TaskController} saves and closes the OLAP
	 * engine (its observer has the default priority, this one runs first): the engine saves open locks with the data, so a
	 * session still open then left its variant locked after the restart, with no session left to release it.
	 */
	void commitOnShutdown(@Observes @Priority(Interceptor.Priority.APPLICATION) ShutdownEvent event) {
		for (Session s : new ArrayList<>(sessions.values())) {
			log.infof("Planning session of %s on %s/%s: shutdown, committed", s.user(), s.cube(), s.variant());
			commitQuietly(s);
		}
	}

	@PreDestroy
	void stop() {
		for (Session s : new ArrayList<>(sessions.values())) {
			commitQuietly(s);
		}
		background.shutdownNow();
	}

	static String key(String database, String cube, String variant) {
		return database + "\u0000" + cube + "\u0000" + variant;
	}

	/** Per dimension of the cube: whether its dimension metadata has {@code type} (a dimension without metadata has none). */
	public static boolean[] dimensionsOfType(ICube cube, DimensionMetadataUtil.DimensionTypes type) {
		IDimension[] dims = cube.getDimensions();
		boolean[] result = new boolean[dims.length];
		for (int i = 0; i < dims.length; i++) {
			try {
				result[i] = new DimensionMetadataUtil(cube.getDatabase(), dims[i].getName()).getDimensionType() == type;
			} catch (Exception e) {
				// no metadata
			}
		}
		return result;
	}

	/** The position of the cube's first dimension of {@code type}, or -1. */
	private static int firstOfType(ICube cube, DimensionMetadataUtil.DimensionTypes type) {
		boolean[] of = dimensionsOfType(cube, type);
		for (int i = 0; i < of.length; i++) {
			if (of[i]) {
				return i;
			}
		}
		return -1;
	}

	/** The position of the cube's plan dimension, or -1. */
	public static int planDimension(ICube cube) {
		return firstOfType(cube, DimensionMetadataUtil.DimensionTypes.PLAN);
	}

	/** The position of the cube's measure dimension, or -1. */
	public static int measureDimension(ICube cube) {
		return firstOfType(cube, DimensionMetadataUtil.DimensionTypes.MEASURE);
	}

	/** The names of the cube's time dimensions (a period of the dialogs lies in one of them). */
	public static List<String> timeDimensionNames(ICube cube) {
		boolean[] time = dimensionsOfType(cube, DimensionMetadataUtil.DimensionTypes.TIME);
		List<String> result = new ArrayList<>();
		for (int i = 0; i < time.length; i++) {
			if (time[i]) {
				result.add(cube.getDimensions()[i].getName());
			}
		}
		return result;
	}

	/** A year in an element name (2025, 03.2025, 01.03.2025). */
	public static final java.util.regex.Pattern YEAR = java.util.regex.Pattern.compile("(?<!\\d)(19|20)\\d\\d(?!\\d)");

	/** The year an element name contains (2025 of 01.03.2025), or null. */
	public static String yearIn(String name) {
		java.util.regex.Matcher m = YEAR.matcher(name);
		return m.find() ? m.group() : null;
	}

	/** Whether {@code from} → {@code to} shifts time element names (both given and different). */
	static boolean isShift(String from, String to) {
		return from != null && to != null && !from.isBlank() && !to.isBlank() && !from.equals(to);
	}

	/** The roles of the elements of the cube's plan dimension (index {@code plan}, see {@link #planDimension}). */
	public static PlanDimension planRoles(ICube cube, int plan) {
		return new PlanDimension(cube.getDatabase(), cube.getDimensions()[plan]);
	}

	/** The normal cubes of a database that can be planned (those with a plan dimension; not the attribute cubes), in the database's order. */
	public static List<ICube> planningCubes(IDatabase database) {
		List<ICube> result = new ArrayList<>();
		if (database != null && database.supports(JocCapability.PLANNING)) {
			for (ICube c : database.getCubes(false)) {
				if (planDimension(c) >= 0) {
					result.add(c);
				}
			}
		}
		return result;
	}

	/**
	 * The cell of a planning cube that takes a value shown in a View of another cube (taking a forecast over): the planning
	 * cube's dimensions are matched by name with the View's ({@code viewElements}: dimension name to the cube element the
	 * View shows there, null where it shows a dynamic element), elements by name; the plan dimension gets {@code variant};
	 * a dimension the View lacks gets its only top element. A View dimension the planning cube lacks (the dates of a
	 * forecast) is left out.
	 *
	 * @throws PlanRefusedException when a dimension can't be matched
	 */
	public static IElement[] targetPath(ICube target, Map<String, IElement> viewElements, IElement variant) {
		IDimension[] dims = target.getDimensions();
		int plan = planDimension(target);
		IElement[] path = new IElement[dims.length];
		for (int d = 0; d < dims.length; d++) {
			if (d == plan) {
				path[d] = variant;
			} else if (viewElements.containsKey(dims[d].getName())) {
				IElement shown = viewElements.get(dims[d].getName());
				if (shown == null) {
					throw new PlanRefusedException("The View shows a dynamic element of " + dims[d].getName() + ": choose a real one to plan into "
							+ target.getName());
				}
				path[d] = dims[d].getElementByName(shown.getName());
				if (path[d] == null) {
					throw new PlanRefusedException(target.getName() + " has no element " + shown.getName() + " in " + dims[d].getName());
				}
			} else {
				IElement[] roots = dims[d].getRootElements();
				if (roots == null || roots.length != 1) {
					throw new PlanRefusedException(dims[d].getName() + " of " + target.getName() + " isn't in the View and has "
							+ (roots == null ? 0 : roots.length) + " top elements: add it to the View's filters");
				}
				path[d] = roots[0];
			}
		}
		return path;
	}

	/** Why {@code path} can't be written by a user who may ({@code mayPlan}) or may not plan; null when it can. */
	public static String refusal(ICube cube, IElement[] path, boolean mayPlan) {
		if (!mayPlan) {
			return "You may not plan (the role planner or viewadmin is needed)";
		}
		IDatabase db = cube.getDatabase();
		if (db == null || db.isReadOnly()) {
			return "The database is read-only (on this installation perhaps a copy of another installation's)";
		}
		int plan = planDimension(cube);
		if (plan < 0) {
			return "Cube " + cube.getName() + " has no plan dimension: it can't be planned";
		}
		if (path == null || path.length != cube.getDimensions().length || path[plan] == null) {
			return "The cell is incomplete";
		}
		IElement element = path[plan];
		PlanDimension roles = planRoles(cube, plan);
		if (roles.getActual() == null) {
			return "Plan dimension " + roles.getDimension().getName() + " has no element for the real data (its dimension load sets it): it can't be planned";
		}
		if (roles.isActual(element)) {
			return element.getName() + " holds the real data: it can't be planned";
		}
		if (!roles.isVariant(element)) {
			return element.getName() + " is no plan variant (a comparison): it can't be written";
		}
		if (!roles.isOpen(element)) {
			return "Plan variant " + element.getName() + " is locked";
		}
		return null;
	}

	/** The session of a user session on a cube's variant, or null. */
	public Session session(String sessionId, String database, String cube, String variant) {
		Session s = sessions.get(key(database, cube, variant));
		return s != null && s.sessionId().equals(sessionId) ? s : null;
	}

	/** The open sessions of a user session. */
	public List<Session> sessions(String sessionId) {
		return sessions.values().stream().filter(s -> s.sessionId().equals(sessionId)).toList();
	}

	/**
	 * Why the cell {@code path} can't be written now because another user session edits its variant ("being edited by"),
	 * or null; the dialogs ask it when they open, so a planner learns it before typing a value.
	 */
	public String editedByOther(String sessionId, ICube cube, IElement[] path) {
		int plan = planDimension(cube);
		if (plan < 0 || path == null || plan >= path.length || path[plan] == null) {
			return null;
		}
		Session s = sessions.get(key(cube.getDatabase().getName(), cube.getName(), path[plan].getName()));
		return s != null && !s.sessionId().equals(sessionId) ? path[plan].getName() + " of " + cube.getName() + " is being edited by " + s.user() : null;
	}

	/** Who edits a cube's variant now, or null. */
	public String editedBy(String database, String cube, String variant) {
		Session s = sessions.get(key(database, cube, variant));
		return s != null ? s.user() : null;
	}

	/**
	 * The user session's edit session on the variant, opened by taking an area lock on its slice. Synchronized: a lock exists
	 * without its session only inside this method, so {@link #releaseOrphanedLocks} never takes a lock being opened for one.
	 */
	private synchronized Session open(String sessionId, String user, ICube cube, IElement variant) {
		String database = cube.getDatabase().getName();
		String k = key(database, cube.getName(), variant.getName());
		Session existing = sessions.get(k);
		if (existing != null) {
			if (!existing.sessionId().equals(sessionId)) {
				throw new PlanRefusedException(variant.getName() + " of " + cube.getName() + " is being edited by " + existing.user());
			}
			return existing;
		}
		int plan = planDimension(cube);
		IElement[][] area = new IElement[cube.getDimensions().length][];
		area[plan] = new IElement[] { variant };
		int lockId;
		try {
			lockId = cube.lockArea(area);
		} catch (Exception e) {
			if (releaseOrphanedLocks(cube) == 0) {
				throw new PlanRefusedException(variant.getName() + " of " + cube.getName() + " can't be edited now (" + e.getMessage() + ")");
			}
			try {
				lockId = cube.lockArea(area);
			} catch (Exception again) {
				throw new PlanRefusedException(variant.getName() + " of " + cube.getName() + " can't be edited now (" + again.getMessage() + ")");
			}
		}
		Session s = new Session(sessionId, user, database, cube.getName(), variant.getName(), lockId, Instant.now(), Instant.now(), 0);
		sessions.put(k, s);
		return s;
	}

	/**
	 * A write the engine refused: a session it opened (nothing written yet) is rolled back and dropped, so the variant isn't
	 * left locked for others until the idle commit; a session with earlier writes stays as it is.
	 */
	private void dropIfEmpty(ICube cube, Session s) {
		if (s.writes() > 0) {
			return;
		}
		try {
			cube.rollbackLock(s.lockId());
		} catch (Exception e) {
			log.warnf("Planning: releasing %s/%s after a refused write: %s", s.cube(), s.variant(), e.getMessage());
		}
		sessions.remove(key(s.database(), s.cube(), s.variant()));
	}

	/** Counts a write; a session committed or released in the meantime doesn't come back. */
	void written(Session s) {
		sessions.computeIfPresent(key(s.database(), s.cube(), s.variant()), (k, current) -> current.lockId() == s.lockId() ? current.written() : current);
	}

	private static Double numeric(ICube cube, IElement[] path) {
		try {
			ICell cell = cube.getCell(path);
			Object v = cell != null ? cell.getValue() : null;
			return v instanceof Number n ? n.doubleValue() : null;
		} catch (Exception e) {
			return null;
		}
	}

	private static String cellText(IElement[] path) {
		return Arrays.stream(path).map(IElement::getName).collect(Collectors.joining(" / "));
	}

	private void audit(PlanWrite.Kind kind, String user, String database, String cube, String variant, String cell, Double oldValue, Double newValue,
			String mode) {
		try {
			QuarkusTransaction.requiringNew().run(() -> {
				PlanWrite w = new PlanWrite();
				w.setKind(kind);
				w.setUsername(user);
				w.setAt(Instant.now());
				w.setDatabaseName(database);
				w.setCubeName(cube);
				w.setVariant(variant);
				w.setCell(cell);
				w.setOldValue(oldValue);
				w.setNewValue(newValue);
				w.setMode(mode);
				em.persist(w);
			});
		} catch (Exception e) {
			log.warnf("Planning audit not written (%s %s): %s", kind, cube, e.getMessage());
		}
	}

	/**
	 * Writes a cell of an open plan variant in the user's edit session (opened by the first write). A consolidated cell is
	 * spread onto its base cells by {@code mode}.
	 */
	public void write(String sessionId, String user, boolean mayPlan, ICube cube, IElement[] path, double value, PlanWriteMode mode) {
		write(sessionId, user, mayPlan, cube, path, value, mode, null);
	}

	/** {@link #write}, with where the value comes from (e.g. "forecast") noted in the audit beside the mode. */
	public void write(String sessionId, String user, boolean mayPlan, ICube cube, IElement[] path, double value, PlanWriteMode mode, String origin) {
		String refused = refusal(cube, path, mayPlan);
		if (refused != null) {
			throw new PlanRefusedException(refused);
		}
		IElement variant = path[planDimension(cube)];
		Session s = open(sessionId, user, cube, variant);
		Double old = numeric(cube, path);
		try {
			cube.writePlanCell(path, value, mode);
		} catch (Exception e) {
			dropIfEmpty(cube, s);
			throw new PlanRefusedException("The cell can't be written: " + e.getMessage());
		}
		written(s);
		audit(PlanWrite.Kind.WRITE, user, s.database(), s.cube(), s.variant(), cellText(path), old, value, mode.name() + (origin != null ? " (" + origin + ")" : ""));
	}

	/**
	 * What a planner's number means (cell and copy dialog): a change of the base in percent, a change by an amount, or the new
	 * total. The base is the cell's current value, the reference of "like a reference", or the source of a copy.
	 */
	public enum ValueKind {
		/** The base changed by the number in percent (5 = +5 %). */
		CHANGE_PERCENT("change by %"),
		/** The base changed by the number (an amount, + or -). */
		CHANGE_BY("change by"),
		/** The number is the new total. */
		SET_TO("set to");

		private final String label;

		ValueKind(String label) {
			this.label = label;
		}

		public String getLabel() {
			return label;
		}

		/** The new total from the base and the planner's number. */
		public double target(double base, double input) {
			return switch (this) {
			case CHANGE_PERCENT -> base * (1 + input / 100.0);
			case CHANGE_BY -> base + input;
			case SET_TO -> input;
			};
		}

		/** How the change is noted in the audit. */
		public String describe(double input) {
			return label + " " + input + (this == CHANGE_PERCENT ? " %" : "");
		}
	}

	/**
	 * Writes a cell of an open plan variant: the new total from the cell's current value and the planner's number
	 * ({@code kind}), spread by {@code mode} (proportionally or evenly) when the cell is consolidated.
	 */
	public void writeChange(String sessionId, String user, boolean mayPlan, ICube cube, IElement[] path, double input, ValueKind kind, PlanWriteMode mode) {
		Double current = numeric(cube, path);
		double base = current != null ? current : 0;
		if (kind == ValueKind.CHANGE_PERCENT && base == 0) {
			throw new PlanRefusedException("The cell is empty: a percentage changes nothing (use \"set to\" or \"change by\")");
		}
		write(sessionId, user, mayPlan, cube, path, kind.target(base, input), mode, kind == ValueKind.SET_TO ? null : kind.describe(input));
	}

	/** At most this many stored cells are read from a source ({@link #writeLikeReference}'s reference, {@link #copy}'s version) and from the target to clear. */
	static final int CELL_LIMIT = 5_000_000;

	/** What {@link #writeLikeReference} or {@link #copy} did: cells written, stored target cells cleared, source cells without a target cell. */
	public record CellsWritten(long written, long cleared, long unmapped, double unmappedValue) {
	}

	/**
	 * The reference cell of {@code path} for {@link #writeLikeReference}: {@code reference} in the plan dimension and, when
	 * {@code from}/{@code to} are given, in every time dimension the element whose name has {@code from} where the cell's has
	 * {@code to} (e.g. {@code 2026} → {@code 2025}, {@code 03.2026} → {@code 03.2025}). Refused when such an element is missing.
	 */
	public static IElement[] referencePath(ICube cube, IElement[] path, IElement reference, String from, String to) {
		int plan = planDimension(cube);
		IDimension[] dims = cube.getDimensions();
		boolean[] time = timeDimensions(cube, from, to);
		IElement[] ref = path.clone();
		ref[plan] = reference;
		for (int d = 0; d < dims.length; d++) {
			if (time[d] && path[d].getName().contains(to)) {
				String name = path[d].getName().replace(to, from);
				IElement e = dims[d].getElementByName(name);
				if (e == null) {
					throw new PlanRefusedException("The reference has no element " + name + " in " + dims[d].getName());
				}
				ref[d] = e;
			}
		}
		return ref;
	}

	/** Per dimension of the cube: a time dimension whose element names are shifted (only when {@code from} → {@code to} is a shift). */
	private static boolean[] timeDimensions(ICube cube, String from, String to) {
		return isShift(from, to) ? dimensionsOfType(cube, DimensionMetadataUtil.DimensionTypes.TIME) : new boolean[cube.getDimensions().length];
	}

	/**
	 * Writes {@code value} into the cell {@code path} of an open plan variant like a reference (Jedox "like", TM1 "like
	 * splash"): only the base cells the reference has get a value, in its proportions, and the stored base cells of the
	 * target cell that have no counterpart in the reference are cleared, so the cell then shows {@code value}. The reference is
	 * the same cell in plan element {@code reference} (the actual element or a variant), in time dimensions shifted from
	 * {@code to} to {@code from} ({@link #referencePath}); a reference base cell's target replaces {@code from} by {@code to} in
	 * its time elements' names (a day like 29.02.2024 without a counterpart is left out and reported). The number of cells is
	 * the reference's, so the splash limit of an empty consolidated cell doesn't apply. In the user's edit session, so undo
	 * takes it back.
	 */
	public CellsWritten writeLikeReference(String sessionId, String user, boolean mayPlan, ICube cube, IElement[] path, double input, ValueKind kind,
			IElement reference, String from, String to) {
		String refused = refusal(cube, path, mayPlan);
		if (refused != null) {
			throw new PlanRefusedException(refused);
		}
		int plan = planDimension(cube);
		PlanDimension roles = planRoles(cube, plan);
		if (reference == null || !(roles.isActual(reference) || roles.isVariant(reference))) {
			throw new PlanRefusedException("Choose the version to plan like (the real data or a plan variant)");
		}
		boolean[] time = timeDimensions(cube, from, to);
		IElement[] refPath = referencePath(cube, path, reference, from, to);
		if (Arrays.equals(refPath, path)) {
			throw new PlanRefusedException("The reference is the cell itself: choose another version or period");
		}
		IElement variant = path[plan];
		Mapped m = mapCells(cube, area(refPath), plan, variant, time, from, to);
		if (m.sum() == 0) {
			throw new PlanRefusedException("The reference " + cellText(refPath) + " has no values" + (m.unmapped() > 0 ? " that have a counterpart here" : ""));
		}
		double value = kind.target(m.sum(), input); // the base is the reference (its cells that have a counterpart here)
		double factor = value / m.sum();
		m.targets().replaceAll((k, r) -> r * factor);
		long cleared = clearOthers(cube, area(path), m.targets());
		Session s = open(sessionId, user, cube, variant);
		Double old = numeric(cube, path);
		try {
			writeCells(cube, m.targets(), "The cell can't be written: ");
		} catch (RuntimeException e) {
			dropIfEmpty(cube, s);
			throw e;
		}
		written(s);
		String mode = "LIKE " + reference.getName() + (isShift(from, to) ? " " + from + "→" + to : "") + (kind != ValueKind.SET_TO ? ", " + kind.describe(input) : "");
		audit(PlanWrite.Kind.WRITE, user, s.database(), s.cube(), s.variant(), cellText(path), old, value, mode);
		return new CellsWritten(m.targets().size() - cleared, cleared, m.unmapped(), m.unmappedValue());
	}

	/**
	 * Copies a version: the stored cells of plan element {@code from} (the actual element or a variant) onto the open variant
	 * {@code to}, changed as {@code kind} and {@code input} say, the base being the source's total: a percentage changes
	 * every cell; "change by" and "set to" scale the source to the new total, in its proportions, and need a {@code measure}
	 * (an element of the cube's measure dimension; only that measure is copied, the variant's other measures stay) when the
	 * cube has a measure dimension. Optionally for a period ({@code periodDimension}, {@code fromPeriod} → {@code toPeriod},
	 * e.g. last year's actual figures as next year's budget): a cell's time elements are mapped by name in every time
	 * dimension of the cube (the periods' year replaced, or without one their names in the chosen dimension), 01.03.2025 →
	 * 01.03.2026; a day without a counterpart is left out. The variant's cells in the copied area (period, measure) are
	 * replaced; the rest stays. A whole version by percentage is copied by the engine. Not while
	 * somebody edits {@code to}.
	 */
	public CellsWritten copy(String user, boolean mayPlan, ICube cube, IElement from, IElement to, ValueKind kind, double input, IDimension periodDimension,
			IElement fromPeriod, IElement toPeriod, IElement measure) {
		checkCopy(cube, from, to, mayPlan);
		int plan = planDimension(cube);
		IDimension[] dims = cube.getDimensions();
		int measures = measureDimension(cube);
		if (kind != ValueKind.CHANGE_PERCENT && measures >= 0 && measure == null) {
			throw new PlanRefusedException("\"" + kind.getLabel() + "\" needs a measure: an amount over several measures makes no sense");
		}
		int period = -1;
		if (periodDimension != null) {
			for (int d = 0; d < dims.length; d++) {
				if (dims[d].getName().equals(periodDimension.getName())) {
					period = d;
				}
			}
			if (period < 0 || period == plan || fromPeriod == null || toPeriod == null) {
				throw new PlanRefusedException("Choose a period dimension of the cube and the periods to copy from and onto");
			}
		}
		if (from.equals(to) && (period < 0 || fromPeriod.equals(toPeriod))) {
			throw new PlanRefusedException("A version can't be copied onto itself in the same period");
		}
		if (period < 0 && kind == ValueKind.CHANGE_PERCENT) {
			long n = copyVersion(user, cube, plan, from, to, kind.target(1, input));
			return new CellsWritten(n, 0, 0, 0);
		}
		boolean[] time = new boolean[dims.length];
		String[] shift = { "", "" };
		if (period >= 0) {
			shift = periodShift(fromPeriod, toPeriod);
			// a year shifts every time dimension (a day, a month, the year); other names only the chosen dimension
			if (YEAR.matcher(shift[0]).matches()) {
				time = timeDimensions(cube, shift[0], shift[1]);
			}
			time[period] = !shift[0].equals(shift[1]);
		}
		IElement[][] source = new IElement[dims.length][];
		IElement[][] target = new IElement[dims.length][];
		source[plan] = new IElement[] { from };
		target[plan] = new IElement[] { to };
		if (period >= 0) {
			source[period] = new IElement[] { fromPeriod };
			target[period] = new IElement[] { toPeriod };
		}
		if (measure != null && measures >= 0 && kind != ValueKind.CHANGE_PERCENT) {
			source[measures] = new IElement[] { measure };
			target[measures] = new IElement[] { measure };
		}
		Mapped m = mapCells(cube, source, plan, to, time, shift[0], shift[1]);
		if (kind != ValueKind.CHANGE_PERCENT && m.sum() == 0) {
			throw new PlanRefusedException(from.getName() + (period >= 0 ? " " + fromPeriod.getName() : "") + (measure != null ? " / " + measure.getName() : "")
					+ " has no values to distribute the amount like");
		}
		double factor = kind == ValueKind.CHANGE_PERCENT ? kind.target(1, input) : kind.target(m.sum(), input) / m.sum();
		m.targets().replaceAll((k, r) -> r * factor);
		long cleared = clearOthers(cube, target, m.targets());
		writeCells(cube, m.targets(), "The version can't be copied: ");
		audit(PlanWrite.Kind.COPY, user, cube.getDatabase().getName(), cube.getName(), to.getName(),
				from.getName() + (period >= 0 ? " " + fromPeriod.getName() + " → " + toPeriod.getName() : "") + (measure != null ? " / " + measure.getName() : ""),
				null, factor, kind.describe(input));
		saveSoon();
		return new CellsWritten(m.targets().size() - cleared, cleared, m.unmapped(), m.unmappedValue());
	}

	/** The text replaced in time element names when copying from one period to another: their years (2025 → 2026), else their names. */
	static String[] periodShift(IElement fromPeriod, IElement toPeriod) {
		String a = yearIn(fromPeriod.getName());
		String b = yearIn(toPeriod.getName());
		return a != null && b != null ? new String[] { a, b } : new String[] { fromPeriod.getName(), toPeriod.getName() };
	}

	/** The cells read from a source area, mapped onto the target, summed by target cell; the source cells without a target. */
	private record Mapped(Map<List<Integer>, Double> targets, double sum, long unmapped, double unmappedValue) {
	}

	/**
	 * Reads the stored base cells of {@code area} and maps each onto its target: plan element {@code variant}, and in the
	 * dimensions marked {@code time} the base element whose name has {@code to} where the source's has {@code from}.
	 */
	private static Mapped mapCells(ICube cube, IElement[][] area, int plan, IElement variant, boolean[] time, String from, String to) {
		IDimension[] dims = cube.getDimensions();
		Map<List<Integer>, Double> targets = new LinkedHashMap<>();
		Map<Long, Integer> shifted = new HashMap<>(); // per time dimension and element id of the source: the target's id (-1: none)
		double sum = 0;
		long unmapped = 0;
		double unmappedValue = 0;
		try (ICellsExporter reader = cube.getCellsExporter(area, exportContext())) {
			long read = 0;
			while (reader.hasNext()) {
				ICell cell = reader.next();
				if (++read > CELL_LIMIT) {
					throw new PlanRefusedException("The source has more than " + CELL_LIMIT + " cells: choose a smaller one");
				}
				double r = cell.getValue() instanceof Number n ? n.doubleValue() : 0;
				if (r == 0) {
					continue;
				}
				List<Integer> ids = new ArrayList<>(cell.getPathIds());
				ids.set(plan, variant.getId().intValue());
				boolean ok = true;
				for (int d = 0; d < dims.length && ok; d++) {
					if (time[d]) {
						IDimension dim = dims[d];
						long refId = ids.get(d);
						int id = shifted.computeIfAbsent(((long) d << 32) | refId, k -> targetElement(dim, refId, from, to));
						ok = id >= 0;
						ids.set(d, id);
					}
				}
				if (!ok) {
					unmapped++;
					unmappedValue += r;
					continue;
				}
				targets.merge(ids, r, Double::sum);
				sum += r;
			}
		} catch (PlanRefusedException e) {
			throw e;
		} catch (Exception e) {
			throw new PlanRefusedException("The source can't be read: " + e.getMessage());
		}
		return new Mapped(targets, sum, unmapped, unmappedValue);
	}

	/**
	 * Whether {@code version} has a value other than 0 in {@code period} of {@code periodDimension} (the copy dialog's choice
	 * of the year to copy from); reads up to the first such cell.
	 */
	public static boolean hasValues(ICube cube, IElement version, IDimension periodDimension, IElement period) {
		IDimension[] dims = cube.getDimensions();
		IElement[][] area = new IElement[dims.length][];
		area[planDimension(cube)] = new IElement[] { version };
		for (int d = 0; d < dims.length; d++) {
			if (dims[d].getName().equals(periodDimension.getName())) {
				area[d] = new IElement[] { period };
			}
		}
		try (ICellsExporter reader = cube.getCellsExporter(area, exportContext())) {
			while (reader.hasNext()) {
				if (reader.next().getValue() instanceof Number n && n.doubleValue() != 0) {
					return true;
				}
			}
		} catch (Exception e) {
			return false;
		}
		return false;
	}

	/** Adds a 0 for every stored base cell of {@code area} that isn't among {@code targets}; how many. */
	private static long clearOthers(ICube cube, IElement[][] area, Map<List<Integer>, Double> targets) {
		long cleared = 0;
		try (ICellsExporter reader = cube.getCellsExporter(area, exportContext())) {
			long read = 0;
			while (reader.hasNext()) {
				ICell cell = reader.next();
				if (++read > CELL_LIMIT) {
					throw new PlanRefusedException("The target has more than " + CELL_LIMIT + " stored cells: choose a smaller one");
				}
				List<Integer> ids = cell.getPathIds();
				if (!targets.containsKey(ids)) {
					targets.put(new ArrayList<>(ids), 0.0);
					cleared++;
				}
			}
		} catch (PlanRefusedException e) {
			throw e;
		} catch (Exception e) {
			throw new PlanRefusedException("The target can't be read: " + e.getMessage());
		}
		return cleared;
	}

	private static void writeCells(ICube cube, Map<List<Integer>, Double> targets, String failure) {
		if (targets.isEmpty()) {
			return;
		}
		IDimension[] dims = cube.getDimensions();
		IElement[][] paths = new IElement[targets.size()][];
		Object[] values = new Object[targets.size()];
		int i = 0;
		try {
			for (Map.Entry<List<Integer>, Double> t : targets.entrySet()) {
				IElement[] p = new IElement[dims.length];
				for (int d = 0; d < dims.length; d++) {
					p[d] = dims[d].getElementById(t.getKey().get(d));
				}
				paths[i] = p;
				values[i++] = t.getValue();
			}
			cube.loadCells(paths, values, cube.getCellLoadContext(ICube.SplashMode.SPLASH_NOSPLASHING, Math.max(1, paths.length), false, false), null);
		} catch (Exception e) {
			throw new PlanRefusedException(failure + e.getMessage());
		}
	}

	/** The target of a reference base element of a time dimension: {@code from} replaced by {@code to} in its name; -1 when missing or not a base element. */
	private static int targetElement(IDimension dim, long refId, String from, String to) {
		try {
			IElement ref = dim.getElementById(refId);
			if (ref == null) {
				return -1;
			}
			if (!ref.getName().contains(from)) {
				return (int) refId; // not period-bound (e.g. a month of a Months dimension): the same element
			}
			IElement target = dim.getElementByName(ref.getName().replace(from, to));
			return target != null && target.getChildCount() == 0 ? target.getId().intValue() : -1;
		} catch (Exception e) {
			return -1;
		}
	}

	private static IElement[][] area(IElement[] path) {
		IElement[][] area = new IElement[path.length][];
		for (int d = 0; d < path.length; d++) {
			area[d] = new IElement[] { path[d] };
		}
		return area;
	}

	private static CellExportContext exportContext() {
		CellExportContext context = new CellExportContext(ICube.CellsExportType.ONLY_NUMERIC, 100_000, false, true, true);
		context.setLimit(CELL_LIMIT + 1);
		return context;
	}

	/**
	 * A lock on a cube of the database as the OLAP manager and {@code /api/olap} list it: {@code area} names the elements per
	 * dimension ("all" dimensions left out), {@code session} the planning session holding it, or null: a lock no session
	 * holds is orphaned (taken before the last restart, which the engine keeps with the data) or an ETL cube load's whole-cube
	 * lock while it runs.
	 */
	public record LockInfo(String database, String cube, int id, boolean whole, String area, int writes, Session session) {
	}

	/** The locks on the database's cubes (engines without lock listing, i.e. not embedded fluxolap: none). */
	public List<LockInfo> locks(IDatabase database) {
		List<LockInfo> result = new ArrayList<>();
		for (ICube cube : database.getCubes()) {
			List<CubeLock> locks;
			try {
				locks = cube.getLocks();
			} catch (JocUnsupportedException e) {
				return result;
			} catch (Exception e) {
				log.warnf("Locks of %s/%s not listed: %s", database.getName(), cube.getName(), e.getMessage());
				continue;
			}
			for (CubeLock l : locks) {
				Session owner = sessions.values().stream()
						.filter(x -> x.database().equals(database.getName()) && x.cube().equals(cube.getName()) && x.lockId() == l.id())
						.findFirst().orElse(null);
				result.add(new LockInfo(database.getName(), cube.getName(), l.id(), l.whole(), areaText(cube, l), l.writes(), owner));
			}
		}
		return result;
	}

	/**
	 * Rolls back the area locks on the cube that no session of this service holds and returns how many. Only planning takes
	 * area locks (ETL cube loads take whole-cube ones, left alone), and it registers each one with its session at once
	 * ({@link #open}), so such a lock is orphaned: left by an engine stopped without the shutdown commit, whose data file
	 * kept it. Called when a planning write finds its variant locked, so a crash doesn't block a variant until someone
	 * releases the lock in the OLAP explorer. Audited as RELEASE, user {@code system}, mode ORPHANED.
	 */
	private int releaseOrphanedLocks(ICube cube) {
		List<CubeLock> locks;
		try {
			locks = cube.getLocks();
		} catch (Exception e) {
			return 0;
		}
		String database = cube.getDatabase().getName();
		java.util.Set<Integer> held = sessions.values().stream().filter(x -> x.database().equals(database) && x.cube().equals(cube.getName()))
				.map(Session::lockId).collect(Collectors.toSet());
		int released = 0;
		for (CubeLock lock : locks) {
			if (lock.whole() || held.contains(lock.id())) {
				continue;
			}
			try {
				cube.rollbackLock(lock.id());
				released++;
				log.warnf("Planning: orphaned lock %d on %s/%s (%s, %d writes, held by no session) rolled back", lock.id(), database, cube.getName(),
						areaText(cube, lock), lock.writes());
				audit(PlanWrite.Kind.RELEASE, "system", database, cube.getName(), lockedVariant(cube, lock), areaText(cube, lock), null, (double) lock.writes(),
						"ORPHANED");
			} catch (Exception e) {
				log.warnf("Planning: orphaned lock %d on %s/%s not rolled back: %s", lock.id(), database, cube.getName(), e.getMessage());
			}
		}
		if (released > 0) {
			saveSoon();
		}
		return released;
	}

	/** The one plan element an area lock names (a planning session's lock), or null. */
	private static String lockedVariant(ICube cube, CubeLock lock) {
		int plan = planDimension(cube);
		IElement[] elements = plan >= 0 && lock.area() != null && plan < lock.area().length ? lock.area()[plan] : null;
		return elements != null && elements.length == 1 ? elements[0].getName() : null;
	}

	private static String areaText(ICube cube, CubeLock lock) {
		if (lock.whole()) {
			return "whole cube";
		}
		IDimension[] dims = cube.getDimensions();
		List<String> parts = new ArrayList<>();
		for (int d = 0; d < dims.length && d < lock.area().length; d++) {
			IElement[] elements = lock.area()[d];
			if (elements != null) {
				String names = Arrays.stream(elements).limit(5).map(IElement::getName).collect(Collectors.joining(", "));
				parts.add(dims[d].getName() + ": " + names + (elements.length > 5 ? " … (" + elements.length + ")" : ""));
			}
		}
		return parts.isEmpty() ? "every cell" : String.join("; ", parts);
	}

	/**
	 * Releases a lock by hand (OLAP manager, {@code DELETE /api/olap/.../locks/{id}}): an area lock is rolled back (its
	 * journaled writes undone), a whole-cube lock (no journal) committed. A planning session holding it ends; its planner's
	 * next write opens a new one. Audited as RELEASE, mode BY HAND, for an area lock.
	 */
	public void release(ICube cube, int lockId, String user) {
		CubeLock lock = cube.getLocks().stream().filter(l -> l.id() == lockId).findFirst()
				.orElseThrow(() -> new PlanRefusedException("Cube " + cube.getName() + " has no lock " + lockId + " (any more)"));
		String database = cube.getDatabase().getName();
		Session owner = sessions.values().stream().filter(x -> x.database().equals(database) && x.cube().equals(cube.getName()) && x.lockId() == lockId)
				.findFirst().orElse(null);
		if (lock.whole()) {
			cube.commitLock(lockId);
		} else {
			cube.rollbackLock(lockId);
		}
		if (owner != null) {
			sessions.remove(key(owner.database(), owner.cube(), owner.variant()));
		}
		log.infof("Lock %d on %s/%s (%s, %d writes%s) released by %s", lockId, database, cube.getName(), lock.whole() ? "whole cube" : "rolled back",
				lock.writes(), owner != null ? ", session of " + owner.user() : "", user);
		if (!lock.whole()) {
			audit(PlanWrite.Kind.RELEASE, user, database, cube.getName(), owner != null ? owner.variant() : lockedVariant(cube, lock), areaText(cube, lock), null,
					(double) lock.writes(), "BY HAND");
		}
		saveSoon();
	}

	/** Keeps every write of the session and releases the lock; the engine is saved shortly after. */
	public void commit(String sessionId, String database, String cube, String variant) {
		Session s = session(sessionId, database, cube, variant);
		if (s != null) {
			commit(s);
		}
	}

	/**
	 * Only a commit the engine accepted ends the session. After a failed one the writes are still under the lock: without its
	 * session the lock would count as orphaned, and the next planner's write would roll the writes back.
	 */
	private void commit(Session s) {
		ICube cube = null;
		try {
			cube = findCube(s);
			if (cube != null) {
				cube.commitLock(s.lockId());
			}
		} catch (Exception e) {
			log.warnf("Planning commit of %s/%s: %s", s.cube(), s.variant(), e.getMessage());
			if (cube == null || isHeld(cube, s.lockId())) {
				throw new PlanRefusedException(s.variant() + " of " + s.cube() + " can't be saved now, its changes are kept: " + e.getMessage());
			}
			sessions.remove(key(s.database(), s.cube(), s.variant()));
			throw new PlanRefusedException("The lock on " + s.variant() + " of " + s.cube() + " is not there any more (" + e.getMessage()
					+ "): check the values written last");
		}
		sessions.remove(key(s.database(), s.cube(), s.variant()));
		if (cube == null) {
			log.warnf("Planning commit of %s/%s: the cube is not there any more", s.cube(), s.variant());
			return;
		}
		audit(PlanWrite.Kind.COMMIT, s.user(), s.database(), s.cube(), s.variant(), null, null, (double) s.writes(), null);
		saveSoon();
	}

	/** A commit nobody waits for; an idle session is tried again a minute later. */
	private void commitQuietly(Session s) {
		try {
			commit(s);
		} catch (RuntimeException e) {
			log.debugf("Planning session of %s not committed: %s", s.user(), e.getMessage());
		}
	}

	private static boolean isHeld(ICube cube, int lockId) {
		try {
			return cube.getLocks().stream().anyMatch(l -> l.id() == lockId);
		} catch (Exception e) {
			return true; // not known: keep the session
		}
	}

	/** Undoes every write of the session and releases the lock. */
	public void undo(String sessionId, String database, String cube, String variant) {
		Session s = session(sessionId, database, cube, variant);
		if (s == null) {
			return;
		}
		ICube c = cube(s);
		if (c == null) {
			throw new PlanRefusedException("Cube " + s.cube() + " is not there any more");
		}
		c.rollbackLock(s.lockId());
		sessions.remove(key(s.database(), s.cube(), s.variant()));
		audit(PlanWrite.Kind.UNDO, s.user(), s.database(), s.cube(), s.variant(), null, null, (double) s.writes(), null);
	}

	/** A copy onto {@code to}: refused when the user may not plan it (an open variant) or somebody edits it. */
	private void checkCopy(ICube cube, IElement from, IElement to, boolean mayPlan) {
		IElement[] path = new IElement[cube.getDimensions().length];
		Arrays.fill(path, from); // only the plan position is checked; the others just need to be present
		path[planDimension(cube)] = to;
		String refused = refusal(cube, path, mayPlan);
		if (refused != null) {
			throw new PlanRefusedException(refused);
		}
		String editor = editedBy(cube.getDatabase().getName(), cube.getName(), to.getName());
		if (editor != null) {
			throw new PlanRefusedException(to.getName() + " is being edited by " + editor);
		}
	}

	/** {@link #copy} of a whole version by a factor: the engine copies the plan element's slice; {@code to}'s cells are replaced. */
	private long copyVersion(String user, ICube cube, int plan, IElement from, IElement to, double factor) {
		long written = cube.copySlice(cube.getDimensions()[plan], from, to, factor);
		audit(PlanWrite.Kind.COPY, user, cube.getDatabase().getName(), cube.getName(), to.getName(), from.getName(), null, factor, null);
		saveSoon();
		return written;
	}

	/** The latest audit entries of a cube's cell (newest first). */
	public List<PlanWrite> history(String database, String cube, IElement[] path, int max) {
		return QuarkusTransaction.joiningExisting()
				.call(() -> em.createQuery("from PlanWrite where databaseName = :db and cubeName = :cube and cell = :cell order by at desc", PlanWrite.class)
						.setParameter("db", database).setParameter("cube", cube).setParameter("cell", cellText(path)).setMaxResults(max).getResultList());
	}

	/** Commits every session of a user session that ended. */
	public void sessionEnded(String sessionId) {
		for (Session s : sessions(sessionId)) {
			log.infof("Planning session of %s on %s/%s: the user's session ended, committed", s.user(), s.cube(), s.variant());
			commitQuietly(s);
		}
	}

	void closeIdle() {
		Instant limit = Instant.now().minus(IDLE);
		for (Session s : new ArrayList<>(sessions.values())) {
			if (s.lastWrite().isBefore(limit)) {
				log.infof("Planning session of %s on %s/%s idle: committed", s.user(), s.cube(), s.variant());
				commitQuietly(s);
			}
		}
	}

	private ICube cube(Session s) {
		try {
			return findCube(s);
		} catch (Exception e) {
			return null;
		}
	}

	ICube findCube(Session s) throws Exception {
		IDatabase db = ConnectionManager.getInstance().getConnection(null).getDatabaseByName(s.database());
		return db != null ? db.getCubeByName(s.cube()) : null;
	}

	/** Saves the engine a few seconds after the last commit (several commits in a row: one save). */
	private void saveSoon() {
		ScheduledFuture<?> previous = pendingSave;
		if (previous != null) {
			previous.cancel(false);
		}
		pendingSave = background.schedule(() -> {
			try {
				ConnectionManager.getInstance().save();
				log.debug("Planning: OLAP data saved after a commit");
			} catch (Exception e) {
				log.warnf("Planning: saving the OLAP data failed: %s", e.getMessage());
			}
		}, 3, TimeUnit.SECONDS);
	}
}

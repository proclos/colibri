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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.plan.PlanAccess;
import com.proclos.colibriweb.olap.plan.PlanService;
import com.proclos.colibriweb.olap.plan.PlanService.CellsWritten;
import com.proclos.colibriweb.olap.plan.PlanService.PlanRefusedException;
import com.proclos.colibriweb.olap.plan.PlanService.ValueKind;
import com.proclos.colibriweb.olap.plan.PlanWrite;
import com.proclos.colibriweb.system.Security;
import com.proclos.etl.core.util.PlanDimension;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.JocCapability;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response.Status;

/**
 * OLAP planning through the API (and the KJUB MCP server's planning tools, which call it): the planning cubes of a
 * connection, writing a cell of an open plan variant, copying a version, the caller's edit sessions with save and undo,
 * and a cell's history. The same rules as planning in a View ({@link PlanService}): the permission {@code plan} (roles
 * planner, viewadmin), the connection readable, the embedded engine. In addition every cell must lie within the caller's
 * dimension access: a total is written only when the caller sees all of its parts, a copy only by a caller without
 * restrictions on the cube. API writes have an edit session of their own per user ({@link #sessionId}), apart from the
 * user's browser sessions: saved by {@code /save}, taken back by {@code /undo}, saved by itself after 30 minutes without a
 * write.
 */
@Path("/api/olap/planning")
@Tag(name = "OLAP planning", description = "Planning: write plan variants of cubes with a plan dimension, copy versions, save or undo")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PlanningResource {

	@Inject
	OlapRestSupport support;

	@Inject
	PlanService plans;

	@Inject
	PlanAccess access;

	/** The edit session of a user's API and MCP writes, apart from their browser sessions. */
	public static String sessionId(String user) {
		return "api:" + user;
	}

	// -------------------- payloads --------------------

	@Schema(description = "A plan variant: open (writable) or locked; editedBy: who has an open edit session on it")
	public record Variant(String name, String state, String editedBy) {
	}

	@Schema(description = "A cube with a plan dimension: its actual element (the real data, read-only), the plan variants, the comparisons "
			+ "(consolidations of the plan dimension, read-only), its measure and time dimensions")
	public record PlanningCube(String cube, List<String> dimensions, String planDimension, String actual, List<Variant> variants,
			List<String> comparisons, String measureDimension, List<String> timeDimensions) {
	}

	@Schema(description = "The planning cubes of a connection; mayPlan: the caller has the permission plan (roles planner, viewadmin)")
	public record PlanningCubes(Long connectionId, String database, boolean mayPlan, List<PlanningCube> cubes) {
	}

	@Schema(description = "A cell of a cube: dimension name -> element name. A dimension left out takes its single top element.")
	public static class CellRequest {
		public Long connectionId;
		public String cube;
		public Map<String, String> cell;
	}

	public static class Like {
		@Schema(description = "The version whose figures give the proportions (default: the actual element)")
		public String reference;
		@Schema(description = "With to: the period of the reference, as it appears in time element names (e.g. 2026 to plan 2027 like 2026)")
		public String from;
		@Schema(description = "With from: the cell's period in the same notation (e.g. 2027)")
		public String to;
	}

	public static class WriteRequest extends CellRequest {
		@Schema(description = "The number; what it means is kind")
		public Double value;
		@Schema(description = "SET_TO (default): the new value; CHANGE_BY: added to the current value; CHANGE_PERCENT: the current value changed by "
				+ "this many percent (5 = +5 %). With like, the base is the reference's value")
		public String kind;
		@Schema(description = "A total: PROPORTIONAL (default; its parts keep their proportions, empty parts are filled evenly) or EVENLY")
		public String spread;
		@Schema(description = "Plan like a reference: the total is spread in the proportions of the reference, onto only the cells it has")
		public Like like;
	}

	public record Session(String database, String cube, String variant, int writes, String started, String lastWrite) {
	}

	public record WriteResult(String cube, Map<String, String> cell, Double before, Double after, Long written, Long cleared, Long unmapped,
			Session session) {
	}

	public static class Period {
		@Schema(description = "A dimension of the cube, usually its time dimension")
		public String dimension;
		public String from;
		public String to;
	}

	public static class CopyRequest {
		public Long connectionId;
		public String cube;
		@Schema(description = "The version copied: the actual element or a variant")
		public String from;
		@Schema(description = "The open plan variant copied onto")
		public String to;
		@Schema(description = "CHANGE_PERCENT (default; every number changed by value percent, 0: an exact copy), SET_TO (the measure's total "
				+ "becomes value, in the proportions of what is copied), CHANGE_BY (that total changed by value). SET_TO and CHANGE_BY need measure")
		public String kind;
		public Double value;
		@Schema(description = "Only this period, onto another period (days and months follow the year); without: the whole version")
		public Period period;
		@Schema(description = "SET_TO and CHANGE_BY: the measure copied; the variant's other measures stay")
		public String measure;
	}

	public record CopyResult(String cube, String from, String to, long written, long cleared, long unmapped, double unmappedValue) {
	}

	public static class SessionRequest {
		@Schema(description = "Only the sessions on this connection's database (default: all of the caller's API sessions)")
		public Long connectionId;
		@Schema(description = "Only this cube")
		public String cube;
		@Schema(description = "Only this variant")
		public String variant;
	}

	public record SessionsResult(List<Session> sessions) {
	}

	public static class HistoryRequest extends CellRequest {
		@Schema(description = "Most entries, newest first (default 10, at most 100)")
		public Integer limit;
	}

	public record HistoryEntry(String kind, String user, String at, String variant, String cell, Double before, Double value, String mode) {
	}

	public record HistoryResult(String cube, Map<String, String> cell, List<HistoryEntry> entries) {
	}

	// -------------------- endpoints --------------------

	@GET
	@Path("/cubes")
	@Operation(summary = "The planning cubes of a connection", description = "The cubes with a plan dimension: their actual element, plan variants "
			+ "(open or locked, and who edits them), comparisons, measure and time dimensions. 501 when the connection's engine has no planning "
			+ "(the free edition).")
	public PlanningCubes cubes(@QueryParam("connectionId") Long connectionId) {
		Connection connection = requireConnection(connectionId);
		IDatabase db = planningDatabase(connection);
		List<PlanningCube> result = new ArrayList<>();
		for (ICube cube : PlanService.planningCubes(db)) {
			int plan = PlanService.planDimension(cube);
			PlanDimension roles = PlanService.planRoles(cube, plan);
			IDimension planDim = cube.getDimensions()[plan];
			List<Variant> variants = new ArrayList<>();
			for (IElement v : roles.getVariants()) {
				variants.add(new Variant(v.getName(), roles.isOpen(v) ? PlanDimension.OPEN : PlanDimension.LOCKED,
						plans.editedBy(db.getName(), cube.getName(), v.getName())));
			}
			List<String> comparisons = new ArrayList<>();
			for (IElement e : planDim.getElements()) {
				if (e.getChildCount() > 0) {
					comparisons.add(e.getName());
				}
			}
			int measure = PlanService.measureDimension(cube);
			List<String> dims = new ArrayList<>();
			for (IDimension d : cube.getDimensions()) {
				dims.add(d.getName());
			}
			result.add(new PlanningCube(cube.getName(), dims, planDim.getName(), roles.getActualName(), variants, comparisons,
					measure >= 0 ? cube.getDimensions()[measure].getName() : null, PlanService.timeDimensionNames(cube)));
		}
		return new PlanningCubes(connection.getId(), db.getName(), mayPlan(), result);
	}

	@POST
	@Path("/write")
	@Operation(summary = "Write a cell of a plan variant", description = "In the caller's API edit session on the variant (opened by the first "
			+ "write; others can't write the variant until it is saved or undone, but see the values at once). A total is spread onto its parts. "
			+ "Refused (409) for the actual element, a comparison, a locked variant, a variant somebody else edits; 403 without the permission "
			+ "plan or for a cell outside the caller's dimension access.")
	public WriteResult write(WriteRequest request) {
		if (request == null || request.value == null) {
			throw OlapApiException.badRequest("connectionId, cube and value are required");
		}
		ColibriUser user = support.currentUser();
		Connection connection = requireConnection(request.connectionId);
		ICube cube = planningCube(connection, request.cube);
		IElement[] path = path(cube, request.cell);
		requirePlanner();
		requireVisible(user, connection, cube, path);
		ValueKind kind = kind(request.kind, ValueKind.SET_TO);
		Double before = value(cube, path);
		String sid = sessionId(user.getUsername());
		CellsWritten w = null;
		try {
			if (request.like != null) {
				IDimension planDim = cube.getDimensions()[PlanService.planDimension(cube)];
				String referenceName = request.like.reference != null && !request.like.reference.isBlank() ? request.like.reference
						: PlanService.planRoles(cube, PlanService.planDimension(cube)).getActualName();
				IElement reference = element(planDim, referenceName);
				w = plans.writeLikeReference(sid, user.getUsername(), true, cube, path, request.value, kind, reference, blank(request.like.from),
						blank(request.like.to));
			} else {
				plans.writeChange(sid, user.getUsername(), true, cube, path, request.value, kind, spread(request.spread));
			}
		} catch (PlanRefusedException e) {
			throw OlapApiException.conflict(e.getMessage());
		}
		IElement variant = path[PlanService.planDimension(cube)];
		PlanService.Session s = plans.session(sid, cube.getDatabase().getName(), cube.getName(), variant.getName());
		return new WriteResult(cube.getName(), names(cube, path), before, value(cube, path), w != null ? w.written() : null,
				w != null ? w.cleared() : null, w != null ? w.unmapped() : null, s != null ? session(s) : null);
	}

	@POST
	@Path("/copy")
	@Operation(summary = "Copy a version onto a plan variant", description = "The actual element's or a variant's cells onto an open variant, "
			+ "changed by a percentage or scaled to a total; with a period only that period, onto another one (e.g. 2026 onto 2027). The "
			+ "variant's cells in the copied area are replaced, the rest stays. Saved at once, no edit session. Needs the permission plan and "
			+ "no dimension access restrictions on the cube; refused (409) while somebody edits the variant.")
	public CopyResult copy(CopyRequest request) {
		if (request == null || request.from == null || request.to == null) {
			throw OlapApiException.badRequest("connectionId, cube, from and to are required");
		}
		ColibriUser user = support.currentUser();
		Connection connection = requireConnection(request.connectionId);
		ICube cube = planningCube(connection, request.cube);
		requirePlanner();
		String restricted = access.copyRefusal(user, connection, cube);
		if (restricted != null) {
			throw OlapApiException.forbidden(restricted);
		}
		IDimension planDim = cube.getDimensions()[PlanService.planDimension(cube)];
		ValueKind kind = kind(request.kind, ValueKind.CHANGE_PERCENT);
		IDimension periodDim = null;
		IElement fromPeriod = null;
		IElement toPeriod = null;
		if (request.period != null) {
			periodDim = dimension(cube, request.period.dimension);
			fromPeriod = element(periodDim, request.period.from);
			toPeriod = element(periodDim, request.period.to);
		}
		IElement measure = null;
		if (request.measure != null && !request.measure.isBlank()) {
			int m = PlanService.measureDimension(cube);
			if (m < 0) {
				throw OlapApiException.badRequest("Cube " + cube.getName() + " has no measure dimension");
			}
			measure = element(cube.getDimensions()[m], request.measure);
		}
		try {
			CellsWritten w = plans.copy(user.getUsername(), true, cube, element(planDim, request.from), element(planDim, request.to), kind,
					request.value != null ? request.value : 0, periodDim, fromPeriod, toPeriod, measure);
			return new CopyResult(cube.getName(), request.from, request.to, w.written(), w.cleared(), w.unmapped(), w.unmappedValue());
		} catch (PlanRefusedException e) {
			throw OlapApiException.conflict(e.getMessage());
		}
	}

	@GET
	@Path("/sessions")
	@Operation(summary = "The caller's open API edit sessions", description = "One per cube and variant written through the API or MCP and not yet "
			+ "saved or undone. A session is saved by itself after 30 minutes without a write.")
	public SessionsResult sessions() {
		requirePlanner();
		return new SessionsResult(plans.sessions(sessionId(support.currentUser().getUsername())).stream().map(PlanningResource::session).toList());
	}

	@POST
	@Path("/save")
	@Operation(summary = "Save the caller's API edit sessions", description = "Keeps their writes and frees the variants for others; all of the "
			+ "caller's API sessions, or those of a connection, cube, variant. Answers the sessions saved.")
	public SessionsResult save(SessionRequest request) {
		requirePlanner();
		List<PlanService.Session> chosen = chosen(request);
		try {
			for (PlanService.Session s : chosen) {
				plans.commit(s.sessionId(), s.database(), s.cube(), s.variant());
			}
		} catch (PlanRefusedException e) {
			throw OlapApiException.conflict(e.getMessage());
		}
		return new SessionsResult(chosen.stream().map(PlanningResource::session).toList());
	}

	@POST
	@Path("/undo")
	@Operation(summary = "Undo the caller's API edit sessions", description = "Takes back every write since the session began and frees the variants; "
			+ "all of the caller's API sessions, or those of a connection, cube, variant. Answers the sessions undone. A copy has no session: "
			+ "copy back, or write the cells again.")
	public SessionsResult undo(SessionRequest request) {
		requirePlanner();
		List<PlanService.Session> chosen = chosen(request);
		try {
			for (PlanService.Session s : chosen) {
				plans.undo(s.sessionId(), s.database(), s.cube(), s.variant());
			}
		} catch (PlanRefusedException e) {
			throw OlapApiException.conflict(e.getMessage());
		}
		return new SessionsResult(chosen.stream().map(PlanningResource::session).toList());
	}

	@POST
	@Path("/history")
	@Operation(summary = "A cell's planning history", description = "The audit of the cell, newest first: writes (with the value before), copies, "
			+ "saves and undos of its variant are recorded per cell or per version.")
	public HistoryResult history(HistoryRequest request) {
		if (request == null) {
			throw OlapApiException.badRequest("connectionId, cube and cell are required");
		}
		ColibriUser user = support.currentUser();
		Connection connection = requireConnection(request.connectionId);
		ICube cube = planningCube(connection, request.cube);
		IElement[] path = path(cube, request.cell);
		requireVisible(user, connection, cube, path);
		int limit = request.limit == null ? 10 : Math.max(1, Math.min(100, request.limit));
		List<HistoryEntry> entries = plans.history(cube.getDatabase().getName(), cube.getName(), path, limit).stream()
				.map(PlanningResource::entry).toList();
		return new HistoryResult(cube.getName(), names(cube, path), entries);
	}

	// -------------------- helpers --------------------

	private boolean mayPlan() {
		return support.hasPermission(Security.PLAN);
	}

	private void requirePlanner() {
		if (!mayPlan()) {
			throw OlapApiException.forbidden("Planning needs the permission " + Security.PLAN + " (roles planner, viewadmin)");
		}
	}

	/** An OLAP connection the caller may read, of an active project. */
	private Connection requireConnection(Long id) {
		if (id == null) {
			throw OlapApiException.badRequest("connectionId is required");
		}
		Connection connection = support.requireReadable(Connection.class, id, "Connection");
		if (!connection.isOlap()) {
			throw OlapApiException.badRequest("Connection " + id + " is not an OLAP connection");
		}
		if (connection.getProject() != null && Boolean.FALSE.equals(connection.getProject().getActive())) {
			throw OlapApiException.conflict("Connection " + id + " belongs to project '" + connection.getProject().getName() + "', which is deactivated");
		}
		return connection;
	}

	private static IDatabase planningDatabase(Connection connection) {
		IDatabase db = ViewLayouts.requireDatabase(connection);
		if (!db.supports(JocCapability.PLANNING)) {
			throw new OlapApiException(Status.NOT_IMPLEMENTED, "The OLAP engine of connection " + connection.getName()
					+ " has no planning: it needs the embedded engine (the subscription)");
		}
		return db;
	}

	private static ICube planningCube(Connection connection, String name) {
		planningDatabase(connection);
		ICube cube = ViewLayouts.requireCube(connection, name);
		if (PlanService.planDimension(cube) < 0) {
			throw OlapApiException.badRequest("Cube " + cube.getName() + " has no plan dimension: it can't be planned");
		}
		return cube;
	}

	private static IDimension dimension(ICube cube, String name) {
		for (IDimension d : cube.getDimensions()) {
			if (d.getName().equals(name)) {
				return d;
			}
		}
		throw OlapApiException.badRequest("Dimension '" + name + "' is not part of cube '" + cube.getName() + "'");
	}

	private static IElement element(IDimension dimension, String name) {
		IElement e = name != null ? dimension.getElementByName(name) : null;
		if (e == null) {
			throw OlapApiException.badRequest("Element '" + name + "' not found in dimension '" + dimension.getName() + "'");
		}
		return e;
	}

	/** The cell: the given element per dimension, the single top element of a dimension left out. */
	static IElement[] path(ICube cube, Map<String, String> cell) {
		Map<String, String> given = cell != null ? cell : Map.of();
		IDimension[] dims = cube.getDimensions();
		for (String name : given.keySet()) {
			dimension(cube, name);
		}
		IElement[] path = new IElement[dims.length];
		List<String> missing = new ArrayList<>();
		for (int d = 0; d < dims.length; d++) {
			String name = given.get(dims[d].getName());
			if (name != null) {
				path[d] = element(dims[d], name);
			} else {
				IElement[] roots = dims[d].getRootElements();
				if (roots != null && roots.length == 1) {
					path[d] = roots[0];
				} else {
					missing.add(dims[d].getName());
				}
			}
		}
		if (!missing.isEmpty()) {
			throw OlapApiException.badRequest("cell needs an element of " + String.join(", ", missing) + " (several top elements)");
		}
		return path;
	}

	private static Map<String, String> names(ICube cube, IElement[] path) {
		Map<String, String> result = new LinkedHashMap<>();
		for (int d = 0; d < path.length; d++) {
			result.put(cube.getDimensions()[d].getName(), path[d].getName());
		}
		return result;
	}

	/** Every element of the cell, and every part of a total, within the caller's dimension access ({@link PlanAccess}). */
	private void requireVisible(ColibriUser user, Connection connection, ICube cube, IElement[] path) {
		String problem = access.refusal(user, connection, cube, path);
		if (problem != null) {
			throw OlapApiException.forbidden(problem);
		}
	}

	private static Double value(ICube cube, IElement[] path) {
		try {
			Object v = cube.getCell(path).getValue();
			return v instanceof Number n ? n.doubleValue() : null;
		} catch (Exception e) {
			return null;
		}
	}

	private static ValueKind kind(String name, ValueKind fallback) {
		if (name == null || name.isBlank()) {
			return fallback;
		}
		try {
			return ValueKind.valueOf(name.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			throw OlapApiException.badRequest("kind must be SET_TO, CHANGE_BY or CHANGE_PERCENT, not '" + name + "'");
		}
	}

	private static ICube.PlanWriteMode spread(String name) {
		if (name == null || name.isBlank() || name.equalsIgnoreCase("PROPORTIONAL")) {
			return ICube.PlanWriteMode.PROPORTIONAL;
		}
		if (name.equalsIgnoreCase("EVENLY")) {
			return ICube.PlanWriteMode.EQUAL;
		}
		throw OlapApiException.badRequest("spread must be PROPORTIONAL or EVENLY, not '" + name + "' (like a reference: give like)");
	}

	private static String blank(String s) {
		return s == null || s.isBlank() ? null : s;
	}

	private List<PlanService.Session> chosen(SessionRequest request) {
		SessionRequest r = request != null ? request : new SessionRequest();
		String database = null;
		if (r.connectionId != null) {
			database = ViewLayouts.requireDatabase(requireConnection(r.connectionId)).getName();
		}
		String db = database;
		return plans.sessions(sessionId(support.currentUser().getUsername())).stream()
				.filter(s -> db == null || s.database().equals(db))
				.filter(s -> r.cube == null || s.cube().equals(r.cube))
				.filter(s -> r.variant == null || s.variant().equals(r.variant)).toList();
	}

	private static Session session(PlanService.Session s) {
		return new Session(s.database(), s.cube(), s.variant(), s.writes(), s.started().toString(), s.lastWrite() != null ? s.lastWrite().toString() : null);
	}

	private static HistoryEntry entry(PlanWrite w) {
		return new HistoryEntry(w.getKind() != null ? w.getKind().name() : null, w.getUsername(), w.getAt() != null ? w.getAt().toString() : null,
				w.getVariant(), w.getCell(), w.getOldValue(), w.getNewValue(), w.getMode());
	}
}

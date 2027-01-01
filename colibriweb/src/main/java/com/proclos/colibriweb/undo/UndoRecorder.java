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

package com.proclos.colibriweb.undo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Session;
import org.hibernate.engine.spi.SharedSessionContractImplementor;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.undo.ObjectChange.Action;
import com.proclos.colibriweb.undo.ObjectChange.Source;
import com.proclos.colibriweb.undo.ObjectType.Ref;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.ClientProxy;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

/**
 * Records what users change, for undo (plan undo-core.md). Everything that writes says so before it writes:
 * {@link #touch} for a stored object, {@link #created} for a new one. The first call per object in a transaction reads its
 * state from the database; before the commit the states are compared and one {@link ObjectChange} is written, in the same
 * transaction: a change and its record are stored together or not at all, one transaction is one change whatever number of
 * objects it touched, and a call within a call (an MCP tool that uses the REST API) makes no second one. A save that
 * changed nothing records nothing.
 * <p>
 * Only changes of a user count: without a request's user (a scheduled run, a start-up task) nothing is recorded. A failure
 * here never fails the save: it is logged, and the change is not in the list.
 */
@ApplicationScoped
public class UndoRecorder {

	private static final Logger log = LogManager.getLogger(UndoRecorder.class);

	/** One change of more objects than this is not recorded: an import, not an edit. */
	private static final int MOST_OBJECTS = 500;
	private static final String FAILED = "it could not be recorded (the server's log has the reason)";

	@Inject
	TransactionSynchronizationRegistry transactions;

	@Inject
	EntityManager em;

	/** An object as it was before the transaction touched it. */
	private record Before(Rows rows, Info info, int runs, boolean dimensions) {
	}

	/** Name and place of an object, kept with the change: the object may be gone when the list is read. */
	private record Info(String name, String kind, Long projectId, String projectName) {
	}

	/** What a transaction changed so far. */
	private static final class Recording {
		final String user;
		Source source;
		String scope;
		final Session session;
		final Map<Ref, Before> before = new LinkedHashMap<>();
		boolean off;
		/** The change's id and title once written; {@code null} while nothing differs. */
		Long id;
		String title;
		boolean written;
		Action action;
		Long undoes;
		/** Projects saved with their variables: the ones added are found before the commit. */
		final Set<Long> projects = new HashSet<>();
		/** Shown in the web interface when nothing was recorded. */
		String message;
		/** Why a change that should have been recorded was not: told to the user, who would look for its undo. */
		String problem;

		Recording(String user, Source source, String scope, Session session) {
			this.user = user;
			this.source = source;
			this.scope = scope;
			this.session = session;
		}

		/** Nothing of the transaction is recorded, and the user is told why. */
		void fail(String why) {
			off = true;
			problem = why;
			id = null;
			before.clear();
		}
	}

	// --- what writers call -----------------------------------------------------------

	/** The entity, or the object it belongs to, is about to change or to be deleted. Call it before the first write. */
	public static void touch(Object entity) {
		record(entity, null, false);
	}

	/** As {@link #touch(Object)}, for the changes of this scope ({@code etl}, {@code kjub}) where the call itself doesn't tell. */
	public static void touch(Object entity, String scope) {
		record(entity, scope, false);
	}

	/**
	 * The entity was just made persistent. For a part of another object (a View's own element, a dashboard's View) that object
	 * must have been recorded before the write: its state before can't be read any more, and it isn't new itself.
	 */
	public static void created(Object entity) {
		record(entity, null, true);
	}

	/** Before a project and its variables are saved together: also the variables that the save removes. */
	public static void touchWithVariables(Project project) {
		touch(project);
		UndoRecorder recorder = instance();
		Recording r = recorder == null || project.getId() == null || project.getId() <= 0 ? null : recorder.recording();
		if (r != null && !r.off) {
			r.projects.add(project.getId());
			for (Long id : recorder.variables(r, project.getId())) {
				recorder.remember(r, new Ref(ObjectType.VARIABLE, id), false);
			}
		}
	}

	/** What an editor writes before its save, in a transaction of its own: kept as part of the save that follows. */
	public static void draft(Object entity) {
		touch(entity);
		UndoRecorder recorder = instance();
		Recording r = recorder == null ? null : recorder.recording();
		if (r != null) {
			r.action = Action.DRAFT;
		}
	}

	/** Nothing of this transaction is recorded: the restore, copy or delete of a whole project (for these there is the backup). */
	public static void off() {
		UndoRecorder recorder = instance();
		Recording r = recorder == null ? null : recorder.recording();
		if (r != null) {
			r.off = true;
			r.before.clear();
		}
	}

	/**
	 * The change of this transaction as made through an AI client: writes it now and returns its id, null when nothing changed.
	 */
	public static Long aiClientChange() {
		UndoRecorder recorder = instance();
		Recording r = recorder == null ? null : recorder.recording();
		if (r == null) {
			return null;
		}
		r.source = Source.MCP;
		r.written = false;
		recorder.write(r);
		return r.id;
	}

	/** Why the change of this transaction can't be taken back although it changed something; null when it can. */
	public static String problem() {
		UndoRecorder recorder = instance();
		Recording r = recorder == null ? null : recorder.recording();
		return r == null ? null : r.problem;
	}

	/**
	 * For {@link UnrecordedWrites}: whether the object the entity belongs to is recorded in this transaction; null when nothing is
	 * to be recorded (no user, no such object, switched off).
	 */
	static Boolean knows(Object entity) {
		UndoRecorder recorder = instance();
		Ref ref = recorder == null ? null : ObjectType.of(entity);
		if (ref == null) {
			return null;
		}
		if (recorder.transactions.getResource(UndoRecorder.class) instanceof Recording r) {
			return r.off ? null : r.before.containsKey(ref);
		}
		String user = FacesContext.getCurrentInstance() != null ? webUser() : apiUser();
		return user == null || user.isBlank() ? null : false;
	}

	/** The message of a save in the web interface, shown only when there is no change to offer Undo for; false if nothing records. */
	public static boolean message(Object entity, String message) {
		UndoRecorder recorder = instance();
		Recording r = recorder == null ? null : recorder.recording();
		if (r != null && r.problem != null && r.source == Source.WEB) {
			r.message = message; // shown with the reason
			return true;
		}
		Ref ref = r == null || r.off || r.source != Source.WEB ? null : ObjectType.of(entity);
		if (ref == null || !r.before.containsKey(ref)) {
			return false;
		}
		r.message = message;
		return true;
	}

	// --- for UndoService ---------------------------------------------------------------

	/** This transaction undoes or repeats a change. Returns the new change's id. */
	Long takeBack(Action action, Long undoes, String scope, String user, Source source, List<Ref> objects, Runnable work) {
		Recording r = new Recording(user, source, scope, em.unwrap(Session.class));
		r.action = action;
		r.undoes = undoes;
		transactions.putResource(UndoRecorder.class, r);
		objects.forEach(o -> remember(r, o, false));
		work.run();
		writeOrFail(r);
		r.off = true; // done: what follows in this transaction belongs to it
		return r.id;
	}

	// --- recording ---------------------------------------------------------------------

	private static UndoRecorder instance() {
		ArcContainer container = Arc.container();
		if (container == null) {
			return null; // a unit test without the application
		}
		InstanceHandle<UndoRecorder> handle = container.instance(UndoRecorder.class);
		return handle.isAvailable() ? ClientProxy.unwrap(handle.get()) : null; // its fields and private methods are used directly
	}

	private static void record(Object entity, String scope, boolean created) {
		UndoRecorder recorder = instance();
		if (recorder == null || entity == null) {
			return;
		}
		Recording r = null;
		try {
			r = recorder.recording();
			if (r == null || r.off) {
				return;
			}
			Ref ref = ObjectType.of(entity);
			if (ref != null) {
				if (created && !r.before.containsKey(ref) && ObjectType.isPart(entity)) {
					// recorded as created, the object would be deleted by the undo
					log.error("A new part of " + ref.type().label + " " + ref.id() + " was stored before the " + ref.type().label
							+ " was recorded: the change can't be taken back", new IllegalStateException("UndoRecorder.touch is missing before the write"));
					r.fail(FAILED);
					return;
				}
				if (scope != null) {
					r.scope = scope;
				}
				recorder.remember(r, ref, created);
			}
		} catch (RuntimeException e) {
			log.warn("Change not recorded for undo: " + e.getMessage(), e);
			if (r != null) {
				r.fail(FAILED);
			}
		}
	}

	/** The recording of the current transaction, begun when there is none; null without a transaction or a user. */
	private Recording recording() {
		if (transactions.getTransactionStatus() != Status.STATUS_ACTIVE) {
			return null;
		}
		if (transactions.getResource(UndoRecorder.class) instanceof Recording r) {
			return r;
		}
		boolean web = FacesContext.getCurrentInstance() != null;
		String user = web ? webUser() : apiUser();
		if (user == null || user.isBlank()) {
			return null;
		}
		Session session = em.unwrap(Session.class);
		Recording r = new Recording(web ? user : stored(session, user), web ? Source.WEB : Source.REST, web ? webScope() : null, session);
		transactions.putResource(UndoRecorder.class, r);
		transactions.registerInterposedSynchronization(new Synchronization() {
			@Override
			public void beforeCompletion() {
				write(r);
				// Hibernate gave its connection back before this and has taken it again: the pool wants it back before the commit
				r.session.unwrap(SharedSessionContractImplementor.class).getJdbcCoordinator().getLogicalConnection().beforeTransactionCompletion();
			}

			@Override
			public void afterCompletion(int status) {
				if (status == Status.STATUS_COMMITTED && r.source == Source.WEB && r.action == null) {
					UndoBar.saved(r.id, r.title, r.message, r.problem);
				}
			}
		});
		return r;
	}

	private static String webUser() {
		try {
			ColibriUser user = Arc.container().instance(UserSession.class).get().getCurrentUser();
			return user == null ? null : user.getUsername();
		} catch (RuntimeException e) {
			return null; // the login itself is under way
		}
	}

	private static String webScope() {
		try {
			String scope = Arc.container().instance(UserSession.class).get().getCurrentScope().getName();
			return UndoService.ETL.equals(scope) || UndoService.KJUB.equals(scope) ? scope : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String apiUser() {
		if (!Arc.container().requestContext().isActive()) {
			return null;
		}
		SecurityIdentity identity = Arc.container().instance(SecurityIdentity.class).get();
		return identity == null || identity.isAnonymous() || identity.getPrincipal() == null ? null : identity.getPrincipal().getName();
	}

	/** The user's name as stored: a token may write it in another case. */
	private static String stored(Session session, String name) {
		return session.doReturningWork(c -> {
			try (PreparedStatement s = c.prepareStatement("select username from colibriuser where lower(username) = lower(?)")) {
				s.setString(1, name);
				try (ResultSet r = s.executeQuery()) {
					return r.next() ? r.getString(1) : name;
				}
			}
		});
	}

	private void remember(Recording r, Ref ref, boolean created) {
		r.written = false;
		if (r.off || r.before.containsKey(ref)) {
			return;
		}
		if (r.before.size() >= MOST_OBJECTS) {
			log.info("A change of more than " + MOST_OBJECTS + " objects by " + r.user + " is not recorded for undo");
			r.fail("it changes more than " + MOST_OBJECTS + " objects");
			return;
		}
		r.before.put(ref, r.session.doReturningWork(c -> {
			Rows rows = created ? null : Rows.read(c, ref);
			if (rows == null) {
				return new Before(null, null, 0, false);
			}
			boolean component = ref.type() == ObjectType.COMPONENT;
			return new Before(rows, info(c, ref, rows), component ? count(c, "executioninfo where component_id = ?", ref.id()) : 0,
					component && count(c, "manageddimension where connection_id = ?", ref.id()) > 0);
		}));
	}

	private List<Long> variables(Recording r, long project) {
		return r.session.doReturningWork(c -> {
			List<Long> ids = new ArrayList<>();
			try (PreparedStatement s = c.prepareStatement("select variables_id from project_variable where project_id = ? order by position")) {
				s.setLong(1, project);
				try (ResultSet found = s.executeQuery()) {
					while (found.next()) {
						ids.add(found.getLong(1));
					}
				}
			}
			return ids;
		});
	}

	private static int count(Connection c, String from, long id) throws SQLException {
		try (PreparedStatement s = c.prepareStatement("select count(*) from " + from)) {
			s.setLong(1, id);
			try (ResultSet r = s.executeQuery()) {
				r.next();
				return r.getInt(1);
			}
		}
	}

	private static Info info(Connection c, Ref ref, Rows rows) throws SQLException {
		String project = switch (ref.type()) {
		case PROJECT -> "p.id = " + ref.id();
		case COMPONENT, VIEW, DASHBOARD -> "p.id = " + rows.number("project_id");
		case VARIABLE -> "p.id = (select project_id from project_variable where variables_id = " + ref.id() + ")";
		case DIMENSION -> "p.id = (select project_id from component where id = " + rows.number("connection_id") + ")";
		case DYNAMIC_ELEMENT, ATTRIBUTE, ACCESS -> "p.id = (select c.project_id from component c join manageddimension d on d.connection_id = c.id where d.id = "
				+ rows.number("dimension_id") + ")";
		case CELL_FORMAT -> "false";
		};
		Long projectId = null;
		String projectName = null;
		try (PreparedStatement s = c.prepareStatement("select p.id, p.name from project p where " + project); ResultSet r = s.executeQuery()) {
			if (r.next()) {
				projectId = r.getLong(1);
				projectName = r.getString(2);
			}
		}
		String kind = ref.type() == ObjectType.COMPONENT ? ETLLocatorUtil.getManagerName(rows.number("dtype").intValue()) : null;
		String name = ref.type() == ObjectType.CELL_FORMAT ? rows.text("label") : rows.text("name");
		return new Info(name, kind, projectId, projectName);
	}

	/** Writes the change, or brings the one written before up to date; a failure is logged and undone, the save goes on. */
	private void write(Recording r) {
		if (r.off || r.written || r.before.isEmpty()) {
			return;
		}
		r.session.flush(); // the save's own errors are the save's
		r.session.doWork(c -> {
			Savepoint savepoint = c.setSavepoint();
			try {
				write(r, c);
				c.releaseSavepoint(savepoint);
			} catch (SQLException | RuntimeException e) {
				log.error("The change of " + r.user + " is not recorded for undo: " + e.getMessage(), e);
				c.rollback(savepoint);
				r.fail(FAILED);
			}
		});
	}

	private void writeOrFail(Recording r) {
		r.session.flush();
		r.session.doWork(c -> write(r, c));
	}

	private record Item(Ref ref, Action action, Before before, Info info, String hashBefore, String hashAfter) {
	}

	private void write(Recording r, Connection c) throws SQLException {
		for (Long project : r.projects) {
			for (Long variable : variables(r, project)) {
				r.before.putIfAbsent(new Ref(ObjectType.VARIABLE, variable), new Before(null, null, 0, false));
			}
		}
		List<Item> items = new ArrayList<>();
		for (Map.Entry<Ref, Before> e : r.before.entrySet()) {
			Before before = e.getValue();
			Rows after = Rows.read(c, e.getKey());
			String hashBefore = Rows.hash(before.rows()), hashAfter = Rows.hash(after);
			if (hashBefore.equals(hashAfter)) {
				continue;
			}
			if (after == null && before.dimensions()) { // took the dimensions with it and left Views without connection
				log.info("The delete of the OLAP connection " + before.info().name() + " can't be taken back");
				items.clear();
				break;
			}
			if (before.rows() == null && (e.getKey().type() == ObjectType.PROJECT || e.getKey().type() == ObjectType.COMPONENT
					&& count(c, "manageddimension where connection_id = ?", e.getKey().id()) > 0)) {
				items.clear(); // a new project, or an OLAP connection with its dimensions: deleted instead
				break;
			}
			if (before.rows() == null && e.getKey().type() == ObjectType.DIMENSION) {
				continue; // mirrors one of the OLAP database
			}
			Action action = before.rows() == null ? Action.CREATED : after == null ? Action.DELETED : Action.CHANGED;
			Info info = after == null ? before.info() : info(c, e.getKey(), after);
			if (e.getKey().type() == ObjectType.VARIABLE && info.projectId() == null) {
				continue; // a global variable: not part of any project
			}
			items.add(withDraft(c, r, new Item(e.getKey(), action, before, info, hashBefore, hashAfter)));
		}
		if (r.id != null) {
			delete(c, r.id);
			if (items.isEmpty()) {
				r.id = null;
			}
		}
		r.written = true;
		if (items.isEmpty()) {
			r.title = null;
			return;
		}
		if (r.id == null) {
			r.id = next(c, "objectchange_seq");
		}
		Action action = r.action != null ? r.action : items.get(0).action();
		r.title = title(items);
		try (PreparedStatement s = c.prepareStatement(
				"insert into objectchange (id, at, username, source, action, scope, undoes) values (?, ?, ?, ?, ?, ?, ?)")) {
			s.setLong(1, r.id);
			s.setTimestamp(2, Timestamp.from(Instant.now()));
			s.setString(3, r.user);
			s.setString(4, r.source.name());
			s.setString(5, action.name());
			s.setString(6, scope(r, items.get(0).ref().type()));
			s.setObject(7, r.undoes, Types.BIGINT);
			s.executeUpdate();
		}
		try (PreparedStatement s = c.prepareStatement("insert into objectchangeitem (id, change_id, objecttype, objectid, action, name, kind, projectid, projectname, "
				+ "runs, statebefore, hashbefore, hashafter) values (nextval('objectchangeitem_seq'), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
			for (Item i : items) {
				s.setLong(1, r.id);
				s.setString(2, i.ref().type().name());
				s.setLong(3, i.ref().id());
				s.setString(4, i.action().name());
				s.setString(5, i.info().name());
				s.setString(6, i.info().kind());
				s.setObject(7, i.info().projectId(), Types.BIGINT);
				s.setString(8, i.info().projectName());
				s.setObject(9, i.action() == Action.DELETED ? i.before().runs() : null, Types.INTEGER);
				s.setString(10, i.before().rows() == null ? null : i.before().rows().toJson());
				s.setString(11, i.hashBefore());
				s.setString(12, i.hashAfter());
				s.addBatch();
			}
			s.executeBatch();
		}
	}

	/** The change with what the editor wrote before it ({@link #draft}): it goes back to the state before that. */
	private static Item withDraft(Connection c, Recording r, Item item) throws SQLException {
		if (r.action != null && r.action != Action.DRAFT) {
			return item;
		}
		try (PreparedStatement s = c.prepareStatement("select i.change_id, i.statebefore, i.hashbefore from objectchangeitem i join objectchange o on o.id = i.change_id "
				+ "where i.objecttype = ? and i.objectid = ? and i.hashafter = ? and o.action = 'DRAFT' and o.username = ? order by o.id desc limit 1")) {
			s.setString(1, item.ref().type().name());
			s.setLong(2, item.ref().id());
			s.setString(3, item.hashBefore());
			s.setString(4, r.user);
			try (ResultSet found = s.executeQuery()) {
				if (!found.next()) {
					return item;
				}
				Item whole = new Item(item.ref(), item.action(), new Before(Rows.parse(found.getString(2)), item.before().info(), item.before().runs(), false), item.info(),
						found.getString(3), item.hashAfter());
				delete(c, found.getLong(1));
				return whole;
			}
		}
	}

	/** The scope whose list shows the change: where it was made; an API call that doesn't say, by the kind of object. */
	private static String scope(Recording r, ObjectType type) {
		if (r.scope != null) {
			return r.scope;
		}
		return switch (type) {
		case PROJECT, COMPONENT, VARIABLE -> UndoService.ETL;
		default -> UndoService.KJUB;
		};
	}

	private static void delete(Connection c, long id) throws SQLException {
		for (String sql : List.of("delete from objectchangeitem where change_id = ?", "delete from objectchange where id = ?")) {
			try (PreparedStatement s = c.prepareStatement(sql)) {
				s.setLong(1, id);
				s.executeUpdate();
			}
		}
	}

	private static long next(Connection c, String sequence) throws SQLException {
		try (PreparedStatement s = c.prepareStatement("select nextval('" + sequence + "')"); ResultSet r = s.executeQuery()) {
			r.next();
			return r.getLong(1);
		}
	}

	/** What the web interface says: "View "Sales" saved." */
	private static String title(List<Item> items) {
		Item first = items.get(0);
		String done = switch (first.action()) {
		case CREATED -> "created";
		case DELETED -> "deleted";
		default -> "saved";
		};
		if (items.size() > 1 && items.stream().allMatch(i -> i.ref().type() == first.ref().type() && i.action() == first.action())) {
			String label = first.ref().type().label;
			return items.size() + " " + (label.endsWith("y") ? label.substring(0, label.length() - 1) + "ies" : label + "s") + " " + done + ".";
		}
		int runs = items.stream().mapToInt(i -> i.action() == Action.DELETED ? i.before().runs() : 0).sum();
		String word = first.info().kind() == null ? first.ref().type().label : first.info().kind().substring(0, first.info().kind().length() - 1);
		String text = Character.toUpperCase(word.charAt(0)) + word.substring(1) + " \"" + first.info().name() + "\" " + done;
		if (items.size() > 1) {
			text += ", with " + (items.size() - 1) + " more object" + (items.size() == 2 ? "" : "s");
		}
		return text + "." + (runs > 0 ? " Its " + runs + " run" + (runs == 1 ? "" : "s") + " can't come back." : "");
	}

	static boolean isJob(Rows rows) {
		return rows != null && rows.number("dtype") != null && rows.number("dtype").intValue() == ComponentTypes.JOB;
	}
}

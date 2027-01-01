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

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.hibernate.Session;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentHistory;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.CompositeAttributes;
import com.proclos.colibriweb.olap.DynamicElementChanges;
import com.proclos.colibriweb.olap.DynamicElementReferences;
import com.proclos.colibriweb.rest.ApiException;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.etl.Components;
import com.proclos.colibriweb.rest.etl.ProjectVariableResource;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.rules.NamingRules.NameProblem;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.undo.ObjectChange.Action;
import com.proclos.colibriweb.undo.ObjectChange.Source;
import com.proclos.colibriweb.undo.ObjectType.Ref;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.Response.Status;

/**
 * The changes users made and their undo and redo, for the web interface, the REST APIs and the MCP servers (plan
 * undo-core.md). The rules: one's own changes only; an object's changes go back newest first; refused when the object was
 * changed since by anyone, by content, so also by a bulk edit in the database; the rights are checked as for the change
 * itself; a change of several objects goes back as a whole or not at all. An undo is a change like any other
 * ({@link UndoRecorder}), so it can be repeated.
 */
@ApplicationScoped
public class UndoService {

	private static final Logger log = LogManager.getLogger(UndoService.class);

	/** The scopes with a list of changes. */
	public static final String ETL = "etl";
	public static final String KJUB = "kjub";

	@Inject
	EntityManager em;

	@Inject
	UndoRecorder recorder;

	@Inject
	ScopeProvider scopes;

	@Inject
	TaskController taskController;

	/** How many days changes are kept, and how many of each user. */
	@ConfigProperty(name = "colibri.undo.days", defaultValue = "30")
	int days;

	@ConfigProperty(name = "colibri.undo.max-changes", defaultValue = "200")
	int maxChanges;

	// --- reading ---------------------------------------------------------------------

	/**
	 * A change in the list. {@code problem}: why it can't go back now, null when it can (the content is compared only by the undo
	 * itself).
	 */
	public record Entry(ObjectChange change, String title, String problem) {
	}

	/** For the answers: how long changes are kept, in words. */
	public String keptWords() {
		return "changes are kept " + days + " days, the last " + maxChanges + " of each user";
	}

	/**
	 * The user's changes of the scope, newest first, with those taken back; undos and redos are not entries of their own.
	 *
	 * @param source only those made there, null for all
	 * @param object only those of this object, null for all
	 */
	@Transactional
	public List<Entry> list(String username, String scope, Source source, Ref object, int limit) {
		var query = em.createQuery("select c from ObjectChange c where c.username = :user and c.scope = :scope and c.undoes is null and c.action <> 'DRAFT'"
				+ (source == null ? "" : " and c.source = :source")
				+ (object == null ? "" : " and exists (select 1 from ObjectChangeItem i where i.change = c and i.objectType = :type and i.objectId = :object)")
				+ " order by c.id desc", ObjectChange.class).setParameter("user", username).setParameter("scope", scope).setMaxResults(limit);
		if (source != null) {
			query.setParameter("source", source.name());
		}
		if (object != null) {
			query.setParameter("type", object.type().name()).setParameter("object", object.id());
		}
		return query.getResultList().stream().map(c -> new Entry(c, title(c), problem(c))).toList();
	}

	/** The user's last change of the object that stands or was taken back last: what an editor offers to undo or to redo. */
	@Transactional
	public Entry last(String username, String scope, Ref object) {
		List<Entry> entries = list(username, scope, null, object, 50);
		// the newest that stands is undone next; after an undo the one above it, the oldest of those taken back since, can be redone
		for (Entry e : entries) {
			if (!e.change().isUndone()) {
				return e;
			}
		}
		return null;
	}

	/** The change that a redo would repeat next: the oldest taken back after the last one standing; null for none. */
	@Transactional
	public Entry redoable(String username, String scope, Ref object) {
		Entry found = null;
		for (Entry e : list(username, scope, null, object, 50)) {
			if (!e.change().isUndone()) {
				break;
			}
			found = e;
		}
		return found;
	}

	/** The user's last standing change of such an object through an AI client: by name for what has no id a model knows, null for none. */
	@Transactional
	public ObjectChange lastOfAiClient(String username, ObjectType type, Long id, Long projectId, String kind, String name) {
		var query = em.createQuery("select c from ObjectChange c where c.username = :user and c.source = :source and c.undoneBy is null and c.undoes is null "
				+ "and exists (select 1 from ObjectChangeItem i where i.change = c and i.objectType = :type "
				+ (id != null ? "and i.objectId = :id" : "and i.projectId = :project and i.name = :name" + (kind == null ? "" : " and i.kind = :kind"))
				+ ") order by c.id desc", ObjectChange.class).setParameter("user", username).setParameter("source", Source.MCP.name())
				.setParameter("type", type.name()).setMaxResults(1);
		if (id != null) {
			query.setParameter("id", id);
		} else {
			query.setParameter("project", projectId).setParameter("name", name);
			if (kind != null) {
				query.setParameter("kind", kind);
			}
		}
		return query.getResultStream().findFirst().orElse(null);
	}

	/** Whether the user created this object through an AI client, and it is as their last change through one left it. */
	@Transactional
	public String notDeletableByAiClient(String username, Component component) {
		List<ObjectChangeItem> own = em.createQuery("select i from ObjectChangeItem i join fetch i.change c where i.objectType = :type and i.objectId = :id "
				+ "and c.username = :user and c.source = :source and c.undoes is null and c.undoneBy is null order by c.id desc", ObjectChangeItem.class)
				.setParameter("type", ObjectType.COMPONENT.name()).setParameter("id", component.getId()).setParameter("user", username)
				.setParameter("source", Source.MCP.name()).getResultList();
		if (own.stream().noneMatch(i -> i.getAction() == Action.CREATED)) {
			return "You did not create it through an AI client (" + keptWords() + "): only components you created so can be deleted here. "
					+ "A designer deletes others in the ETL editor.";
		}
		Rows now = read(new Ref(ObjectType.COMPONENT, component.getId()));
		return Rows.hash(now).equals(own.get(0).getHashAfter()) ? null : "It was changed elsewhere since your last change" + byWhom(own.get(0)) + ": not deleted.";
	}

	/** The change in words: "View Sales by month", for several objects the first and their number. */
	static String title(ObjectChange change) {
		List<ObjectChangeItem> items = change.getItems();
		return items.isEmpty() ? "" : items.get(0).getLabel() + (items.size() > 1 ? " and " + (items.size() - 1) + " more" : "");
	}

	/** Why the change (or, taken back, its redo) can't go ahead because of a later change, null when none stands in the way. */
	private String problem(ObjectChange change) {
		for (ObjectChangeItem item : change.getItems()) {
			ObjectChangeItem later = later(item, change.isUndone() ? change.getUndoneBy() : change.getId());
			if (later != null && !Objects.equals(later.getChange().getUsername(), change.getUsername())) {
				return "changed by " + later.getChange().getUsername() + " at " + time(later.getChange().getAt());
			}
			if (later != null && change.isUndone()) {
				return "changed again at " + time(later.getChange().getAt());
			}
			if (later != null) {
				return "undo " + later.getChange().getId() + " first";
			}
		}
		return null;
	}

	/** The newest change of the item's object after the change {@code id} that still stands. */
	private ObjectChangeItem later(ObjectChangeItem item, Long id) {
		return em.createQuery("select i from ObjectChangeItem i join fetch i.change c where i.objectType = :type and i.objectId = :object and c.id > :id "
				+ "and c.undoes is null and c.undoneBy is null and c.action <> 'DRAFT' order by c.id desc", ObjectChangeItem.class)
				.setParameter("type", item.getObjectType().name())
				.setParameter("object", item.getObjectId()).setParameter("id", id).setMaxResults(1).getResultStream().findFirst().orElse(null);
	}

	/** For a person at the page the local time, for the APIs the exact one. */
	private static String time(Instant at) {
		return FacesContext.getCurrentInstance() != null ? UndoBar.time(at) : at.truncatedTo(ChronoUnit.SECONDS).toString();
	}

	/** What the change did, object by object. */
	@Transactional
	public List<Comparison> compare(String username, String scope, Long id) {
		ObjectChange change = own(username, scope, id);
		List<Comparison> result = new ArrayList<>();
		for (ObjectChangeItem item : change.getItems()) {
			Rows before = Rows.parse(item.getStateBefore());
			// the state after it is the one before the object's next change, or today's
			ObjectChangeItem next = em.createQuery("select i from ObjectChangeItem i where i.objectType = :type and i.objectId = :object and i.change.id > :id "
					+ "order by i.change.id", ObjectChangeItem.class).setParameter("type", item.getObjectType().name()).setParameter("object", item.getObjectId())
					.setParameter("id", change.getId()).setMaxResults(1).getResultStream().findFirst().orElse(null);
			Rows after = next != null && next.getHashBefore().equals(item.getHashAfter()) ? Rows.parse(next.getStateBefore()) : read(item.ref());
			if (!Rows.hash(after).equals(item.getHashAfter())) {
				result.add(new Comparison(item.getLabel(), item.getAction().getWord(), List.of(), null,
						"Changed again since by something that is not in the list: the state after this change is not known."));
			} else {
				result.add(Comparison.of(item, before, after, this::groupName));
			}
		}
		return result;
	}

	private String groupName(Long id) {
		ColibriGroup group = em.find(ColibriGroup.class, id);
		return group == null ? "a deleted group" : group.getName();
	}

	private Rows read(Ref ref) {
		return em.unwrap(Session.class).doReturningWork(c -> Rows.read(c, ref));
	}

	// --- undo and redo -----------------------------------------------------------------

	/** What an undo or redo did. {@code next}: the user's change before it, which can go back next; null for none. */
	public record Done(ObjectChange change, String title, Long next, String report) {
	}

	/** Takes the user's change back, in a transaction of its own. {@code scope}: whose change it must be, null for any. */
	public Done undo(ColibriUser user, String scope, Long id, Source source) {
		return run(user, scope, id, source, false);
	}

	/** Repeats a change the user took back. */
	public Done redo(ColibriUser user, String scope, Long id, Source source) {
		return run(user, scope, id, source, true);
	}

	private record Work(Done done, Set<Long> projects, Set<String> renamedProjects, Set<Long> scheduled, Set<Long> unscheduled, Set<Long> formats) {
	}

	private Done run(ColibriUser user, String scope, Long id, Source source, boolean redo) {
		Work work = QuarkusTransaction.requiringNew().call(() -> takeBack(user, scope, id, source, redo));
		// the engine follows the stored state, once it is stored
		try {
			QuarkusTransaction.requiringNew().run(() -> register(work, user));
		} catch (RuntimeException e) {
			log.error("After the undo of change " + id + " the ETL engine could not be brought up to date: " + e.getMessage(), e);
		}
		log.info(user.getUsername() + (redo ? " repeated" : " took back") + " change " + id + " (" + work.done().title() + "), " + source);
		return work.done();
	}

	private ObjectChange own(String username, String scope, Long id) {
		ObjectChange change = id == null ? null : em.find(ObjectChange.class, id);
		if (change == null || !change.getUsername().equals(username) || scope != null && !scope.equals(change.getScope()) || change.getUndoes() != null) {
			throw new ApiException(Status.NOT_FOUND, "You have no change " + id + " here (" + keptWords() + ").");
		}
		return change;
	}

	private Work takeBack(ColibriUser user, String scope, Long id, Source source, boolean redo) {
		ObjectChange change = own(user.getUsername(), scope, id);
		if (redo != change.isUndone()) {
			throw new ApiException(redo ? Status.CONFLICT : Status.NOT_FOUND,
					"Change " + id + (redo ? " was not taken back: nothing to repeat." : " is taken back already."));
		}
		// a redo is the undo of the undo
		ObjectChange target = redo ? em.find(ObjectChange.class, change.getUndoneBy()) : change;
		List<Rows.Change> changes = new ArrayList<>();
		for (ObjectChangeItem item : target.getItems()) {
			lock(item.ref());
		}
		for (ObjectChangeItem item : target.getItems()) {
			Rows now = read(item.ref());
			String hash = Rows.hash(now);
			if (!hash.equals(item.getHashAfter()) && !isDraftOn(item, user, hash)) {
				throw changedSince(change, item, now, redo);
			}
			changes.add(new Rows.Change(item.ref(), now, Rows.parse(item.getStateBefore())));
		}
		Set<Long> projects = new HashSet<>(), scheduled = new HashSet<>(), unscheduled = new HashSet<>(), formats = new HashSet<>();
		Set<String> renamed = new LinkedHashSet<>();
		Set<String> dimensions = new HashSet<>();
		for (int i = 0; i < changes.size(); i++) {
			ObjectChangeItem item = target.getItems().get(i);
			Rows.Change c = changes.get(i);
			checkRight(user, change.getScope(), item, c, redo && c.to() == null ? Security.ADMIN : Security.MANAGE);
			checkName(item, c, changes);
			if (c.to() == null) {
				checkUnused(item, c, changes);
			}
			if (Set.of(ObjectType.COMPONENT, ObjectType.VARIABLE, ObjectType.PROJECT).contains(item.getObjectType()) && item.getProjectId() != null) {
				projects.add(item.getProjectId());
				if (item.getObjectType() == ObjectType.PROJECT && !Objects.equals(c.from().text("name"), c.to().text("name"))) {
					renamed.add(c.from().text("name"));
				}
			}
			if (UndoRecorder.isJob(c.to()) && (c.from() == null || !schedule(c.from()).equals(schedule(c.to())))) {
				scheduled.add(item.getObjectId());
			} else if (c.to() == null && UndoRecorder.isJob(c.from())) {
				unscheduled.add(item.getObjectId());
			}
			if (item.getObjectType() == ObjectType.CELL_FORMAT) {
				formats.add(item.getObjectId());
			}
			dimensions.addAll(dimensionKeys(c));
		}
		List<String> notes = new ArrayList<>();
		ColibriUser managed = em.find(ColibriUser.class, user.getId());
		Long done = recorder.takeBack(redo ? Action.REDONE : Action.UNDONE, id, change.getScope(), user.getUsername(), source,
				changes.stream().map(Rows.Change::ref).toList(), () -> {
					changes.forEach(c -> release(c, managed));
					em.flush();
					try {
						em.unwrap(Session.class).doWork(c -> notes.addAll(Rows.write(c, changes, managed.getId())));
					} catch (RuntimeException e) {
						throw refused(e);
					}
					em.clear(); // whatever was loaded before is not what is stored now
					changes.forEach(this::keepInHistory);
				});
		if (done == null) {
			throw new ApiException(Status.CONFLICT, "Nothing differs from the state before change " + id + ".");
		}
		ObjectChange stored = em.find(ObjectChange.class, id);
		stored.setUndoneBy(redo ? null : done);
		em.flush();
		afterCommit(dimensions);
		ObjectChange next = next(stored);
		return new Work(new Done(stored, title(stored), next == null ? null : next.getId(), report(stored, em.find(ObjectChange.class, done), redo, notes, next)), projects,
				renamed, scheduled, unscheduled, formats);
	}

	/** Whether only what the user's own editor wrote for a save that didn't come yet lies upon the change: it goes with it. */
	private boolean isDraftOn(ObjectChangeItem item, ColibriUser user, String now) {
		String hash = item.getHashAfter();
		for (ObjectChangeItem draft : em.createQuery("select i from ObjectChangeItem i join fetch i.change c where i.objectType = :type and i.objectId = :object and c.id > :id "
				+ "and c.action = 'DRAFT' and c.username = :user order by c.id", ObjectChangeItem.class).setParameter("type", item.getObjectType().name())
				.setParameter("object", item.getObjectId()).setParameter("id", item.getChange().getId()).setParameter("user", user.getUsername()).getResultList()) {
			if (!draft.getHashBefore().equals(hash)) {
				return false;
			}
			hash = draft.getHashAfter();
		}
		return hash.equals(now);
	}

	private void afterCommit(Set<String> dimensions) {
		dimensions.forEach(DynamicElementChanges::touchAfterCommit);
	}

	/** Two undos of the same object wait for each other here. */
	private void lock(Ref ref) {
		em.createNativeQuery("select id from " + ref.type().root + " where id = :id for update").setParameter("id", ref.id()).getResultList();
	}

	private static List<String> schedule(Rows job) {
		List<String> flags = new ArrayList<>();
		for (String column : List.of("interval_id", "ismanual", "isservice", "active")) {
			flags.add(String.valueOf(job.text(column)));
		}
		return flags;
	}

	/** The user's change before this one of the same (first) object: what goes back next. */
	private ObjectChange next(ObjectChange change) {
		if (change.getItems().isEmpty()) {
			return null;
		}
		Entry e = last(change.getUsername(), change.getScope(), change.getItems().get(0).ref());
		return e == null || e.problem() != null ? null : e.change();
	}

	private ApiException changedSince(ObjectChange change, ObjectChangeItem item, Rows now, boolean redo) {
		ObjectChangeItem later = later(item, item.getChange().getId());
		if (later != null && later.getChange().getUsername().equals(change.getUsername()) && !redo) {
			return new ApiException(Status.CONFLICT, "Change " + change.getId() + " is not the last change of " + item.getLabel() + ": undo "
					+ later.getChange().getId() + " first (changes go back newest first).");
		}
		String what = redo ? "repeated" : "undone";
		if (now == null) {
			return new ApiException(Status.CONFLICT, item.getLabel() + " does not exist any more (deleted since" + byWhom(item) + "): not " + what + ".");
		}
		if (item.getAction() == Action.DELETED) {
			return new ApiException(Status.CONFLICT, item.getLabel() + " exists again" + byWhom(item) + ": not " + what + ".");
		}
		return new ApiException(Status.CONFLICT, item.getLabel() + " was changed elsewhere since" + byWhom(item) + ": not " + what + "."
				+ (item.getObjectType() == ObjectType.COMPONENT ? " Its history in the ETL editor has the earlier versions." : ""));
	}

	/** ", by bob at …" for the change that came after the item's, "" when it is not known. */
	private String byWhom(ObjectChangeItem item) {
		ObjectChangeItem later = later(item, item.getChange().getId());
		return later == null ? "" : " by " + later.getChange().getUsername() + " at " + time(later.getChange().getAt());
	}

	// --- the checks --------------------------------------------------------------------

	private static Class<? extends IBaseEntity> entityClass(ObjectType type) {
		return switch (type) {
		case PROJECT -> Project.class;
		case COMPONENT, VARIABLE -> Component.class;
		case VIEW -> View.class;
		case DASHBOARD -> Dashboard.class;
		case DIMENSION -> ManagedDimension.class;
		case DYNAMIC_ELEMENT -> DynamicElement.class;
		case ATTRIBUTE -> ManagedAttribute.class;
		case ACCESS -> DimensionAccess.class;
		case CELL_FORMAT -> CellFormat.class;
		};
	}

	/** The permission in the change's scope (a delete repeated needs what a delete needs), and access to the object, or to the project of one that is gone. */
	private void checkRight(ColibriUser user, String scopeName, ObjectChangeItem item, Rows.Change change, String permission) {
		ColibriScope scope = scopes.getScopeByName(scopeName);
		if (scope == null || !ApiSupport.hasPermission(user, scope, permission)) {
			throw new ApiException(Status.FORBIDDEN, "This needs the '" + permission + "' permission in " + scopeName.toUpperCase() + ".");
		}
		Object entity = change.from() == null || item.getObjectType() == ObjectType.VARIABLE ? null : em.find(entityClass(item.getObjectType()), item.getObjectId());
		if (!(entity instanceof IAccessControlled)) {
			entity = item.getProjectId() == null ? null : em.find(Project.class, item.getProjectId());
			if (entity == null && item.getProjectId() != null) {
				throw new ApiException(Status.CONFLICT, "The project " + item.getProjectName() + " does not exist any more: " + item.getLabel() + " can't come back.");
			}
		}
		if (entity instanceof IAccessControlled controlled && !AccessUtil.hasAccess(user, controlled, scope)) {
			throw new ApiException(Status.FORBIDDEN, "Not authorized for " + item.getLabel() + ".");
		}
	}

	/** The name the object gets back may have been taken meanwhile. */
	private void checkName(ObjectChangeItem item, Rows.Change change, List<Rows.Change> all) {
		if (change.to() == null || change.from() != null && Objects.equals(change.from().text("name"), change.to().text("name"))) {
			return;
		}
		Rows to = change.to();
		String name = to.text("name");
		long id = item.getObjectId();
		NameProblem problem = switch (item.getObjectType()) {
		case VIEW -> to.number("dashboard_id") != null ? null : NamingRules.viewName(em, to.number("project_id"), to.number("connection_id"), name, id);
		case DASHBOARD -> NamingRules.dashboardName(em, to.number("connection_id"), name, id);
		case DYNAMIC_ELEMENT -> NamingRules.dynamicElementName(em, to.number("dimension_id"), null, name, id);
		case PROJECT -> NamingRules.projectName(em, name, id);
		default -> null;
		};
		Ref taken = switch (item.getObjectType()) {
		case COMPONENT -> {
			int type = to.number("dtype").intValue();
			List<Integer> space = NamingRules.nameSpace(type);
			yield found(ObjectType.COMPONENT, em.createQuery("select c.id from Component c where c.project.id = :project and c.dType in :types and lower(c.name) = lower(:name) and c.id <> :id",
					Long.class).setParameter("project", to.number("project_id")).setParameter("types", space).setParameter("name", name).setParameter("id", id).getResultList());
		}
		case VARIABLE -> found(ObjectType.VARIABLE, em.createQuery("select v.id from Project p join p.variables v where p.id = :project and v.name = :name and v.id <> :id", Long.class)
				.setParameter("project", item.getProjectId()).setParameter("name", name).setParameter("id", id).getResultList());
		case ATTRIBUTE -> found(ObjectType.ATTRIBUTE, em.createQuery("select a.id from ManagedAttribute a where a.dimension.id = :dimension and a.name = :name and a.id <> :id", Long.class)
				.setParameter("dimension", to.number("dimension_id")).setParameter("name", name).setParameter("id", id).getResultList());
		default -> null;
		};
		// two objects of the change that swap their names don't stand in each other's way
		if (problem != null && problem.kind() == NamingRules.Kind.DUPLICATE || taken != null && all.stream().noneMatch(c -> c.ref().equals(taken))) {
			throw new ApiException(Status.CONFLICT, "The name " + name + " is taken by another " + item.getObjectType().label + " now: " + item.getLabel()
					+ " can't go back. Rename the other one first.");
		}
	}

	private static Ref found(ObjectType type, List<Long> ids) {
		return ids.isEmpty() ? null : new Ref(type, ids.get(0));
	}

	/** An object that goes must not be in use; what goes with it doesn't count. */
	private void checkUnused(ObjectChangeItem item, Rows.Change change, List<Rows.Change> all) {
		String users = switch (item.getObjectType()) {
		case COMPONENT -> {
			long dimensions = em.createQuery("select count(d) from ManagedDimension d where d.connection.id = :id", Long.class).setParameter("id", item.getObjectId())
					.getSingleResult();
			if (dimensions > 0) { // its Views, dashboards and formats hang on them
				yield dimensions + " dimensions with their settings in KJUB";
			}
			Project project = em.find(Project.class, item.getProjectId());
			Components.register(project);
			try {
				List<String> dependents = Components.directDependents(new Locator().add(project.getName()).add(item.getKind()).add(item.getName()));
				Set<String> going = all.stream().filter(c -> c.to() == null && c.ref().type() == ObjectType.COMPONENT)
						.map(c -> c.from().text("name")).collect(Collectors.toSet());
				yield dependents.stream().filter(d -> !going.contains(Locator.parse(d).getName())).collect(Collectors.joining(", "));
			} catch (Exception e) {
				throw new ApiException(Status.CONFLICT, "The components that use " + item.getLabel() + " can't be determined: " + e.getMessage(), e);
			}
		}
		case VARIABLE -> String.join(", ", ProjectVariableResource.users(em.find(Project.class, item.getProjectId()), item.getName()));
		case DYNAMIC_ELEMENT -> {
			DynamicElementReferences references = DynamicElementReferences.find(em, em.find(DynamicElement.class, item.getObjectId()));
			yield references.isEmpty() ? "" : references.describe();
		}
		case ATTRIBUTE -> CompositeAttributes.references(em, em.find(ManagedAttribute.class, item.getObjectId())).stream().map(CompositeAttributes.Reference::toString)
				.collect(Collectors.joining(", "));
		default -> "";
		};
		if (!users.isBlank()) {
			throw new ApiException(Status.CONFLICT, item.getLabel() + " was created by you, but is used by " + users + ": undo or change those first, then undo this.");
		}
	}

	/** What a component that goes leaves in other tables: its runs, its history. */
	private void release(Rows.Change change, ColibriUser user) {
		if (change.from() == null) {
			return;
		}
		Set<Long> stay = change.to() == null ? Set.of() : change.to().of("component").stream().map(r -> r.path("id").asLong()).collect(Collectors.toSet());
		for (ObjectNode row : change.from().of("component")) {
			long id = row.path("id").asLong();
			if (!stay.contains(id)) {
				new SyncUtil(em, user).preRemoveComponent(em.find(Component.class, id), false);
			}
		}
	}

	/** The component's XML that the undo replaced, in its history as after any save. */
	private void keepInHistory(Rows.Change change) {
		if (change.ref().type() != ObjectType.COMPONENT || change.from() == null || change.to() == null) {
			return;
		}
		String replaced = change.from().text("xml_native");
		Component component = em.find(Component.class, change.ref().id());
		if (replaced == null || replaced.equals(change.to().text("xml_native"))) {
			return;
		}
		ComponentHistory history = new ComponentHistory();
		history.setComponent(component);
		history.setXml(replaced);
		em.persist(history);
	}

	private static ApiException refused(RuntimeException e) {
		for (Throwable t = e; t != null; t = t.getCause()) {
			if (t instanceof SQLException s && "23503".equals(s.getSQLState())) { // a foreign key
				return new ApiException(Status.CONFLICT, "Something the earlier state refers to was deleted since (a connection, a dimension or a schedule), "
						+ "or something new refers to what would go: not undone.", e);
			}
		}
		return new ApiException(Status.INTERNAL_SERVER_ERROR, "The earlier state could not be stored: " + e.getMessage(), e);
	}

	// --- afterwards --------------------------------------------------------------------

	/** The dimensions whose dynamic elements change: their calculated elements are cached by them. */
	private Set<String> dimensionKeys(Rows.Change change) {
		Set<Long> ids = new HashSet<>();
		for (Rows rows : new Rows[] { change.from(), change.to() }) {
			if (rows != null) {
				rows.of("dynamicelement").forEach(r -> ids.add(r.path("dimension_id").asLong()));
			}
		}
		Set<String> keys = new HashSet<>();
		for (Long id : ids) {
			ManagedDimension d = em.find(ManagedDimension.class, id);
			if (d != null && d.getConnection() != null) {
				keys.add(d.getDynCacheKey());
			}
		}
		return keys;
	}

	private void register(Work work, ColibriUser user) {
		for (Long id : work.unscheduled()) {
			taskController.cancelJob(id);
		}
		for (String name : work.renamedProjects()) {
			forget(name);
		}
		for (Long id : work.projects()) {
			Project project = em.find(Project.class, id);
			if (project != null) {
				forget(project.getName());
				Components.register(project);
			}
		}
		for (Long id : work.formats()) {
			ViewFormats.getInstance().getFormats().stream().filter(f -> id.equals(f.getId())).forEach(ViewFormats.getInstance()::removeCustomFormat);
			CellFormat format = em.find(CellFormat.class, id);
			if (format != null) {
				ViewFormats.getInstance().addCustomFormat(format);
			}
		}
		ColibriUser managed = work.scheduled().isEmpty() ? null : em.find(ColibriUser.class, user.getId());
		for (Long id : work.scheduled()) {
			if (em.find(Component.class, id) instanceof Job job) {
				taskController.applySchedule(job, true, managed);
			}
		}
	}

	private static void forget(String project) {
		try {
			ConfigManager.getInstance().removeElement(new Locator().add(project));
			ConfigManager.getInstance().getProjectManager().remove(project);
		} catch (Exception e) {
			log.debug("Project " + project + " was not registered: " + e.getMessage());
		}
	}

	private String report(ObjectChange change, ObjectChange done, boolean redo, List<String> notes, ObjectChange next) {
		List<String> lines = new ArrayList<>();
		String of = " (change " + change.getId() + ")";
		StringBuilder what = new StringBuilder();
		for (ObjectChangeItem item : done.getItems()) {
			String label = item.getLabel();
			switch (item.getAction()) {
			case DELETED -> lines.add("Deleted " + label + (redo ? " again" : ", which you created") + of + ".");
			case CREATED -> lines.add("Created " + label + " again" + (redo ? "" : " as it was before your delete") + of + "." + runs(change, item));
			default -> {
				Rows now = read(item.ref());
				lines.add((redo ? "Repeated your change of " + label : "Restored " + label + " as it was before your change of " + time(change.getAt())) + of
						+ ", now version " + now.own().path("version").asInt() + ".");
				what.append(Comparison.of(item, Rows.parse(item.getStateBefore()), now, this::groupName).report());
			}
			}
		}
		lines.addAll(new LinkedHashSet<>(notes));
		String text = String.join("\n", lines);
		if (!what.isEmpty()) {
			text += "\n\nWhat changed (before → now; in the lines - before, + now):\n" + what;
		}
		if (next != null) {
			text += "\nYou changed it before (change " + next.getId() + " at " + time(next.getAt()) + "): undoing that takes it back too.";
		}
		return text;
	}

	private static String runs(ObjectChange change, ObjectChangeItem created) {
		return change.getItems().stream().filter(i -> i.ref().equals(created.ref()) && i.getRuns() != null && i.getRuns() > 0).findFirst()
				.map(i -> " Its " + i.getRuns() + " runs and its history did not come back.").orElse("");
	}

	// --- keeping -----------------------------------------------------------------------

	/** Deletes the changes older than the days kept, and of each user those beyond the number kept. */
	@Scheduled(cron = "{colibri.cleanup.cron}")
	@Transactional
	public void purge() {
		String old = "select id from (select id, at, row_number() over (partition by username order by id desc) as place from objectchange) c where c.at < :limit or c.place > :most";
		Instant limit = Instant.now().minus(days, ChronoUnit.DAYS);
		em.createNativeQuery("delete from objectchangeitem where change_id in (" + old + ")").setParameter("limit", limit).setParameter("most", maxChanges).executeUpdate();
		int gone = em.createNativeQuery("delete from objectchange where id in (" + old + ")").setParameter("limit", limit).setParameter("most", maxChanges).executeUpdate();
		if (gone > 0) {
			log.info(gone + " changes kept for undo have expired");
		}
	}
}

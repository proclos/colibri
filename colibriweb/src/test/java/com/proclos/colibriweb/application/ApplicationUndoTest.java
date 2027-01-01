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

package com.proclos.colibriweb.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.hibernate.Session;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.proclos.colibriweb.editors.olap.ConnectionEditor;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.olap.DynamicElementList;
import com.proclos.colibriweb.undo.UndoRecorder;

import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.security.identity.CurrentIdentityAssociation;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * Undo and redo of every kind of change that is recorded: after the undo the database holds what it held before the change,
 * row by row and with the same ids, after the redo what it held after it.
 */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationUndoTest {

	private static final ObjectMapper JSON = new ObjectMapper();
	/** What the changes of this test touch, and what a save changes in it without changing the object. */
	private static final List<String> TABLES = List.of("project", "component", "variable", "project_variable", "dashboard", "manageddimension", "managedattribute",
			"dynamicelement", "dimensionaccess", "elementaccess", "chartviewsetting", "cellformat", "project_colibrigroup", "component_colibrigroup",
			"dashboard_colibrigroup");
	private static final String BOOKKEEPING = "'{version,creationdate,modificationdate,creator_id,modificator_id,position}'::text[]";

	@TestHTTPResource("/")
	URL root;

	@Inject
	EntityManager manager;

	private Api api;
	private String changes;

	private interface Call {
		void run() throws Exception;
	}

	private String stored() {
		return QuarkusTransaction.requiringNew().call(() -> {
			StringBuilder all = new StringBuilder();
			for (String table : TABLES) {
				manager.createNativeQuery("select cast(jsonb_strip_nulls(to_jsonb(t) - " + BOOKKEEPING.replace("::text[]", "\\:\\:text[]") + ") as text) from " + table
						+ " t order by 1", String.class).getResultList().forEach(r -> all.append(table).append(' ').append(r).append('\n'));
			}
			return all.toString();
		});
	}

	/** The lines that differ, to read in a failure. */
	private static void same(String expected, String actual, String when) {
		if (!expected.equals(actual)) {
			TreeSet<String> missing = new TreeSet<>(expected.lines().toList()), extra = new TreeSet<>(actual.lines().toList());
			missing.removeAll(actual.lines().toList());
			extra.removeAll(expected.lines().toList());
			assertEquals(String.join("\n", missing), String.join("\n", extra), when);
		}
	}

	private long newest() throws Exception {
		return api.get(changes).path(0).path("id").asLong();
	}

	private JsonNode send(String method, String path, Object body) throws Exception {
		byte[] answer = api.send(method, path, "application/json", body == null ? null : JSON.writeValueAsBytes(body));
		return answer.length == 0 ? JSON.nullNode() : JSON.readTree(answer);
	}

	/** One change through the API: recorded as one, undone, repeated; it stands afterwards. */
	private void change(String what, Call call) throws Exception {
		String before = stored();
		long last = newest();
		call.run();
		String after = stored();
		assertNotEquals(before, after, what + " changes something");
		JsonNode list = api.get(changes);
		long id = list.path(0).path("id").asLong();
		assertTrue(id > last, what + " is recorded: " + list.path(0));
		assertTrue(list.path(1).path("id").asLong() <= last, what + " is one change: " + list);
		assertTrue(list.path(0).path("possible").asBoolean(), what + ": " + list.path(0));
		assertTrue(api.get(changes + "/" + id + "/comparison").size() > 0, what);
		send("POST", changes + "/" + id + "/undo", null);
		same(before, stored(), what + ", undone");
		send("POST", changes + "/" + id + "/redo", null);
		same(after, stored(), what + ", repeated");
		assertEquals(id, newest(), what + ": undo and redo are no entries of their own");
	}

	private JsonNode first(String path) throws Exception {
		return api.get(path).path("items").path(0);
	}

	@Test
	void everyChangeInKjubGoesBack() throws Exception {
		api = new Api(root);
		api.sample("climate", "Climate");
		changes = "/api/olap/changes";
		QuarkusTransaction.requiringNew().run(() -> {
			var group = new com.proclos.colibriweb.entity.user.ColibriGroup();
			group.setName("Undoers");
			group.setActive(true);
			manager.persist(group);
		});
		String view = "/api/olap/views/" + first("/api/olap/views?project=Climate").path("id").asLong();
		JsonNode v = api.get(view);
		long connection = v.path("connectionId").asLong(), project = v.path("projectId").asLong();
		long dimension = first("/api/olap/dimensions?name=Country&connectionId=" + connection).path("id").asLong();
		Map<String, Object> groups = Map.of("viewerGroups", List.of("Undoers"));

		// Views
		change("a View's settings", () -> send("PUT", view, Map.of("name", "Renamed", "description", "Changed", "tags", List.of("a", "b"), "maxRows", 7, "active", false)));
		change("a View's groups", () -> send("PUT", view + "/access", groups));
		change("a new View", () -> send("POST", "/api/olap/views",
				Map.of("projectId", project, "connectionId", connection, "cube", v.path("cube").asText(), "name", "Another", "layout", v.path("layout"))));
		change("a View's own element", () -> send("POST", view + "/dynamic-elements", element(dimension, "Own")));
		change("a deleted View with its element and groups", () -> send("DELETE", view, null));

		// dynamic elements, attributes, restrictions, formats, dimensions
		long[] id = new long[1];
		change("a dynamic element", () -> id[0] = send("POST", "/api/olap/dynamic-elements", element(dimension, "Global")).path("id").asLong());
		String element = "/api/olap/dynamic-elements/" + id[0];
		change("its description", () -> send("PUT", element, Map.of("description", "Changed", "levelOpen", 2)));
		change("another filter", () -> id[0] = send("POST", element + "/filters", filter("Asia")).path("id").asLong());
		change("a changed filter", () -> send("PUT", element + "/filters/" + id[0], filter("Africa")));
		change("a deleted filter", () -> send("DELETE", element + "/filters/" + id[0], null));
		change("a deleted element", () -> send("DELETE", element, null));
		String attributes = "/api/olap/dimensions/" + dimension;
		change("a dimension", () -> send("PUT", attributes, Map.of("friendlyName", "Land", "description", "Where")));
		String access = "/api/olap/dimension-access";
		change("a restriction", () -> id[0] = send("POST", access, Map.of("dimensionId", dimension, "name", "Asia only", "group", "Undoers", "filters", List.of(filter("Asia"))))
				.path("id").asLong());
		change("a changed restriction", () -> send("PUT", access + "/" + id[0], Map.of("description", "Changed", "filters", List.of(filter("Asia"), filter("Africa")))));
		change("a deleted restriction", () -> send("DELETE", access + "/" + id[0], null));
		change("a cell format", () -> send("POST", "/api/olap/cell-formats", Map.of("pattern", "#,##0.0000", "label", 1234.5678)));
		change("a project", () -> send("PUT", "/api/olap/projects/" + project, Map.of("description", "Changed", "tags", List.of("x"))));
		change("a project's groups", () -> send("PUT", "/api/olap/projects/" + project + "/access", groups));

		// dashboards
		long existing = first("/api/olap/dashboards?project=Climate").path("id").asLong();
		change("a copied dashboard", () -> id[0] = send("POST", "/api/olap/dashboards/" + existing + "/copy", Map.of("name", "Copy")).path("id").asLong());
		String dashboard = "/api/olap/dashboards/" + id[0];
		change("a dashboard's settings", () -> send("PATCH", dashboard, Map.of("name", "Second", "description", "Changed", "tags", List.of("x"))));
		JsonNode content = api.get(dashboard + "/widgets").has("views") ? api.get(dashboard + "/widgets") : api.get(dashboard);
		JsonNode one = content.path("views").path(0), two = content.path("views").path(1);
		change("a widget", () -> send("PATCH", dashboard + "/widgets/" + widget(dashboard), Map.of("title", "Changed", "noDataText", "Nothing")));
		change("another widget", () -> send("POST", dashboard + "/views/" + one.path("id").asLong() + "/widgets", Map.of("title", "Third", "widgetType", "NORMAL")));
		change("the order", () -> send("PUT", dashboard + "/order", Map.of("views", order(content))));
		change("a removed widget", () -> send("DELETE", dashboard + "/widgets/" + widget(dashboard), null));
		change("a removed View", () -> send("DELETE", dashboard + "/views/" + two.path("id").asLong(), null));
		change("a dashboard's groups", () -> send("PUT", dashboard + "/access", groups));
		change("a deleted dashboard", () -> send("DELETE", dashboard, null));
		change("a new dashboard", () -> send("POST", "/api/olap/dashboards", Map.of("projectId", project, "connectionId", connection, "name", "Empty")));

		// a new object that is in use stays, with the reason
		long group = send("POST", "/api/olap/dynamic-elements", element(dimension, "Used")).path("id").asLong();
		long creation = newest();
		send("PUT", "/api/olap/dynamic-elements/" + group, Map.of("description", "Changed"));
		assertEquals(409, api.status("POST", changes + "/" + creation + "/undo", "application/json", null), "newest first");
	}

	private static List<Long> order(JsonNode content) {
		List<Long> views = new ArrayList<>();
		content.path("views").forEach(v -> views.add(0, v.path("id").asLong()));
		return views;
	}

	/** The last widget of the first View. */
	private long widget(String dashboard) throws Exception {
		JsonNode widgets = api.get(dashboard).path("views").path(0).path("widgets");
		return widgets.path(widgets.size() - 1).path("id").asLong();
	}

	private static Map<String, Object> element(long dimension, String name) {
		return Map.of("dimensionId", dimension, "name", name, "type", "FILTER", "filters", List.of(filter("Europe")));
	}

	private static Map<String, Object> filter(String value) {
		return Map.of("value", value, "accept", "accept", "operator", "equal", "mode", "rootToBases");
	}

	@Test
	void everyChangeInTheEtlGoesBack() throws Exception {
		api = new Api(root);
		changes = "/api/etl/changes";
		String project = "Undoing", path = "/api/etl/projects/" + project;
		api.project(project);
		change("a project's settings", () -> send("PUT", path, Map.of("description", "Changed", "tags", "x", "contactPerson", "somebody", "guide", "Read me")));
		change("a new extract", () -> api.component(project, Api.table("Rows", "a", "1")));
		change("a changed extract", () -> api.component(project, Api.table("Rows", "a", "2")));
		change("its description", () -> send("PATCH", path + "/extracts/Rows", Map.of("description", "Changed", "tags", "x", "active", false)));
		change("active again", () -> send("PATCH", path + "/extracts/Rows", Map.of("active", true)));
		change("a transform on it", () -> api.component(project,
				"<transform name=\"Two\" type=\"FieldTransform\"><sources><source nameref=\"Rows\" /></sources><target><coordinates><coordinate name=\"a\"><input nameref=\"a\" /></coordinate></coordinates></target></transform>"));
		change("a rename with its references", () -> send("POST", path + "/extracts/Rows/rename", Map.of("newName", "Lines", "updateReferences", true)));
		assertTrue(api.get(path + "/transforms/Two").path("xml").asText().contains("Lines"));
		change("a copy", () -> send("POST", path + "/extracts/Lines/copy", Map.of("newName", "Copy")));
		api.component(project, "<connection name=\"file\" type=\"H2\"><database>undo-test</database><mode>Embedded</mode></connection>");
		for (String load : List.of("One", "Other")) {
			api.component(project, "<load name=\"" + load + "\" type=\"Relational\"><connection nameref=\"file\" /><source nameref=\"Copy\" /><mode>create</mode>"
					+ "<table name=\"" + load + "\" /></load>");
		}
		change("a job", () -> api.component(project, "<job name=\"default\" type=\"Standard\"><executions><execution nameref=\"One\" type=\"load\" /></executions></job>"));
		change("a job's steps", () -> send("PATCH", path + "/jobs/default/steps", Map.of("add", List.of("load Other"))));
		change("a variable", () -> send("PUT", path + "/variables/year", Map.of("value", "2026", "comment", "the year")));
		change("its value", () -> send("PUT", path + "/variables/year", Map.of("value", "2027")));
		change("a second variable", () -> send("PUT", path + "/variables/month", Map.of("value", "12")));
		change("a deleted variable", () -> send("DELETE", path + "/variables/year", null));
		change("a deleted component", () -> send("DELETE", path + "/transforms/Two", null));

		// a secret is neither in the list nor in the comparison, and comes back as it was
		String secret = "very-secret-word";
		change("a variable with a secret", () -> send("PUT", path + "/variables/password", Map.of("value", secret)));
		change("a changed secret", () -> send("PUT", path + "/variables/password", Map.of("value", secret + "-2")));
		change("a connection with a password", () -> api.component(project,
				"<connection name=\"db\" type=\"H2\"><database>x</database><user>u</user><password>" + secret + "</password><mode>Embedded</mode></connection>"));
		for (JsonNode c : api.get(changes)) {
			assertFalse(c.toString().contains(secret), c.toString());
			assertFalse(api.get(changes + "/" + c.path("id").asLong() + "/comparison").toString().contains(secret), "comparison of " + c);
		}
		String kept = QuarkusTransaction.requiringNew().call(() -> String.join("\n",
				manager.createNativeQuery("select coalesce(cast(statebefore as text), '') from objectchangeitem where objecttype = 'COMPONENT'", String.class).getResultList()));
		assertFalse(kept.contains(secret), "a component's secrets are kept encrypted, as in its own table");

		// a save that changes nothing records nothing
		long last = newest();
		send("PUT", path, Map.of("description", "Changed"));
		assertEquals(last, newest());

		// the name taken meanwhile, and the change of somebody else
		send("DELETE", path + "/extracts/Copy?force=true", null);
		long deleted = newest();
		api.component(project, Api.table("Copy", "b", "1"));
		assertEquals(409, api.status("POST", changes + "/" + deleted + "/undo", "application/json", null), "the name is taken");
		api.component(project, Api.table("Copy", "b", "2"));
		long mine = newest();
		new Api(root).as("colleague").component(project, Api.table("Copy", "b", "3"));
		assertEquals(409, api.status("POST", changes + "/" + mine + "/undo", "application/json", null), "changed by a colleague");
		assertTrue(api.get(changes).path(0).path("problem").asText().contains("colleague"));
		assertEquals(404, new Api(root).as("colleague").status("POST", changes + "/" + mine + "/undo", "application/json", null), "of another user");
	}

	/** What the web editors do in one transaction, as the tester and without a page. */
	private static void asEditor(Runnable save) {
		var request = Arc.container().requestContext();
		request.activate();
		try {
			Arc.container().instance(CurrentIdentityAssociation.class).get()
					.setIdentity(QuarkusSecurityIdentity.builder().setPrincipal(new QuarkusPrincipal("tester")).build());
			QuarkusTransaction.requiringNew().run(save);
		} finally {
			request.terminate();
		}
	}

	/** The import of a View's own list of elements; what of the page it needs is left out. */
	private void importOwn(long view, long dimension, String name) {
		var context = new TransferableContext();
		context.setDimension(manager.find(ManagedDimension.class, dimension));
		var list = new DynamicElementList() {
			void read(org.jdom2.Element element) throws ImportException {
				importSingleElement(element);
			}

			@Override
			public boolean isImportable() {
				return true;
			}

			@Override
			public TransferableContext getContext() {
				return context;
			}

			@Override
			public EntityManager getEntityManager() {
				return manager;
			}

			@Override
			public void clearAll() {
				// no page
			}
		};
		list.setView(manager.find(View.class, view));
		try {
			var element = manager.createQuery("from DynamicElement where view.id = :view and name = 'Own'", DynamicElement.class).setParameter("view", view)
					.getSingleResult().toXml();
			element.setAttribute("name", name);
			list.read(element);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/** As the dashboard editor's save: the dashboard, then its Views, their widgets with new ids, new elements with filters. */
	private void saveTree(long id, long dimension) {
		Dashboard d = HibernateUtil.checkManaged(manager, manager.find(Dashboard.class, id));
		d.setDescription("All changed");
		for (DashboardView v : d.getViews()) {
			v.setDescription("Changed too");
			List<ChartViewSetting> widgets = v.getCharts().stream().map(ChartViewSetting::copyOf).toList();
			v.getCharts().clear();
			manager.flush();
			for (ChartViewSetting w : widgets) {
				w.setTitle("Changed widget");
				w.setView(v);
				v.getCharts().add(HibernateUtil.checkMerge(manager, w));
			}
			DynamicElement e = new DynamicElement();
			e.setType(DynamicType.FILTER);
			e.setName("Of View " + v.getId());
			e.setDimension(manager.find(ManagedDimension.class, dimension));
			e.setView(v);
			ElementAccess a = new ElementAccess();
			a.setValue("Europe");
			a.setElement(e);
			e.getElementFilters().add(a);
			HibernateUtil.checkMerge(manager, e);
		}
	}

	private void onlyItem(String type, long id, String action) throws Exception {
		JsonNode items = api.get(changes).path(0).path("items");
		assertEquals(type + " " + id + " " + action + ", 1", items.path(0).path("type").asText() + " " + items.path(0).path("id").asLong() + " "
				+ items.path(0).path("action").asText() + ", " + items.size());
	}

	/** Saves that cascade: a part that is new is a change of the View or dashboard it belongs to, never its creation. */
	@Test
	void everyTreeGoesBackAsAWhole() throws Exception {
		api = new Api(root);
		api.sample("climate", "Climate");
		changes = "/api/olap/changes";
		long view = first("/api/olap/views?project=Climate").path("id").asLong();
		long connection = api.get("/api/olap/views/" + view).path("connectionId").asLong();
		long dimension = first("/api/olap/dimensions?name=Country&connectionId=" + connection).path("id").asLong();
		long dashboard = first("/api/olap/dashboards?project=Climate").path("id").asLong();
		long filterView = QuarkusTransaction.requiringNew().call(() -> manager.find(Dashboard.class, dashboard).getFilterView().get().getId());

		for (long of : new long[] { view, filterView }) {
			String type = of == view ? "VIEW" : "DASHBOARD";
			long object = of == view ? view : dashboard;
			long own = QuarkusTransaction.requiringNew().call(() -> {
				DynamicElement e = new DynamicElement();
				e.setType(DynamicType.FILTER);
				e.setName("Own");
				e.setDimension(manager.find(ManagedDimension.class, dimension));
				e.setView(manager.find(View.class, of));
				manager.persist(e);
				return e.getId();
			});
			change("a clone of an own element, " + type, () -> asEditor(() -> ConnectionEditor.cloneElement(manager, own, "Cloned")));
			onlyItem(type, object, "changed");
			change("an imported own element, " + type, () -> asEditor(() -> importOwn(of, dimension, "Imported")));
			onlyItem(type, object, "changed");
		}
		// "Imported" is in both now: the second import took it from the first View before
		assertEquals(2, api.get("/api/olap/dynamic-elements?limit=200&name=Imported").path("items").findValuesAsText("name").stream().filter("Imported"::equals).count());

		long global = send("POST", "/api/olap/dynamic-elements", element(dimension, "Global")).path("id").asLong();
		change("a clone of a global element", () -> asEditor(() -> ConnectionEditor.cloneElement(manager, global, "Global 2")));
		assertEquals("created", api.get(changes).path(0).path("action").asText());

		change("a dashboard with all below it", () -> asEditor(() -> saveTree(dashboard, dimension)));
		onlyItem("DASHBOARD", dashboard, "changed");
		change("a copy of it", () -> send("POST", "/api/olap/dashboards/" + dashboard + "/copy", Map.of("name", "Tree")));
		change("the dashboard deleted", () -> send("DELETE", "/api/olap/dashboards/" + dashboard, null));

		// a rename rewrites the layouts that show the element
		int most = 0;
		for (JsonNode e : api.get("/api/olap/dynamic-elements?limit=200").path("items")) {
			if (!e.path("viewId").isNumber() && e.path("name").asText().startsWith("19")) {
				change("a rename", () -> send("PUT", "/api/olap/dynamic-elements/" + e.path("id").asLong(), Map.of("name", e.path("name").asText() + " new")));
				most = Math.max(most, api.get(changes).path(0).path("items").size());
			}
		}
		assertTrue(most > 1, "the element and the Views that show it are one change");

		// a writer that forgets to report the object first: found here and in dev mode (UnrecordedWrites) ...
		long last = newest();
		assertThrows(RuntimeException.class, () -> asEditor(() -> {
			DynamicElement e = new DynamicElement();
			e.setType(DynamicType.FILTER);
			e.setName("Unannounced");
			e.setDimension(manager.find(ManagedDimension.class, dimension));
			e.setView(manager.find(View.class, view));
			manager.persist(e);
		}));
		assertThrows(RuntimeException.class, () -> asEditor(() -> manager.find(View.class, view).setDescription("Unannounced")));
		assertThrows(RuntimeException.class, () -> asEditor(() -> {
			CellFormat f = new CellFormat();
			f.setLabel(1234.5);
			manager.persist(f);
		}));
		// ... and in production no undo, with the reason, rather than one that deletes the View
		asEditor(() -> {
			UndoRecorder.created(manager.createQuery("from DynamicElement where view.id = :view", DynamicElement.class).setParameter("view", view).setMaxResults(1)
					.getSingleResult());
			assertNotNull(UndoRecorder.problem());
		});
		asEditor(() -> {
			for (long i = 1; i <= 501; i++) {
				CellFormat f = new CellFormat();
				f.setId(1_000_000 + i);
				UndoRecorder.touch(f);
			}
			assertTrue(UndoRecorder.problem().contains("more than 500"), "too many objects");
		});
		assertEquals(last, newest(), "not recorded");
	}

	/** Stage has a View with 51 MB of XML: more than Jackson reads by default, and its comparison must end. */
	@Test
	void aVeryLargeViewGoesBack() throws Exception {
		api = new Api(root);
		api.sample("climate", "Climate");
		changes = "/api/olap/changes";
		long view = first("/api/olap/views?project=Climate").path("id").asLong();
		change("the layout made large", () -> asEditor(() -> large(view, "a")));
		change("a large View's description", () -> asEditor(() -> {
			View v = manager.find(View.class, view);
			UndoRecorder.touch(v);
			v.setDescription("Large");
		}));
		long start = System.nanoTime();
		change("the whole large layout", () -> asEditor(() -> large(view, "b")));
		assertTrue(api.get(changes + "/" + newest() + "/comparison").toString().contains("too many changes to show"));
		assertTrue(System.nanoTime() - start < 60_000_000_000L, "in reasonable time");
		change("the large View deleted", () -> send("DELETE", "/api/olap/views/" + view, null));
	}

	private void large(long view, String name) {
		UndoRecorder.touch(manager.find(View.class, view));
		manager.createNativeQuery("update component set xml_native = cast('<large>' || (select string_agg('<" + name + " n=\"' || i || '\" text=\"' || repeat('x', 80) "
				+ "|| '\"/>', chr(10)) from generate_series(1, 230000) i) || '</large>' as xml) where id = " + view).executeUpdate();
		assertTrue(((Number) manager.createNativeQuery("select length(cast(xml_native as text)) from component where id = " + view).getSingleResult()).longValue() > 20_000_000);
	}

	/** A new table that hangs on a recorded object has to be recorded with it, or be named here with the reason. */
	@Test
	void everyTableOfARecordedObjectIsKnown() {
		List<String> without = List.of("component_history", "componenthistory", // the ETL editor's own list of versions
				"executioninfo", "executionmessage", "executionstate", // runs: gone with the component, the undo says so
				"componentoutput", // a component's columns as its last run found them, written by the next
				"storeinfo"); // a project's data stores: they stay with it, and a project's delete is not recorded
		List<?> found = QuarkusTransaction.requiringNew().call(() -> manager.unwrap(Session.class).createNativeQuery("select distinct cast(conrelid as regclass)::text || ' -> ' || "
				.replace("::text", "") + "cast(confrelid as regclass) from pg_constraint where contype = 'f' and cast(cast(confrelid as regclass) as text) in ("
				+ String.join(",", TABLES.stream().map(t -> "'" + t + "'").toList()) + ")", String.class).getResultList());
		List<String> unknown = found.stream().map(String::valueOf).filter(f -> !TABLES.contains(f.substring(0, f.indexOf(' '))) && !without.contains(f.substring(0, f.indexOf(' '))))
				.sorted().toList();
		assertEquals(List.of(), unknown);
	}
}

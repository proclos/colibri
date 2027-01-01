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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/** The jobs that work with another installation, RemoteJob and SyncJob. See {@link OtherInstallation}. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationRemoteTest {

	@TestHTTPResource("/")
	URL root;
	@Inject
	EntityManager manager;
	private Api api;
	private OtherInstallation other;

	@BeforeEach
	void start() throws Exception {
		api = new Api(root);
		api.get("/api/etl/projects"); // makes the user
		QuarkusTransaction.requiringNew().run(() -> { // SyncJob asks for the stored role, which a web login brings and a token doesn't
			ColibriUser user = ColibriUser.findByUsername(manager, "tester");
			if (!user.hasRole("etladmin")) {
				user.getRoles().add(ColibriRole.<ColibriRole>find("name", "etladmin").firstResult());
			}
		});
		other = new OtherInstallation(root, "etladmin", "viewadmin");
	}

	@AfterEach
	void stop() {
		other.stop();
	}

	/** Stopped on the other side: here it isn't a success. */
	@Test
	void aRunStoppedThereFails() throws Exception {
		remoteProjects("Stopped", "Stopper");
		api.component("Stopper", other.job("RemoteJob", "<locator>Stopped.jobs.Slow</locator>"));
		long local = api.post("/api/etl/executions", Map.of("project", "Stopper", "scope", "jobs", "name", "RemoteJob")).path("id").asLong();
		JsonNode there = null;
		for (int i = 0; i < 100 && (there == null || there.isMissingNode()); i++) {
			Thread.sleep(200);
			there = api.get("/api/etl/executions?project=Stopped&name=Slow").path("items").path(0);
		}
		Thread.sleep(1500);
		api.send("POST", "/api/etl/executions/" + there.path("id").asLong() + "/stop", "application/json", null);
		JsonNode ended = api.get("/api/etl/executions/" + local + "?wait=true&timeout=60");
		assertEquals("Failed", ended.path("status").asText(), ended.toString());
		assertTrue(ended.path("firstError").asText().contains("ended without completing"), ended.toString());
	}

	/** The members of a group, both ways: nobody is changed, as both sides are one. */
	@Test
	void usersInBothDirections() throws Exception {
		QuarkusTransaction.requiringNew().run(() -> {
			ColibriGroup group = new ColibriGroup();
			group.setName("Synced");
			group.setActive(true);
			manager.persist(group);
			ColibriUser user = new ColibriUser();
			user.setUsername("synced-user");
			user.setLastname("Größe");
			user.setActive(true);
			user.getGroups().add(group);
			manager.persist(user);
		});
		api.project("Users");
		for (String direction : List.of("LocalToRemote", "RemoteToLocal")) {
			api.component("Users", other.job("SyncJob", "<sync direction=\"" + direction + "\"><users><group>Synced</group></users></sync>"));
			api.run("Users", "jobs", "SyncJob");
			assertEquals("Größe Synced", QuarkusTransaction.requiringNew().call(() -> {
				ColibriUser user = ColibriUser.findByUsername(manager, "synced-user");
				return user.getLastname() + " " + String.join(",", user.getGroups().stream().map(ColibriGroup::getName).toList());
			}));
		}
	}

	private static String h2(String database) {
		return "<connection name=\"db\" type=\"H2\"><database>" + database + "</database><mode>Embedded</mode></connection>";
	}

	private static String sql(String name, String query) {
		return "<load name=\"" + name + "\" type=\"RelationalSQL\"><connection nameref=\"db\" /><query><![CDATA[" + query + "]]></query></load>";
	}

	private String log(JsonNode execution) throws Exception {
		return api.get("/api/etl/executions/" + execution.path("id").asLong() + "/log?level=INFO").toString();
	}

	private void remoteProjects(String called, String caller) throws Exception {
		api.project(called);
		api.component(called, h2(called.toLowerCase().replace(' ', '-') + "-test"));
		api.component(called, sql("Setup", "create table done (v varchar(100))"));
		api.run(called, "loads", "Setup");
		api.send("PUT", "/api/etl/projects/" + called + "/variables/v", "application/json", "{\"name\":\"v\",\"value\":\"default\"}".getBytes(StandardCharsets.UTF_8));
		api.component(called, sql("Add", "insert into done values ('${v}')"));
		api.component(called, sql("Bad", "insert into missing values (1)"));
		api.component(called, "<extract name=\"Done\" type=\"Relational\"><connection nameref=\"db\" /><query>select v from done</query></extract>");
		api.component(called, "<job name=\"Slow\" type=\"Groovy\"><jobscript><![CDATA[for (i = 1; i <= 13; i++) { LOG.info('step ' + i + ' of the other side'); Thread.sleep(1000) }; API.executeLoad('Add')]]></jobscript></job>");
		api.project(caller);
	}

	@Test
	void aJobOfTheOtherInstallation() throws Exception {
		remoteProjects("Called", "Caller");
		String variables = "<variables><variable name=\"v\"><default>Größe &amp; more</default></variable></variables>";
		api.component("Caller", other.job("RemoteJob", "<locator>Called.loads.Add</locator>" + variables));
		api.run("Caller", "jobs", "RemoteJob");
		assertEquals(List.of("Größe & more"), api.rows("Called", "extracts", "Done"));
		// it fails there: it fails here, with the reason
		api.component("Caller", other.job("RemoteJob", "<locator>Called.loads.Bad</locator>"));
		assertTrue(api.fail("Caller", "jobs", "RemoteJob").toLowerCase().contains("missing"));
		String log = failure("<locator>Called.loads.Nope</locator>");
		assertTrue(log.contains("Nope"), log);
	}

	private String failure(String content) throws Exception {
		api.component("Caller", other.job("RemoteJob", content));
		return api.fail("Caller", "jobs", "RemoteJob");
	}

	/** Each line of the other side once and all of them, though the token ends meanwhile. */
	@Test
	void aLongRunIsFollowedToItsEnd() throws Exception {
		remoteProjects("Long", "Follower");
		other.callsPerToken = 3;
		api.component("Follower", other.job("RemoteJob", "<locator>Long.jobs.Slow</locator>"));
		String log = log(api.run("Follower", "jobs", "RemoteJob"));
		for (int i = 1; i <= 13; i++) {
			assertEquals(1, log.split("step " + i + " of the other side", -1).length - 1, "step " + i + " in " + log);
		}
		assertTrue(other.logins > 1, "logins: " + other.logins);
		assertEquals(List.of("default"), api.rows("Long", "extracts", "Done"));
	}

	@Test
	void aRefusedLoginSaysWhy() throws Exception {
		api.project("Refused");
		api.component("Refused", other.job("RemoteJob", "<locator>Any.loads.Add</locator>").replace("s&amp;cret", "wrong"));
		String log = api.fail("Refused", "jobs", "RemoteJob");
		assertTrue(log.contains("Invalid user credentials"), log);
		assertFalse(log.contains("wrong"), log);
	}

	@Test
	void projectsInBothDirections() throws Exception {
		api.project("Here");
		api.component("Here", Api.table("Rows", "v", "Größe"));
		api.project("Syncs");
		String projects = "<sync direction=\"%s\"><projects><project>%s</project></projects></sync>";
		api.component("Syncs", other.job("SyncJob", projects.formatted("LocalToRemote", "Here")));
		assertTrue(log(api.run("Syncs", "jobs", "SyncJob")).contains("Created new project"));
		assertEquals(List.of("Größe"), api.rows("There", "extracts", "Rows"));
		// back: what is changed there comes here
		api.component("There", Api.table("Rows", "v", "changed"));
		api.component("Syncs", other.job("SyncJob", projects.formatted("RemoteToLocal", "Here")));
		api.run("Syncs", "jobs", "SyncJob");
		assertEquals(List.of("changed"), api.rows("Here", "extracts", "Rows"));
		// without a direction: from here to there
		api.component("Here", Api.table("Rows", "v", "third"));
		api.component("Syncs", other.job("SyncJob", projects.replace(" direction=\"%s\"", "").formatted("Here")));
		assertTrue(log(api.run("Syncs", "jobs", "SyncJob")).contains("Updated project"));
		assertEquals(List.of("third"), api.rows("There", "extracts", "Rows"));
		for (String direction : List.of("LocalToRemote", "RemoteToLocal")) {
			api.component("Syncs", other.job("SyncJob", projects.formatted(direction, "Nowhere")));
			String log = api.fail("Syncs", "jobs", "SyncJob");
			assertTrue(log.contains("Nowhere"), log);
		}
	}

	private void cube(String database, String value) throws Exception {
		api.component("Olap", "<connection name=\"" + database + "\" type=\"Olap\"><database>" + database + "</database></connection>");
		api.component("Olap", "<load name=\"D" + database + "\" type=\"Dimension\"><connection nameref=\"" + database + "\" /><source nameref=\"Tree\" /><dimension name=\"D\"><elements mode=\"update\" /><consolidations mode=\"update\" /><attributes mode=\"inactive\" /></dimension></load>");
		api.run("Olap", "loads", "D" + database);
		api.component("Olap", Api.table("Facts", "D|E|Value", "a|a|" + value));
		api.component("Olap", "<load name=\"C" + database + "\" type=\"Cube\"><connection nameref=\"" + database + "\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"C\"><dimensions><dimension name=\"D\" input=\"D\" /></dimensions></cube></load>");
		api.run("Olap", "loads", "C" + database);
	}

	private List<String> cells(String database) throws Exception {
		api.component("Olap", "<connection name=\"" + database + "\" type=\"Olap\"><database>" + database + "</database></connection>");
		api.component("Olap", "<extract name=\"X\" type=\"Cube\"><connection nameref=\"" + database + "\" /><query defaultMode=\"onlyBases\"><cube name=\"C\" valuename=\"Value\" /></query></extract>");
		return api.rows("Olap", "extracts", "X");
	}

	@Test
	void databasesInBothDirections() throws Exception {
		api.project("Olap");
		api.component("Olap", Api.table("Items", "type|element", "N|a", "N|b"));
		api.component("Olap", "<transform name=\"Tree\" type=\"TreeNC\"><sources><source nameref=\"Items\" /></sources><target><type><input nameref=\"type\" /></type><element><input nameref=\"element\" /></element></target></transform>");
		cube("SyncHere", "7");
		String data = "<sync direction=\"%s\"><olapdata><database>%s</database></olapdata></sync>";
		api.component("Olap", other.job("SyncJob", data.formatted("LocalToRemote", "SyncHere")));
		api.run("Olap", "jobs", "SyncJob");
		assertEquals(List.of("a|7.0"), cells("SyncThere"));
		cube("SyncThere", "8");
		api.component("Olap", other.job("SyncJob", data.formatted("RemoteToLocal", "SyncHere")));
		api.run("Olap", "jobs", "SyncJob");
		assertEquals(List.of("a|8.0"), cells("SyncHere"));
		for (String direction : List.of("LocalToRemote", "RemoteToLocal")) {
			api.component("Olap", other.job("SyncJob", data.formatted(direction, "SyncNowhere")));
			String log = api.fail("Olap", "jobs", "SyncJob");
			assertTrue(log.contains("SyncNowhere"), direction + ": " + log);
		}
	}
}

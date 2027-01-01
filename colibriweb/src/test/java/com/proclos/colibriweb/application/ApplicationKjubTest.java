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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import com.fasterxml.jackson.databind.JsonNode;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.impl.driver.Driver;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * KJUB's project page in a browser: what only the page does (validators, the save buttons), which no API test reaches. Run
 * with {@code mvn test -Pbrowser-tests}; no pipeline does, scripts/pre-release-check.sh does before a release. The
 * first run downloads Playwright's Firefox to Playwright's cache (~/.cache/ms-playwright). target/kjub-*.png shows how each test left the page.
 */
@Tag("browser")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationKjubTest {

	private static final Map<String, String> NO_DOWNLOAD = Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
	private static final String TAKEN = "Name already in use";
	private static final String DATABASE = "KjubTest";

	@TestHTTPResource("/")
	URL root;

	private Api api;
	private Playwright playwright;
	private Browser browser;
	private Page page;
	private String test;

	/** Firefox only: by itself Playwright downloads every browser it knows. Nothing to do when it is in the cache. */
	@BeforeAll
	static void firefox() throws Exception {
		ProcessBuilder install = Driver.ensureDriverInstalled(NO_DOWNLOAD, false).createProcessBuilder();
		install.command().addAll(List.of("install", "firefox"));
		Process process = install.redirectErrorStream(true).start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertEquals(0, process.waitFor(), output);
	}

	@BeforeEach
	void open(TestInfo info) {
		test = info.getTestMethod().orElseThrow().getName();
		api = new Api(root);
		playwright = Playwright.create(new Playwright.CreateOptions().setEnv(NO_DOWNLOAD));
		browser = playwright.firefox().launch();
		page = browser.newPage(new Browser.NewPageOptions().setViewportSize(2600, 1200));
		page.setDefaultTimeout(20_000);
	}

	@AfterEach
	void close() {
		if (page != null) {
			page.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target", "kjub-" + test + ".png")));
		}
		if (playwright != null) {
			playwright.close();
		}
	}

	/** A project with one connection of the project's own name, to a database with a dimension; the project's id. */
	private long project(String name) throws Exception {
		api.project(name);
		api.component(name, "<connection name=\"" + name + "\" type=\"Olap\"><database>" + DATABASE + "</database></connection>");
		api.component(name, Api.table("Item", "element|parent|weight", "All||1", "A|All|1"));
		api.component(name, "<transform name=\"ItemTree\" type=\"TreePC\"><sources><source nameref=\"Item\" /></sources><target><parent><input nameref=\"parent\" /></parent>"
				+ "<child><input nameref=\"element\" /></child><weight><input nameref=\"weight\" /></weight></target></transform>");
		api.component(name, "<load name=\"Item\" type=\"Dimension\"><connection nameref=\"" + name + "\" /><source nameref=\"ItemTree\" /><dimension name=\"Item\"><elements mode=\"update\" />"
				+ "<consolidations mode=\"update\" /><attributes mode=\"update\" /></dimension></load>");
		api.run(name, "loads", "Item");
		return api.get("/api/etl/projects/" + Api.encode(name)).path("id").asLong();
	}

	private List<JsonNode> stored(String project) throws Exception {
		return StreamSupport.stream(api.get("/api/olap/connections?limit=500").path("items").spliterator(), false)
				.filter(c -> project.equals(c.path("projectName").asText())).toList();
	}

	private List<String> connections(String project) throws Exception {
		return stored(project).stream().map(c -> c.path("name").asText()).sorted().toList();
	}

	private void openProject(long id) {
		page.navigate(root.toString().replaceFirst("/$", "") + "/KJUB/project/edit.xhtml?id=" + id);
		settle();
	}

	/** The page's ajax requests are answered and drawn. */
	private void settle() {
		page.waitForFunction("() => window.PrimeFaces && PrimeFaces.ajax.Queue.isEmpty() && jQuery.active === 0 && document.readyState === 'complete'");
		page.waitForTimeout(300);
	}

	private Locator panel(String selector) {
		return page.locator("[id='connectionPanel'] " + selector + ":visible").first();
	}

	/** The panel of a new connection with the database chosen. */
	private void newConnection() {
		page.locator("button[title='create Connection']:visible").click();
		settle();
		panel(".ui-selectonemenu").click();
		page.locator(".ui-selectonemenu-panel:visible li").filter(new Locator.FilterOptions().setHasText(Pattern.compile("^" + DATABASE + "$"))).first().click();
		settle();
	}

	private void name(String name) {
		Locator field = panel("input[id$='nameField']");
		field.fill(name);
		field.press("Tab");
		settle();
	}

	private void save() {
		panel("a[title='save']").click();
		settle();
	}

	private void select(String connection) {
		page.locator(".connectionlist").getByText(connection, new Locator.GetByTextOptions().setExact(true)).first().click();
		settle();
	}

	@Test
	void aNewConnectionGetsAFreeName() throws Exception {
		String project = "KjubCreate";
		long id = project(project);
		openProject(id);
		newConnection(); // stored at once, named after its database
		assertEquals(List.of(project, DATABASE), connections(project));
		for (String taken : List.of(project, project.toUpperCase())) {
			name(taken);
			assertTrue(panel("[class*='ui-message']").innerText().contains(TAKEN));
			save();
			assertEquals(List.of(project, DATABASE), connections(project));
		}
		openProject(id);
		newConnection();
		assertEquals(List.of(project, DATABASE, DATABASE + " 2"), connections(project));
		name("Second");
		save();
		assertEquals(List.of(project, DATABASE, "Second"), connections(project));
		for (JsonNode connection : stored(project)) { // the new ones have the database's dimension
			if (!project.equals(connection.path("name").asText())) {
				assertEquals(1, api.get("/api/olap/dimensions?connectionId=" + connection.path("id").asLong()).path("total").asInt(), connection.toString());
			}
		}
	}

	@Test
	void aCloneNeedsANameOfItsOwn() throws Exception {
		String project = "KjubClone";
		openProject(project(project));
		select(project);
		cloneAs(project);
		assertTrue(page.locator(".ui-overlaypanel:visible [class*='ui-message']").first().innerText().contains(TAKEN));
		assertEquals(List.of(project), connections(project));
		cloneAs("Copy");
		assertEquals(List.of("Copy", project), connections(project));
		// its XML too: an export takes the name from there
		String xml = api.get("/api/etl/projects/" + project + "/connections/Copy").path("xml").asText();
		assertTrue(xml.contains("name=\"Copy\""), xml);
	}

	private void cloneAs(String name) {
		if (page.locator(".ui-overlaypanel:visible").count() == 0) {
			page.locator("[title='Clone Connection']:visible").click();
		}
		Locator field = page.locator(".ui-overlaypanel:visible input[type='text']").first();
		field.fill("");
		field.pressSequentially(name);
		page.locator(".ui-overlaypanel:visible button").filter(new Locator.FilterOptions().setHasText("Clone Connection")).click();
		settle();
	}

	@Test
	void aConnectionIsRenamedAndDescribed() throws Exception {
		String project = "KjubSave";
		openProject(project(project));
		select(project);
		panel("textarea").fill("Described");
		save(); // its own name stays allowed
		assertEquals("Described", stored(project).get(0).path("description").asText());
		name("Renamed");
		save();
		assertEquals(List.of("Renamed"), connections(project));
		assertTrue(api.get("/api/etl/projects/" + project + "/connections/Renamed").path("xml").asText().contains(DATABASE));
	}
}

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

package com.proclos.colibriweb.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.proclos.colibriweb.rest.olap.OlapApiException;

import io.quarkiverse.mcp.server.ResourceManager;
import io.quarkiverse.mcp.server.ResourceResponse;
import io.quarkiverse.mcp.server.TextResourceContents;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

/**
 * The KJUB help (resource/doc/kjub-help, copied into the application as {@code mcp/kjub-help/} by the pom) for the KJUB
 * MCP server and the OLAP API ({@code /api/olap/help}): each page as a resource {@code kjub-help://<page>} and through the tool {@code read_help}. The pages are
 * those the help's index (README.md) links to, so a new page needs no code. Plan ai-mcp-integration §6.
 */
@ApplicationScoped
public class KjubHelp {

	static final String DIR = "mcp/kjub-help/";
	static final String INDEX = "README";
	static final String SCHEME = "kjub-help://";

	private static final Logger log = LogManager.getLogger(KjubHelp.class);
	private static final Pattern LINK = Pattern.compile("\\]\\(([a-z0-9-]+)\\.md(?:#[^)]*)?\\)");
	private static final Pattern TITLE = Pattern.compile("(?m)^#\\s+(.+)$");

	@Inject
	ResourceManager resources;

	@ConfigProperty(name = "colibri.mcp.enabled", defaultValue = "false")
	boolean enabled;

	/** Page name -> Markdown, the index first; empty where the help was not packaged. */
	private final Map<String, String> pages = new LinkedHashMap<>();

	void register(@Observes StartupEvent ev) {
		String index = packaged(INDEX);
		if (index == null) {
			log.info("KJUB help not packaged (" + DIR + "): the KJUB MCP server and the OLAP API offer no help pages");
			return;
		}
		pages.put(INDEX, index);
		for (String page : linkedPages(index)) {
			String text = packaged(page);
			if (text != null) {
				pages.put(page, text);
			}
		}
		if (!enabled) { // the pages are for the OLAP API too
			return;
		}
		for (Map.Entry<String, String> p : pages.entrySet()) {
			String uri = SCHEME + p.getKey();
			String text = p.getValue();
			resources.newResource("kjub-help-" + p.getKey()).setServerName(KjubMcpTools.SERVER).setUri(uri).setMimeType("text/markdown")
					.setTitle(INDEX.equals(p.getKey()) ? "KJUB help: index" : "KJUB help: " + title(text, p.getKey())).setDescription(INDEX.equals(p.getKey())
							? "The KJUB help's index and core concepts (cube, dimension, element, View, dashboard)"
							: "KJUB help page " + title(text, p.getKey()))
					.setHandler(args -> new ResourceResponse(new TextResourceContents(uri, text, "text/markdown"))).register();
		}
	}

	/** A page's Markdown, the index without one; 404 for an unknown page. */
	public String read(String page) {
		String name = page == null || page.isBlank() ? INDEX : page.trim().replaceFirst("\\.md$", "");
		String text = pages.get(name);
		if (text == null) {
			throw OlapApiException.notFound("Help page", "'" + name + "'", pages.isEmpty() ? ": the help is not part of this installation's build" : "; the pages: " + String.join(", ", names()));
		}
		return text;
	}

	/** The pages, index first. */
	public List<String> names() {
		return new ArrayList<>(pages.keySet());
	}

	/** A page's Markdown, or null. */
	String page(String name) {
		return pages.get(name);
	}

	String title(String name) {
		String text = pages.get(name);
		return text == null ? name : title(text, name);
	}

	/** The pages an index links to, in order, each once. */
	static List<String> linkedPages(String index) {
		List<String> result = new ArrayList<>();
		Matcher m = LINK.matcher(index);
		while (m.find()) {
			if (!result.contains(m.group(1)) && !INDEX.equals(m.group(1))) {
				result.add(m.group(1));
			}
		}
		return result;
	}

	static String title(String markdown, String fallback) {
		Matcher m = TITLE.matcher(markdown);
		return m.find() ? m.group(1).replaceAll("\\s*\\{#[^}]*\\}", "").trim() : fallback;
	}

	private static String packaged(String page) {
		try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(DIR + page + ".md")) {
			return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			log.warn("KJUB help page " + page + " not readable: " + e.getMessage());
			return null;
		}
	}
}

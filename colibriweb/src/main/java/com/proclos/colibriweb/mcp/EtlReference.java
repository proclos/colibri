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
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.proclos.colibriweb.rest.etl.EtlApiException;

import io.quarkiverse.mcp.server.ResourceManager;
import io.quarkiverse.mcp.server.ResourceResponse;
import io.quarkiverse.mcp.server.TextResourceContents;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response.Status;

/**
 * The ETL component reference (resource/doc/etl-components, copied into the application as {@code mcp/etl-components/}
 * by the pom) for the ETL MCP server: each page as a resource {@code etl-reference://<page>}, and through the tool
 * {@code read_reference}, which can also return one section (a component type's description). The pages are those
 * the reference's index links to. Plan ai-mcp-integration §6.1.
 * <p>
 * A build may bring more pages (the private part, {@code src/ticketing/doc/etl-components}, packaged into the same folder by its
 * Maven profile): their index rows come as {@code index-extension.md}, appended to the index, so its links name them like the
 * others. The help site's build does the same (scripts/build-doc-site.sh).
 */
@ApplicationScoped
public class EtlReference {

	static final String DIR = "mcp/etl-components/";
	static final String INDEX = "README";
	static final String INDEX_EXTENSION = "index-extension";
	static final String SCHEME = "etl-reference://";

	private static final Logger log = LogManager.getLogger(EtlReference.class);
	private static final Pattern HEADING = Pattern.compile("(?m)^(#{1,6})\\s+(.+?)\\s*$");
	private static final Pattern ANCHOR = Pattern.compile("(?m)^<!-- component: [^>]*-->\\R");
	private static final Pattern ANCHOR_TYPE = Pattern.compile("(?m)^<!-- component: ([a-z]+/[A-Za-z0-9_]+)(?: \\([a-z]+\\))? -->");

	@Inject
	ResourceManager resources;

	@ConfigProperty(name = "colibri.mcp.enabled", defaultValue = "false")
	boolean enabled;

	private final Map<String, String> pages = new LinkedHashMap<>();
	/** Per component type ("scope/Type") where the reference describes it: its section and its group's introduction. */
	private final Map<String, TypeDoc> types = new LinkedHashMap<>();
	private String common;

	/** Where the reference describes a component type: the page, the section's heading line, the section, the group's introduction. */
	record TypeDoc(String page, String heading, String section, String intro) {
	}

	private boolean loaded;

	void register(@Observes StartupEvent ev) {
		if (!enabled) {
			return;
		}
		load();
		if (pages.isEmpty()) {
			log.info("ETL component reference not packaged (" + DIR + "): the ETL MCP server offers no reference pages");
			return;
		}
		for (Map.Entry<String, String> p : pages.entrySet()) {
			String uri = SCHEME + p.getKey();
			String text = p.getValue();
			String title = INDEX.equals(p.getKey()) ? "index" : KjubHelp.title(text, p.getKey());
			resources.newResource("etl-reference-" + p.getKey()).setServerName(EtlMcpTools.SERVER).setUri(uri).setMimeType("text/markdown")
					.setTitle("ETL component reference: " + title).setDescription("ETL component reference: " + title)
					.setHandler(args -> new ResourceResponse(new TextResourceContents(uri, text, "text/markdown"))).register();
		}
	}

	/**
	 * The page that describes a component type ({@code scope/Type}, e.g. {@code transforms/FieldTransform}), or null: for the
	 * component editor's link into the help site, whatever page the type's section is on.
	 */
	public String pageOf(String scopeAndType) {
		load();
		TypeDoc doc = types.get(scopeAndType);
		return doc == null ? null : doc.page();
	}

	/** Reads the packaged pages once (also without the MCP server: the editor's help link needs where a type is described). */
	private synchronized void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		String index = packaged(INDEX);
		if (index == null) {
			return;
		}
		String extension = packaged(INDEX_EXTENSION);
		if (extension != null) {
			index = index.stripTrailing() + "\n" + extension;
		}
		pages.put(INDEX, index);
		for (String page : KjubHelp.linkedPages(index)) {
			String raw = readRaw(page);
			if (raw != null) {
				pages.put(page, withoutAnchors(raw));
				types.putAll(typeDocs(page, raw));
				if ("common".equals(page)) {
					common = raw;
				}
			}
		}
	}

	/** A page's Markdown (the index without one), or one section of it, with the outlines of the types it describes; 404 for an unknown one. */
	public String read(String page, String section) {
		load();
		List<String> names = names();
		if (names.isEmpty()) {
			throw new EtlApiException(Status.NOT_FOUND, "The ETL component reference is not part of this installation's build");
		}
		String name = page == null || page.isBlank() ? INDEX : page.trim().replaceFirst("\\.md$", "");
		String text = page(name);
		if (text == null) {
			throw new EtlApiException(Status.NOT_FOUND, "No reference page '" + page + "'. The pages: " + names);
		}
		if (section != null && !section.isBlank()) {
			String part = section(text, section);
			if (part == null) {
				List<String> elsewhere = find(section.trim());
				throw new EtlApiException(Status.NOT_FOUND, "No section '" + section + "' on page " + name + "."
						+ (elsewhere.isEmpty() ? "" : " Found on: " + elsewhere));
			}
			StringBuilder out = new StringBuilder(part);
			String headingLine = part.lines().findFirst().orElse("");
			for (String key : typesOf(name, headingLine)) {
				String outline = outline(key.substring(0, key.indexOf('/')), key.substring(key.indexOf('/') + 1));
				if (outline != null) {
					out.append("\n\n").append(OUTLINE_LEGEND).append(" ").append(key).append("\n```\n").append(outline).append("```");
				}
			}
			return out.toString();
		}
		return text;
	}

	List<String> names() {
		return new ArrayList<>(pages.keySet());
	}

	String page(String name) {
		return pages.get(name);
	}

	/** The headings of all pages that contain {@code text} (ignoring case), as "page: heading". */
	List<String> find(String text) {
		List<String> result = new ArrayList<>();
		String needle = text.toLowerCase(Locale.ROOT);
		pages.forEach((page, markdown) -> {
			Matcher m = HEADING.matcher(markdown);
			while (m.find()) {
				if (clean(m.group(2)).toLowerCase(Locale.ROOT).contains(needle)) {
					result.add(page + ": " + clean(m.group(2)));
				}
			}
		});
		return result;
	}

	/**
	 * The section of a page whose heading contains {@code heading} (ignoring case; an exact match wins): from that heading
	 * to the next heading of the same or a higher level. Null when no heading matches.
	 */
	static String section(String markdown, String heading) {
		String needle = heading.trim().toLowerCase(Locale.ROOT);
		Matcher m = HEADING.matcher(markdown);
		int start = -1;
		int level = 0;
		int fallbackStart = -1;
		int fallbackLevel = 0;
		while (m.find()) {
			String h = clean(m.group(2)).toLowerCase(Locale.ROOT);
			if (h.equals(needle) || h.replaceAll("`", "").equals(needle)) {
				start = m.start();
				level = m.group(1).length();
				break;
			}
			if (fallbackStart < 0 && h.contains(needle)) {
				fallbackStart = m.start();
				fallbackLevel = m.group(1).length();
			}
		}
		if (start < 0) {
			start = fallbackStart;
			level = fallbackLevel;
		}
		if (start < 0) {
			return null;
		}
		Matcher next = HEADING.matcher(markdown);
		int end = markdown.length();
		if (next.find(start + 1)) {
			do {
				if (next.start() > start && next.group(1).length() <= level) {
					end = next.start();
					break;
				}
			} while (next.find());
		}
		// without the next section's anchor comment (<!-- component: … -->) before its heading
		return markdown.substring(start, end).trim().replaceFirst("(\\s*<!--[^>]*-->)+$", "").trim();
	}

	private static String clean(String heading) {
		return heading.replaceAll("\\s*\\{#[^}]*\\}", "").trim();
	}

	private static String packaged(String page) {
		String raw = readRaw(page);
		return raw == null ? null : withoutAnchors(raw);
	}

	/**
	 * Without the anchor comments that tie a section to its component type (scripts/etl-component-inventory.py, {@link #typeDocs}):
	 * they mean nothing to a reader.
	 */
	static String withoutAnchors(String raw) {
		return ANCHOR.matcher(raw).replaceAll("");
	}

	/**
	 * The component types a page describes, by their anchor comments (<!-- component: scope/Type -->, several directly
	 * above one heading share it): the section below the anchors, to the next heading of its level or above, and the
	 * introduction of the group it is in (from the heading above it to that heading's first sub-heading), both without
	 * anchors. A second anchor of a type (another registration) doesn't replace the first.
	 */
	static Map<String, TypeDoc> typeDocs(String page, String raw) {
		Map<String, TypeDoc> result = new LinkedHashMap<>();
		Matcher a = ANCHOR_TYPE.matcher(raw);
		while (a.find()) {
			String key = a.group(1);
			Matcher h = HEADING.matcher(raw);
			if (!h.find(a.end()) || result.containsKey(key)) {
				continue;
			}
			int start = h.start();
			int level = h.group(1).length();
			String heading = h.group(0).trim();
			int end = raw.length();
			Matcher next = HEADING.matcher(raw);
			int from = h.end();
			while (next.find(from)) {
				if (next.group(1).length() <= level) {
					end = next.start();
					break;
				}
				from = next.end();
			}
			// the introductions of the headings above it (the group's, the page's): from such a heading to the first heading after it
			StringBuilder intro = new StringBuilder();
			Matcher up = HEADING.matcher(raw.substring(0, start));
			int wanted = level;
			List<int[]> ancestors = new ArrayList<>();
			List<int[]> all = new ArrayList<>();
			while (up.find()) {
				all.add(new int[] { up.start(), up.end(), up.group(1).length() });
			}
			for (int i = all.size() - 1; i >= 0; i--) {
				if (all.get(i)[2] < wanted) {
					ancestors.add(all.get(i));
					wanted = all.get(i)[2];
				}
			}
			for (int[] anc : ancestors) {
				Matcher first = HEADING.matcher(raw);
				int introEnd = first.find(anc[1]) ? first.start() : start;
				intro.append(withoutAnchors(raw.substring(anc[1], Math.min(introEnd, start)))).append('\n');
			}
			result.put(key, new TypeDoc(page, heading, withoutAnchors(raw.substring(start, end)).trim(), intro.toString()));
		}
		return result;
	}

	/** The component types whose section starts with this heading line, e.g. "### File" on the page extracts. */
	List<String> typesOf(String page, String headingLine) {
		List<String> result = new ArrayList<>();
		types.forEach((key, doc) -> {
			if (doc.page().equals(page) && doc.heading().equals(headingLine.trim())) {
				result.add(key);
			}
		});
		return result;
	}

	/**
	 * The outline of a component type's XML from its schema, with the meanings of the reference (its section, its group's
	 * introduction, common.md); null when the type is unknown or has no schema.
	 */
	public String outline(String scope, String type) {
		load();
		try {
			var descriptor = com.proclos.etl.core.component.ComponentFactory.getInstance().getComponentDescriptor(type, scope);
			if (descriptor == null) {
				return null;
			}
			org.w3c.dom.Document xsd = com.proclos.etl.core.config.ConfigValidator.getInstance()
					.getSchemaDocument(Class.forName(descriptor.getClassName()), false);
			TypeDoc doc = types.get(scope + "/" + descriptor.getName());
			OptionMeanings meanings = new OptionMeanings();
			if (doc != null) {
				meanings.add(doc.section(), 0).add(doc.intro(), 1);
			}
			meanings.add(common, 2);
			return SchemaOutline.render(SchemaOutline.lines(xsd), meanings);
		} catch (Exception e) {
			log.debug("No outline for " + scope + "/" + type + ": " + e.getMessage());
			return null;
		}
	}

	/** The legend of {@link #outline}. */
	static final String OUTLINE_LEGEND = "Outline of the XML from the type's schema (all it allows; ? optional, * any number, + at least one, "
			+ "@ an attribute, \"one of\" a choice; after — the meaning from this reference):";

	private static String readRaw(String page) {
		try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(DIR + page + ".md")) {
			return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			log.warn("ETL reference page " + page + " not readable: " + e.getMessage());
			return null;
		}
	}
}

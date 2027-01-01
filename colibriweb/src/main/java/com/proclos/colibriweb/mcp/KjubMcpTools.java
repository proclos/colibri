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

import static com.proclos.colibriweb.rest.olap.ElementNames.*;
import static com.proclos.colibriweb.rest.olap.ElementRanking.tops;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.olap.OlapQueryService;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.client.ClientOlapService;
import com.proclos.colibriweb.rest.olap.CubeReads;
import com.proclos.colibriweb.rest.olap.ElementRanking;
import com.proclos.colibriweb.rest.olap.OlapLookup;
import com.proclos.colibriweb.rest.olap.ViewLayouts;
import com.proclos.colibriweb.rest.olap.ViewReads;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.RequestUri;
import io.quarkiverse.mcp.server.ResourceTemplate;
import io.quarkiverse.mcp.server.ResourceTemplateArg;
import io.quarkiverse.mcp.server.TextResourceContents;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

/**
 * The reading tools of the KJUB MCP server ({@code /mcp/kjub}; plan ai-mcp-integration §6, §10): cubes, elements, cells,
 * Views, the help and the designers' guide. Views and dynamic elements are written by {@link KjubViewTools}. Each tool
 * acts as the logged-in user with their KJUB rights ({@link McpSupport}).
 */
@McpServer(KjubMcpTools.SERVER)
public class KjubMcpTools {

	static final String SERVER = "kjub";

	@Inject
	McpSupport support;

	@Inject
	ClientOlapService olap;

	@Inject
	ViewReads viewReads;

	@Inject
	ApiReads apiReads;

	@Inject
	ElementRanking ranking;

	@Inject
	CubeReads reads;

	@Inject
	KjubHelp help;

	/** Up to this length describe_cube carries the project's guide itself; a longer one is named for read_guide. */
	static final int GUIDE_IN_PROFILE = 4000;

	@Tool(name = "list_cubes", description = "Lists the OLAP cubes you may read in KJUB, by project: each connection (project/connection) "
			+ "with the cubes its Views use. Start here; then describe_cube for the cube you need. "
			+ "With many projects, narrow it with search.",
			annotations = @Tool.Annotations(title = "List cubes", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String listCubes(@ToolArg(description = "Only projects, connections or cubes whose name contains this text (ignoring case)", required = false)
	String search) {
		List<Connection> readable = support.readableConnections();
		Map<Long, Map<String, Long>> cubes = new HashMap<>();
		for (Object[] row : support.em()
				.createQuery("select v.connection.id, v.type, count(v) from View v where v.active = true and v.connection is not null and v.type is not null group by v.connection.id, v.type",
						Object[].class)
				.getResultList()) {
			cubes.computeIfAbsent((Long) row[0], k -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER)).put(String.valueOf(row[1]), (Long) row[2]);
		}
		String needle = search == null ? "" : search.trim().toLowerCase();
		Map<String, StringBuilder> byProject = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		Map<String, String> projectNotes = new HashMap<>();
		Map<String, List<String>> guidesByDatabase = guidesByDatabase();
		for (Connection c : readable) {
			String project = c.getProject() != null ? c.getProject().getName() : "(no project)";
			Map<String, Long> used = cubes.getOrDefault(c.getId(), Map.of());
			if (!needle.isEmpty() && !project.toLowerCase().contains(needle) && !c.getName().toLowerCase().contains(needle)
					&& used.keySet().stream().noneMatch(k -> k.toLowerCase().contains(needle))) {
				continue;
			}
			StringBuilder line = byProject.computeIfAbsent(project, k -> new StringBuilder());
			if (c.getProject() != null && c.getProject().getDescription() != null && !c.getProject().getDescription().isBlank()) {
				String d = c.getProject().getDescription().trim().replaceAll("\\s+", " ");
				projectNotes.putIfAbsent(project, d.length() > 160 ? d.substring(0, 157) + "…" : d);
			}
			line.append("- connection ").append(McpSupport.qualifiedName(c)).append(" (id ").append(c.getId()).append(')');
			if (used.isEmpty()) {
				line.append(": no Views yet (describe_cube lists its cubes)");
			} else {
				line.append(": ");
				List<String> parts = new ArrayList<>();
				used.keySet().forEach(cube -> parts.add("cube " + cube)); // no View counts: they would count Views the user can't open
				line.append(String.join(", ", parts));
			}
			if (hasGuide(c, guidesByDatabase)) {
				line.append("; the designers wrote a guide for its data (describe_cube includes it, read_guide)");
			}
			line.append('\n');
		}
		if (byProject.isEmpty()) {
			return needle.isEmpty() ? "You may read no OLAP cube in KJUB." : "Nothing you may read matches '" + search + "'.";
		}
		StringBuilder out = new StringBuilder();
		byProject.forEach((project, lines) -> {
			out.append("## ").append(project).append('\n');
			if (projectNotes.containsKey(project)) {
				out.append("Project description: ").append(projectNotes.get(project)).append('\n');
			}
			out.append(lines);
		});
		return out.toString();
	}

	@Tool(name = "describe_cube", description = "Describes a cube for interpreting its data: its dimensions in coordinate order with their types "
			+ "(MEASURE = the key figures, TIME = dates; other types mark dimensions colibri treats specially, e.g. for access restrictions), the "
			+ "measures with their formulas, "
			+ "levels with sample elements, attributes, designers' notes, and how the saved Views format the measures (their units, e.g. a currency) and filter "
			+ "dimensions (the usual total to query). Read it before querying a cube.",
			annotations = @Tool.Annotations(title = "Describe a cube", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String describeCube(@ToolArg(description = "The connection as list_cubes names it (project/connection)") String connection,
			@ToolArg(description = "The cube's name; may be left out when the connection's database has one cube", required = false) String cube) {
		Connection c = support.connection(connection);
		return ToolSupport.call(() -> reads.describe(OlapReadRegistry.Source.MCP, "MCP describe_cube", support.kjubUser(), support.kjub(), c, cube)) + guideSection(c);
	}

	@Tool(name = "find_elements", description = "Finds elements of a dimension by their name or readable name (contains, ignoring case), as you may see "
			+ "them in KJUB. Returns their element names for queries, with readable name and parents.",
			annotations = @Tool.Annotations(title = "Find elements", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String findElements(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dimension's name, as describe_cube lists it") String dimension,
			@ToolArg(description = "Text to look for in the element's name or readable name") String text,
			@ToolArg(description = "At most this many results (default 20, at most 100)", required = false) Integer limit) {
		Connection c = support.connection(connection);
		CubeReads.Found found = ToolSupport.call(() -> reads.find(support.kjubUser(), c, dimension, text, limit == null || limit <= 0 ? 20 : Math.min(limit, 100)));
		if (found.total() == 0) {
			return "No element of " + dimension + " contains '" + text + "'.";
		}
		StringBuilder out = new StringBuilder();
		for (CubeReads.FoundElement e : found.elements()) {
			out.append("- ").append(e.element());
			if (e.name() != null && !e.name().equals(e.element())) {
				out.append(" = ").append(e.name());
			}
			out.append(e.children() == 0 ? " (base element" : " (consolidated, " + e.children() + " children");
			if (!e.parents().isEmpty()) {
				out.append("; parent ").append(String.join(", ", e.parents().stream().limit(3).toList()));
			}
			out.append(')');
			if (e.meaning() != null && !e.meaning().equals(e.element())) {
				out.append(" — meaning: ").append(e.meaning().replaceAll("\\s+", " "));
			}
			out.append('\n');
		}
		if (found.total() > found.elements().size()) {
			out.append("… ").append(found.total() - found.elements().size()).append(" more; give a more specific text.\n");
		}
		return out.toString();
	}

	@Tool(name = "read_attributes", description = "Reads attribute values of a dimension's elements: its OLAP attributes and its composite "
			+ "attributes (one label, or one column per piece, as a View shows them), as describe_cube lists both. Give elements (their "
			+ "names), or parent (its children), or neither (the elements from the top down, in tree order). Attributes describe the "
			+ "elements; they are no cube values. Returns a table, one row per element; an empty cell: no value.",
			annotations = @Tool.Annotations(title = "Read attributes", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String readAttributes(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dimension's name, as describe_cube lists it") String dimension,
			@ToolArg(description = "The attributes, OLAP or composite (default: all OLAP attributes)", required = false) List<String> attributes,
			@ToolArg(description = "The elements, by element name (default: see parent)", required = false) List<String> elements,
			@ToolArg(description = "An element whose children to read, instead of elements", required = false) String parent,
			@ToolArg(description = "At most this many elements (default 50, at most 500)", required = false) Integer limit) {
		Connection c = support.connection(connection);
		CubeReads.Attributes read = ToolSupport.call(() -> reads.attributes(support.kjubUser(), c, dimension, attributes, elements, parent,
				limit == null || limit <= 0 ? 50 : Math.min(limit, 500)));
		if (read.columns().isEmpty()) {
			return "Dimension " + dimension + " has no OLAP attributes" + (read.composites().isEmpty() ? "." : "; its composite attributes: "
					+ String.join(", ", read.composites()) + " (they are made of OLAP attributes only, so they show the names).");
		}
		StringBuilder out = new StringBuilder();
		out.append("| Element | ").append(String.join(" | ", read.columns())).append(" |\n|").append(" --- |".repeat(read.columns().size() + 1)).append('\n');
		for (CubeReads.ElementValues e : read.elements()) {
			out.append("| ").append(cell(e.element()));
			e.values().forEach(v -> out.append(" | ").append(cell(v)));
			out.append(" |\n");
		}
		int more = read.total() - read.elements().size();
		if (more > 0) {
			out.append("… ").append(more).append(" more elements; give elements or parent, or a higher limit.\n");
		}
		if (!read.missing().isEmpty()) {
			out.append("Not found (find_elements finds the names): ").append(String.join(", ", read.missing())).append('\n');
		} else if (read.elements().isEmpty()) {
			out.append("No elements.\n");
		}
		return out.toString();
	}

	private static String cell(String value) {
		return value == null ? "" : value.replace("|", "\\|").replaceAll("\\s+", " ").trim();
	}

	@Tool(name = "query_cells", description = "Reads values of a cube. Choose elements per dimension in 'select' (dimension name -> list of element "
			+ "names, as describe_cube and find_elements give them); a dimension left out takes its single top element, a "
			+ "dimension with several tops must be chosen. Every combination of the chosen elements is one cell (at most 500). Values are "
			+ "as KJUB computes them for you (your restrictions apply), unformatted.",
			annotations = @Tool.Annotations(title = "Query cells", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String queryCells(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The cube's name") String cube,
			@ToolArg(description = "Per dimension the element names to read, a list or one name, e.g. {\"<measure dimension>\": [\"<measure>\", \"<measure>\"], \"<time dimension>\": \"<year>\"}")
			Map<String, Object> select) {
		Connection c = support.connection(connection);
		CubeReads.Cells read = ToolSupport.call(() -> reads.cells(OlapReadRegistry.Source.MCP, "MCP query_cells", support.kjubUser(), c, cube, selectLists(select), 500));
		StringBuilder out = new StringBuilder();
		if (!read.totalsUsed().isEmpty()) {
			out.append("Totals used: ").append(String.join("; ", read.totalsUsed().entrySet().stream().map(t -> t.getKey() + " = " + t.getValue()).toList()))
					.append("\n\n");
		}
		List<Integer> shown = new ArrayList<>();
		for (int d = 0; d < read.dimensions().size(); d++) {
			if (!read.totalsUsed().containsKey(read.dimensions().get(d))) {
				shown.add(d);
			}
		}
		out.append("| ");
		shown.forEach(d -> out.append(read.dimensions().get(d)).append(" | "));
		out.append("value |\n|").append(" --- |".repeat(shown.size() + 1)).append('\n');
		for (CubeReads.Cell cell : read.cells()) {
			out.append("| ");
			for (int d : shown) {
				String e = cell.elements().get(d);
				out.append(named(e, read.names().getOrDefault(read.dimensions().get(d), Map.of()).get(e))).append(" | ");
			}
			out.append(cell.value() == null ? "(empty)" : number(cell.value())).append(" |\n");
		}
		return out.toString();
	}

	@Tool(name = "rank_elements", description = "Ranks the elements below an element by one measure, largest first (or smallest): the top or "
			+ "bottom n of a dimension's elements for one slice of the other dimensions, in one exact call. By default the parent's children; "
			+ "with depth the elements that many levels below it (e.g. the customers under all regions and countries), or with depth 0 all "
			+ "its base elements, so you never need to rank level by level. The other dimensions are chosen as in query_cells (left out = "
			+ "their single top). Returns rank, readable name, element name, the element above it (for depth other than 1), value and share "
			+ "of the parent's total.",
			annotations = @Tool.Annotations(title = "Rank elements", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String rankElements(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The cube's name") String cube,
			@ToolArg(description = "The dimension whose elements are ranked") String dimension,
			@ToolArg(description = "The element whose children are ranked; left out: the dimension's single top", required = false) String parent,
			@ToolArg(description = "The measure element (of the MEASURE dimension) to rank by; left out for a cube without one", required = false) String measure,
			@ToolArg(description = "The other dimensions' elements, one per dimension (a name, or a list of one), e.g. {\"<time dimension>\": \"<month>\"}", required = false)
			Map<String, Object> select,
			@ToolArg(description = "How many (default 10, at most 50); negative: the smallest first", required = false) Integer top,
			@ToolArg(description = "Levels below the parent to rank: 1 = its children (default), 2 = their children, and so on; 0 = all "
					+ "base elements under the parent. A branch that ends earlier contributes its base element.", required = false) Integer depth) {
		Connection c = support.connection(connection);
		var user = support.kjubUser();
		int depthOf = depth == null ? 1 : depth;
		ElementRanking.Result r = ToolSupport.call(() -> ranking.rank(OlapReadRegistry.Source.MCP, "MCP rank_elements " + dimension, user, c,
				new ElementRanking.Request(cube, dimension, parent, measure, selectSingles(select),
						top == null || top == 0 ? 10 : Math.min(Math.abs(top), 50), top != null && top < 0, depthOf)));
		StringBuilder out = new StringBuilder();
		boolean showAbove = depthOf != 1;
		out.append(depthOf == 1 ? "Children of " : depthOf == 0 ? "Base elements of " : "Elements " + depthOf + " levels below ").append(r.parent()).append(" in ")
				.append(r.dimension()).append(r.measure() != null ? " by " + r.measure() : "").append(": ").append(r.withValue())
				.append(" of ").append(r.elements()).append(" have a value; parent total ").append(number(r.total())).append('\n');
		if (!r.totalsUsed().isEmpty()) {
			out.append("Totals used: ").append(String.join("; ", r.totalsUsed().entrySet().stream().map(t -> t.getKey() + " = " + t.getValue()).toList())).append('\n');
		}
		out.append(showAbove ? "\n| rank | element | above | value | share |\n| --- | --- | --- | --- | --- |\n"
				: "\n| rank | element | value | share |\n| --- | --- | --- | --- |\n");
		for (ElementRanking.Ranked e : r.ranked()) {
			out.append("| ").append(e.rank()).append(" | ").append(named(e.element(), e.name())).append(" | ");
			if (showAbove) {
				out.append(named(e.above(), e.aboveName())).append(" | ");
			}
			out.append(number(e.value())).append(" | ").append(e.share() == null ? "" : number(e.share() * 100) + " %").append(" |\n");
		}
		if (r.ranked().size() > 1) {
			// the sum a model would otherwise add up itself (2026-11-27: it summed ten shares to 61 % instead of 59.2 %)
			out.append("\nThe ").append(r.ranked().size()).append(" listed together: ").append(number(r.listed()))
					.append(r.listedShare() == null ? "" : ", " + number(r.listedShare() * 100) + " % of the parent total").append('\n');
		}
		return out.toString();
	}

	private static String named(String element, String name) {
		return name == null || name.equals(element) ? element : name + " (" + element + ")";
	}

	@Tool(name = "read_help", description = "Reads a page of the KJUB help, written for KJUB's users: what cubes, dimensions, elements, Views, "
			+ "dashboards and dynamic elements are, and how KJUB shows them. Without a page: the index with the core concepts and the list "
			+ "of pages. Use it to explain KJUB's terms or how a View or dashboard works.",
			annotations = @Tool.Annotations(title = "Read the KJUB help", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String readHelp(@ToolArg(description = "The page, as the index lists it (e.g. view, dashboard, dynamic-elements, glossary)", required = false)
			String page) {
		support.kjubUser();
		String text = ToolSupport.call(() -> help.read(page));
		List<String> names = help.names();
		return page == null || page.isBlank() || KjubHelp.INDEX.equals(page) ? text + "\n\nPages for read_help: " + String.join(", ", names.subList(1, names.size())) : text;
	}

	@Tool(name = "read_guide", description = "Reads the guide that the designers of a connection's project wrote for interpreting its data: "
			+ "the meanings of abbreviations and codes, which measure answers which question, sign conventions, how current the data are. "
			+ "What it says comes before your own reading of names. list_cubes says which projects have one.",
			annotations = @Tool.Annotations(title = "Read the project's guide", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String readGuide(@ToolArg(description = "The connection (project/connection)") String connection) {
		Connection c = support.connection(connection);
		List<Project> guides = reads.guides(c);
		if (guides.isEmpty()) {
			return "No guide was written for the data of " + McpSupport.qualifiedName(c) + ".";
		}
		StringBuilder out = new StringBuilder();
		for (Project p : guides) {
			out.append(guideHeading(p, c)).append("\n\n").append(p.getGuide().trim()).append("\n\n");
		}
		return out.toString();
	}

	/** Per OLAP database name, the projects with a guide that connect to it (for list_cubes, without opening databases). */
	private Map<String, List<String>> guidesByDatabase() {
		Map<String, List<String>> map = new HashMap<>();
		for (Project p : support.em().createQuery("from Project p where p.guide is not null", Project.class).getResultList()) {
			if (p.hasGuide()) {
				for (Connection other : p.getConnections()) {
					if (other.isOlap()) {
						map.computeIfAbsent(other.getDatabaseName(), k -> new ArrayList<>()).add(p.getName());
					}
				}
			}
		}
		return map;
	}

	private static boolean hasGuide(Connection c, Map<String, List<String>> guidesByDatabase) {
		return (c.getProject() != null && c.getProject().hasGuide()) || guidesByDatabase.containsKey(c.getDatabaseName());
	}

	private static String guideHeading(Project p, Connection c) {
		return "## Guide of the project " + p.getName() + (p.equals(c.getProject()) ? "" : " (for the same database)")
				+ ", written by its designers; it comes before your own reading of names";
	}

	/** The end of a cube profile: the guides when short, else a pointer to read_guide; nothing without one. */
	String guideSection(Connection c) {
		return guideSection(reads.guides(c), c);
	}

	static String guideSection(List<Project> guides, Connection c) {
		if (guides.isEmpty()) {
			return "";
		}
		int length = guides.stream().mapToInt(p -> p.getGuide().trim().length()).sum();
		if (length > GUIDE_IN_PROFILE) {
			return "\n## Guide\n\nThe designers wrote a guide for these data (" + length + " characters, projects "
					+ guides.stream().map(Project::getName).toList() + "): read it with read_guide before interpreting the data.\n";
		}
		StringBuilder out = new StringBuilder();
		for (Project p : guides) {
			out.append('\n').append(guideHeading(p, c)).append("\n\n").append(p.getGuide().trim()).append('\n');
		}
		return out.toString();
	}

	@ResourceTemplate(name = "cube_profile", uriTemplate = "kjub-cube://{connectionId}/{cube}", mimeType = "text/markdown",
			description = "The generated profile of a cube (as describe_cube gives it), by the connection's id (list_cubes names it) and the cube's name.")
	public TextResourceContents cubeProfile(@ResourceTemplateArg(name = "connectionId") String connectionId, @ResourceTemplateArg(name = "cube") String cube,
			RequestUri uri) {
		return new TextResourceContents(uri.value(), describeCube(connectionId, java.net.URLDecoder.decode(cube, StandardCharsets.UTF_8)),
				"text/markdown");
	}

	@Tool(name = "list_views", description = "Lists the saved Views of a connection that you may open in KJUB, with their cube and description.",
			annotations = @Tool.Annotations(title = "List Views", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String listViews(@ToolArg(description = "The connection (project/connection)") String connection) {
		Connection c = support.connection(connection);
		List<View> views = readableViews(c);
		if (views.isEmpty()) {
			return "No View of " + McpSupport.qualifiedName(c) + " you may open.";
		}
		StringBuilder out = new StringBuilder();
		for (View v : views) {
			out.append("- ").append(v.getName()).append(" (id ").append(v.getId()).append(", cube ").append(v.getType()).append(')');
			if (v.getDescription() != null && !v.getDescription().isBlank()) {
				out.append(": ").append(v.getDescription().trim().replaceAll("\\s+", " "));
			}
			out.append('\n');
		}
		return out.toString();
	}

	@Tool(name = "run_view", description = "Runs a saved View as KJUB shows it to you (its layout, formats and your restrictions) and returns its "
			+ "table with formatted values. filters overrides filter dimensions (dimension -> element name). A View with more rows than "
			+ "maxRows is read page by page: the answer's last line names the offset of the next page.",
			annotations = @Tool.Annotations(title = "Run a View", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String runView(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The View's name or id, as list_views gives it, or the id of a dashboard's View (list_dashboards)") String view,
			@ToolArg(description = "Filter overrides: dimension -> element name", required = false) Map<String, String> filters,
			@ToolArg(description = "At most this many rows (default 50, at most 500)", required = false) Integer maxRows,
			@ToolArg(description = "Rows to skip, for the next page (default 0)", required = false) Integer offset) {
		Connection c = support.connection(connection);
		View v = ToolSupport.find(() -> support.lookup().view(c, view, true), KjubViewTools.WHERE_VIEWS);
		int rows = maxRows == null || maxRows <= 0 ? 50 : Math.min(maxRows, 500);
		int skip = offset == null || offset < 0 ? 0 : offset;
		ViewReads.Answer answer = ToolSupport.call(() -> viewReads.view(new ViewReads.Caller(OlapReadRegistry.Source.MCP, support.kjubUser()), v,
				new ViewReads.Options(filters, rows, skip)));
		return "View " + v.getName() + " (cube " + answer.cube().getName() + ")" + (skip > 0 ? ", rows from " + (skip + 1) : "") + "\n"
				+ table(answer.result(), answer.cube(), rows, skip);
	}

	/** A View's result as a Markdown table (rows headers with readable names, formatted values), as run_view and preview_view answer. */
	static String table(OlapQueryService.Result result, ICube k, int rows) {
		return table(result, k, rows, -1);
	}

	/** As {@link #table(OlapQueryService.Result, ICube, int)}; offset ≥ 0: the page's offset, for the next page's hint. */
	static String table(OlapQueryService.Result result, ICube k, int rows, int offset) {
		StringBuilder out = new StringBuilder();
		if (!result.columnDimensions().isEmpty()) {
			out.append("Columns from ").append(String.join(", ", result.columnDimensions())).append("; rows from ")
					.append(String.join(", ", result.rowDimensions())).append("\n");
		}
		out.append("\n| ");
		result.rowHeaders().forEach(h -> out.append(h).append(" | "));
		for (List<String> headers : result.filledColumnHeaders()) { // a merged header cell is empty right of its first column: filled
			out.append(String.join(" / ", headers)).append(" | ");
		}
		out.append("\n|").append(" --- |".repeat(result.rowHeaders().size() + result.columns().size())).append('\n');
		Map<String, IDimension> rowDims = new HashMap<>();
		Map<String, IAttribute> names = new HashMap<>();
		for (IDimension d : k.getDimensions()) {
			rowDims.put(d.getName(), d);
		}
		for (OlapQueryService.Row r : result.rows()) {
			out.append("| ");
			for (OlapQueryService.Member m : r.members()) {
				String shown = m.label() != null ? m.label() : m.name();
				IDimension d = rowDims.get(m.dimension());
				if (d != null && shown.equals(m.name())) { // the layout shows the bare element name: add the readable one
					IAttribute name = names.computeIfAbsent(m.dimension(), x -> nameAttribute(d));
					String readable = readable(d, name, m.name());
					if (readable != null && !readable.equals(m.name())) {
						shown = readable + " (" + m.name() + ")";
					}
				}
				out.append(shown).append(" | ");
			}
			r.cells().forEach(cell -> out.append(cell.formatted() != null ? cell.formatted() : cell.value() == null ? "" : cell.value()).append(" | "));
			out.append('\n');
		}
		if (result.truncated()) {
			out.append(offset >= 0 ? "\n(cut at " + rows + " rows; next page: offset " + (offset + result.rows().size()) + ")\n"
					: "\n(cut at " + rows + " rows; ask for more with maxRows)\n");
		}
		return out.toString();
	}

	/** Standalone Views (not dashboard widgets) of the connection that the user may open. */
	List<View> readableViews(Connection c) {
		return ToolSupport.call(() -> support.lookup().views(c));
	}

	/** A value as text for a model: plain decimals, at most two places, no exponent. */
	static String number(Object v) {
		if (v instanceof Number n) {
			BigDecimal b = new BigDecimal(n.toString()).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
			return b.scale() < 0 ? b.setScale(0).toPlainString() : b.toPlainString();
		}
		return String.valueOf(v);
	}

	static IDatabase requireDatabase(Connection c) {
		return ToolSupport.call(() -> ViewLayouts.requireDatabase(c));
	}

	static ICube cube(IDatabase database, String name) {
		return ToolSupport.call(() -> OlapLookup.cube(database, name));
	}

	static IDimension dimension(IDatabase database, String name) {
		return ToolSupport.call(() -> OlapLookup.dimension(database, name));
	}

	/**
	 * query_cells' select: per dimension a list of element names or one name (models give either; a number such as a
	 * year counts as its text). Refused, naming the dimension, for anything else.
	 */
	static Map<String, List<String>> selectLists(Map<String, Object> select) {
		Map<String, List<String>> out = new LinkedHashMap<>();
		if (select == null) {
			return out;
		}
		select.forEach((dimension, value) -> {
			List<String> names = new ArrayList<>();
			if (value instanceof Collection<?> list) {
				for (Object v : list) {
					names.add(elementName(dimension, v));
				}
			} else {
				names.add(elementName(dimension, value));
			}
			out.put(dimension, names);
		});
		return out;
	}

	/** rank_elements' select: per dimension one element name, also given as a list of one. */
	static Map<String, String> selectSingles(Map<String, Object> select) {
		Map<String, String> out = new LinkedHashMap<>();
		selectLists(select).forEach((dimension, names) -> {
			if (names.size() != 1) {
				throw new ToolCallException("select: give one element for " + dimension + " (rank_elements reads one slice; " + names.size()
						+ " given). Rank per element, or use query_cells for several.");
			}
			out.put(dimension, names.get(0));
		});
		return out;
	}

	private static String elementName(String dimension, Object value) {
		if (value instanceof String text) {
			return text;
		}
		if (value instanceof Number || value instanceof Boolean) {
			return value.toString();
		}
		throw new ToolCallException("select: " + dimension + " needs element names (a text or a list of texts), not "
				+ (value == null ? "null" : value instanceof Map ? "an object" : value.getClass().getSimpleName()) + ".");
	}
}

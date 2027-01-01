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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.CompositeAttributes;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.colibriweb.olap.OlapQueryService;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.olap.DimensionResource;
import com.proclos.colibriweb.rest.olap.DynamicElementResource;
import com.proclos.colibriweb.rest.olap.OlapDtoMapper;
import com.proclos.colibriweb.rest.olap.ViewLayouts;
import com.proclos.colibriweb.rest.olap.ViewReads;
import com.proclos.colibriweb.rest.olap.ViewResource;
import com.proclos.colibriweb.undo.ObjectType;
import com.proclos.colibriweb.undo.UndoService;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.DynamicElementPayload;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.ElementFilterPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.AttributePiecePayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.SyntheticAttributePayload;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewPayload;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.Errors;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Prompt;
import io.quarkiverse.mcp.server.PromptArg;
import io.quarkiverse.mcp.server.PromptMessage;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

/**
 * Phase 2 of the KJUB MCP server (plan ai-mcp-integration §6.6, 2026-12-03): Views and dynamic elements. Reading
 * and previewing need a KJUB role; saving needs {@code viewmanager} or {@code viewadmin}. A new View gets no viewer
 * groups (the project's settings apply), sharing stays in KJUB, nothing is deleted but what the caller created and
 * undoes ({@link ChangeTools}). The OLAP API's resources do the work, so the checks are the API's.
 */
@McpServer(KjubMcpTools.SERVER)
public class KjubViewTools {

	private static final Logger log = LogManager.getLogger(KjubViewTools.class);
	private static final ObjectMapper JSON = new ObjectMapper();

	/** Members a dynamic element's answer lists at most. */
	static final int MEMBERS_SHOWN = 30;

	@Inject
	McpSupport support;

	@Inject
	ViewReads viewReads;

	@Inject
	ViewResource views;

	@Inject
	DynamicElementResource dynamicElements;

	@Inject
	DimensionResource dimensions;

	@Inject
	ChangeTools changes;

	@Inject
	UndoService undo;

	static final String LAYOUT_HELP = "The layout as a JSON object (or the same JSON as a string): {\"rows\": [axis…], \"columns\": [axis…], \"filters\": [axis…], \"unused\": [axis…], "
			+ "\"sort\": {…}}; an axis is {\"dimension\": \"<name>\", \"selectedElements\": [{\"path\": [\"<root>\", \"<element>\"], \"open\": true}, …], "
			+ "\"attribute\": \"<attribute shown instead of the name>\"}; the path's last entry is the element, the ones before it its "
			+ "parents (only needed where a name occurs under several parents). A dynamic element is selected by its tree name: \"*<name>\" "
			+ "for one of the dimension, \"·<name>\" for one of the View (that View given as view). An unknown dynamic element is refused, never left out. No selectedElements: the dimension's top elements. In filters, "
			+ "\"active\": true marks the element filtered on. Dimensions left out are added as filters at their top. get_view shows "
			+ "the layout of a saved View in this form.";

	// --- reading -----------------------------------------------------------

	@Tool(name = "get_view", description = "Shows a saved View the way to change it: its settings, the layout in words (rows, columns, filters with "
			+ "their elements, expanded elements, sort) and as the JSON save_view and preview_view take, its version (for save_view) and "
			+ "the dynamic elements of its own. Dimensions the layout names but the cube no longer has are listed and left out of the JSON "
			+ "(the View runs without them); repair_view removes them from the stored View.", annotations = @Tool.Annotations(title = "Show a View's layout", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String getView(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The View's name or id, as list_views gives it, or the id of a dashboard's View (list_dashboards)") String view) {
		Connection c = support.connection(connection);
		View v = view(c, view, true);
		ViewPayload p = OlapDtoMapper.view(v);
		List<String> notInCube = dropNotInCube(p.layout, c, v.getType());
		StringBuilder out = new StringBuilder();
		out.append("# View ").append(v.getName()).append(" (id ").append(v.getId()).append(", version ").append(v.getVersion()).append(")\n");
		out.append("Cube: ").append(v.getType()).append('\n');
		if (p.description != null && !p.description.isBlank()) {
			out.append("Description: ").append(p.description.trim()).append('\n');
		}
		out.append("Number format: ").append(p.numberFormat == null ? "(default)" : p.numberFormat).append("; zero suppression: ")
				.append(p.zeroSupMode == null ? "NONE" : p.zeroSupMode).append('\n');
		out.append('\n').append(outline(p.layout));
		List<DynamicElement> own = v.getDynamicElements().stream().sorted().toList();
		if (!own.isEmpty()) {
			out.append("\n## Dynamic elements of this View (select them as \"·<name>\")\n");
			for (DynamicElement de : own) {
				out.append("- ").append(de.getName()).append(" (id ").append(de.getId()).append(", version ").append(de.getVersion()).append(", ").append(de.getType()).append(", dimension ")
						.append(de.getDimension().getName()).append(')');
				if (de.getDescription() != null && !de.getDescription().isBlank()) {
					out.append(": ").append(de.getDescription().trim().replaceAll("\\s+", " "));
				}
				out.append('\n');
			}
		}
		if (!notInCube.isEmpty()) {
			out.append("\n## Not in the cube\nThe layout names dimensions the cube ").append(v.getType()).append(" no longer has: ")
					.append(String.join(", ", notInCube)).append(". The View runs without them, and the JSON below leaves them out, so "
							+ "preview_view and save_view take it. repair_view removes them from the stored View (and selected elements "
							+ "that no longer exist).\n");
		}
		out.append("\n## Layout as JSON\n```json\n").append(json(p.layout)).append("\n```\n");
		return out.toString();
	}

	/**
	 * Takes the dimensions out of a layout that the View's cube no longer has (KJUB and run_view skip them; the layout check
	 * refuses them), as "name (axis)". Nothing when the cube can't be read: then the layout stays as stored.
	 */
	static List<String> dropNotInCube(ViewLayout layout, Connection c, String cubeName) {
		List<String> dropped = new ArrayList<>();
		if (layout == null || cubeName == null || cubeName.isBlank()) {
			return dropped;
		}
		Set<String> names = new HashSet<>();
		try {
			IDatabase database = c.getDatabase();
			ICube cube = database != null ? database.getCubeByName(cubeName) : null;
			if (cube == null) {
				return dropped;
			}
			for (IDimension d : cube.getDimensions()) {
				names.add(d.getName());
			}
		} catch (Exception e) {
			return dropped;
		}
		for (var axis : new Object[][] { { "rows", layout.rows }, { "columns", layout.columns }, { "filters", layout.filters },
				{ "unused", layout.unused } }) {
			@SuppressWarnings("unchecked")
			List<AxisDimension> list = (List<AxisDimension>) axis[1];
			if (list != null) {
				list.removeIf(ad -> {
					boolean gone = ad != null && ad.dimension != null && !names.contains(ad.dimension);
					if (gone) {
						dropped.add(ad.dimension + " (" + axis[0] + ")");
					}
					return gone;
				});
			}
		}
		return dropped;
	}

	@Tool(name = "preview_view", description = "Runs a View that is not saved: a cube and a layout (as get_view shows it, see the layout "
			+ "argument), with your restrictions, and returns the table as run_view does. Use it before save_view, and after "
			+ "save_dynamic_element to see an element's values. Elements that don't exist are named with the closest names.",
			annotations = @Tool.Annotations(title = "Preview a View", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public String previewView(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The cube's name") String cube, @ToolArg(description = LAYOUT_HELP) Object layout,
			@ToolArg(description = "A saved View's name or id (or a dashboard View's id) whose own dynamic elements (·name) the layout uses", required = false) String view,
			@ToolArg(description = "Zero suppression: NONE, ROWS, COLUMNS or BOTH (default NONE)", required = false) String zero_suppression,
			@ToolArg(description = "Number format, e.g. #,##0.00", required = false) String number_format,
			@ToolArg(description = "At most this many rows (default 50, at most 500)", required = false) Integer max_rows,
			@ToolArg(description = "Rows to skip, for the next page (default 0)", required = false) Integer offset) {
		Connection c = support.connection(connection);
		ICube k = KjubMcpTools.cube(KjubMcpTools.requireDatabase(c), cube);
		View v = view == null || view.isBlank() ? null : view(c, view, true);
		ViewLayout l = layout(layout);
		List<String> added = complete(l, k);
		int rows = max_rows == null || max_rows <= 0 ? 50 : Math.min(max_rows, 500);
		int skip = offset == null || offset < 0 ? 0 : offset;
		OlapQueryService.Result result = ToolSupport.call(() -> viewReads.layout(new ViewReads.Caller(OlapReadRegistry.Source.MCP, support.kjubUser()), c, k.getName(), l, v,
				number_format, null, zeroSupMode(zero_suppression), new ViewReads.Options(null, rows, skip))).result();
		return "Preview (not saved), cube " + k.getName() + (skip > 0 ? ", rows from " + (skip + 1) : "")
				+ (added.isEmpty() ? "" : "; added as filters at their top: " + String.join(", ", added)) + "\n" + KjubMcpTools.table(result, k, rows, skip);
	}

	// --- writing -----------------------------------------------------------

	@Tool(name = "save_view", description = "Saves a View: creates it (connection, cube, name, layout) or, with view and the version get_view "
			+ "showed, replaces its settings and layout (fields left out stay). Checks every selected element first. Only when the user asked "
			+ "for it; preview_view first. A new View gets no sharing of its own: who sees it follows the project's settings; sharing is set "
			+ "in KJUB. undo_change takes a save back. Needs the role viewmanager or viewadmin.",
			annotations = @Tool.Annotations(title = "Save a View", readOnlyHint = false, destructiveHint = true, idempotentHint = false,
					openWorldHint = false))
	@Transactional
	public String saveView(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The View's name (new or changed)", required = false) String name,
			@ToolArg(description = "The cube (for a new View)", required = false) String cube,
			@ToolArg(description = LAYOUT_HELP + " Left out on a change: the layout stays.", required = false) Object layout,
			@ToolArg(description = "The View to change: its name or id, or a dashboard View's id (get_dashboard); left out: a new View", required = false) String view,
			@ToolArg(description = "The version get_view showed (to change a View)", required = false) Integer version,
			@ToolArg(description = "What the View shows, for people and models; \"\" removes it", required = false) String description,
			@ToolArg(description = "Number format, e.g. #,##0.00", required = false) String number_format,
			@ToolArg(description = "Zero suppression: NONE, ROWS, COLUMNS or BOTH", required = false) String zero_suppression) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		ViewPayload p = new ViewPayload();
		p.name = name;
		p.description = description;
		p.numberFormat = number_format;
		p.zeroSupMode = zero_suppression == null ? null : zeroSupMode(zero_suppression);
		if (view == null || view.isBlank()) {
			if (name == null || name.isBlank() || cube == null || cube.isBlank() || blank(layout)) {
				throw new ToolCallException("A new View needs name, cube and layout (or give view to change one).");
			}
			ICube k = KjubMcpTools.cube(KjubMcpTools.requireDatabase(c), cube);
			p.layout = layout(layout);
			requireKnownDynamicElements(p.layout, c, null);
			List<String> added = complete(p.layout, k);
			p.projectId = c.getProject().getId();
			p.connectionId = c.getId();
			p.cube = k.getName();
			ViewPayload saved = (ViewPayload) ToolSupport.call(() -> views.create(p)).getEntity();
			log.info("MCP: " + user.getUsername() + " created View " + saved.id + " " + saved.name + " through an AI client");
			return "Created View " + saved.name + " (id " + saved.id + ", version " + saved.version + ") in " + McpSupport.qualifiedName(c)
					+ (added.isEmpty() ? "" : "; added as filters at their top: " + String.join(", ", added))
					+ ". Who sees it follows the project's settings; sharing is set in KJUB. run_view shows it." + undoHint();
		}
		View v = view(c, view, true);
		DashboardView inDashboard = v instanceof DashboardView dv ? dv : null;
		if (inDashboard != null && name != null) {
			throw new ToolCallException("View " + v.getId() + " is a dashboard's: it is named after its place (" + v.getName() + "), leave out name.");
		}
		if (version == null) {
			throw new ToolCallException("Give the version get_view showed (View " + v.getName() + " is at version " + v.getVersion() + ").");
		}
		if (!blank(layout)) {
			p.layout = layout(layout);
			requireKnownDynamicElements(p.layout, c, v);
			if (v.getType() != null) { // a dashboard's filter bar has no cube
				complete(p.layout, KjubMcpTools.cube(KjubMcpTools.requireDatabase(c), v.getType()));
			}
		}
		p.version = version;
		ViewPayload saved = ToolSupport.call(() -> views.update(v.getId(), null, p));
		log.info("MCP: " + user.getUsername() + " changed View " + saved.id + " " + saved.name + " through an AI client");
		return "Changed View " + saved.name + " (id " + saved.id + "), now version " + saved.version + ". run_view shows it." + undoHint();
	}

	@Tool(name = "save_dynamic_element", description = "Creates or changes a dynamic element: a named set of elements of a dimension that "
			+ "Views select like an element (\"*<name>\" for one of the dimension, \"·<name>\" for one of a View). Types: EXPLICIT (listed "
			+ "elements: filters with value = element name; operation SCRIPT for a formula over them), FILTER (rules on names or "
			+ "attributes), TIME (a time span; script: the span's XML, as read_help dynamic-elements describes), RANKING (top N, ABC, "
			+ "share or condition by a value of the cube; script), COMPOSITION and ALL_THE_REST (other dynamic elements). With view it "
			+ "belongs to that View only (prefer this unless the user wants it for every View of the dimension). Only when the user "
			+ "asked for it. The answer lists the elements it contains; preview_view shows their values. undo_change takes it back. "
			+ "Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "Save a dynamic element", readOnlyHint = false,
					destructiveHint = true, idempotentHint = false, openWorldHint = false))
	@Transactional
	public String saveDynamicElement(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dimension") String dimension,
			@ToolArg(description = "The element's name (new or changed)", required = false) String name,
			@ToolArg(description = "EXPLICIT, FILTER, TIME, RANKING, COMPOSITION or ALL_THE_REST (for a new one; default FILTER)", required = false) String type,
			@ToolArg(description = "A saved View's name or id, or a dashboard View's id: the new element belongs to that View only", required = false) String view,
			@ToolArg(description = "The element to change: its id (get_view and describe_cube list them); left out: a new one", required = false) Long element,
			@ToolArg(description = "With element: the version get_view or the last save showed; a change made meanwhile is then refused", required = false) Integer version,
			@ToolArg(description = "The rule rows as JSON, applied in order: [{\"value\": \"…\", \"accept\": \"accept\", \"operator\": \"equal\", "
					+ "\"mode\": \"rootToBases\", \"attribute\": \"…\", \"weight\": 1.0, \"block\": 0}, …]. accept: accept (add what the rule finds, "
					+ "default), deny (remove it), restrict (keep only it). operator: equal (default; value = an element name, or the attribute's "
					+ "value), contains (value is part of it), like (value is a regular expression, e.g. \"^20(24|25)$\"), inRange (a numeric "
					+ "range: [10,20] with both ends, (10,20) without, [100,] from 100), inLevelRange (value \"[from,to]\", the brackets required: an "
					+ "element's level is its distance from the top, the top elements are 0, so \"[1,1]\" = the elements right below the top), "
					+ "isEmpty (the attribute has no value). mode, which elements around the matching ones are taken: onlyNodes (exactly the "
					+ "matching ones), onlyBases (the base elements below them), onlyRoots (the top elements above them), nodesToBases (them and "
					+ "everything below), rootToNodes (them and everything above), rootToBases (everything above and below, default), "
					+ "rootToConsolidates (as rootToBases without base elements). attribute: match the attribute's value "
					+ "instead of the name (empty: the name). weight: for EXPLICIT the element's weight (1.0; -1.0 subtracts). block: rows of "
					+ "different blocks combine with or, rows of one block in order. For EXPLICIT one row per element, value = its name. "
					+ "Given on a change: replaces all rows.", required = false) String filters,
			@ToolArg(description = "TIME, RANKING, or EXPLICIT with operation SCRIPT: the script. For SCRIPT a formula over "
					+ "the listed elements, e.g. return Employees ? Total_Pay / Employees : 0 (+ - * / %, comparisons, && || !, condition ? a : b, "
					+ "abs, min, max, round; a name with _ for spaces, or as it is in square brackets: [Margin %])", required = false) String script,
			@ToolArg(description = "How it adds up: SUM (default), AVG, MIN, MAX, SCRIPT (EXPLICIT only), …", required = false) String operation,
			@ToolArg(description = "What it means, for people and models; \"\" removes it", required = false) String description) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		ManagedDimension md = managedDimension(c, dimension);
		DynamicElementPayload p = new DynamicElementPayload();
		p.name = name;
		p.description = description;
		p.script = script;
		if (type != null && !type.isBlank()) {
			p.type = enumValue(DynamicType.class, type, "type");
		}
		if (operation != null && !operation.isBlank()) {
			p.operation = enumValue(ElementOperation.class, operation, "operation");
		}
		if (filters != null && !filters.isBlank()) {
			try {
				p.filters = JSON.readValue(filters, new TypeReference<List<ElementFilterPayload>>() {
				});
			} catch (Exception e) {
				throw new ToolCallException("filters is no valid JSON list of rows: " + Errors.describe(e));
			}
		}
		DynamicElementPayload saved;
		boolean created = element == null;
		if (created) {
			if (name == null || name.isBlank()) {
				throw new ToolCallException("A new dynamic element needs a name.");
			}
			p.dimensionId = md.getId();
			if (view != null && !view.isBlank()) {
				View v = view(c, view, true); // a dashboard's View too
				saved = (DynamicElementPayload) ToolSupport.call(() -> views.createDynamicElement(v.getId(), p)).getEntity();
			} else {
				saved = (DynamicElementPayload) ToolSupport.call(() -> dynamicElements.create(p)).getEntity();
			}
		} else {
			DynamicElement de = support.em().find(DynamicElement.class, element);
			if (de == null || !de.getDimension().getId().equals(md.getId())) {
				throw new ToolCallException("No dynamic element " + element + " in dimension " + md.getName() + " of " + McpSupport.qualifiedName(c));
			}
			p.version = version;
			saved = ToolSupport.call(() -> dynamicElements.update(element, null, p));
		}
		DynamicElement de = support.em().find(DynamicElement.class, saved.id);
		log.info("MCP: " + user.getUsername() + (created ? " created" : " changed") + " dynamic element " + saved.id + " " + saved.name
				+ " through an AI client");
		return (created ? "Created" : "Changed") + " the dynamic element " + saved.name + " (id " + saved.id + ", version " + saved.version + ", " + saved.type + ") of dimension "
				+ md.getName() + (saved.viewId != null ? ", of View " + saved.viewId + " only" : ", for every View of the dimension")
				+ ". A View selects it as \"" + saved.treeName + "\"." + undoHint() + "\n" + members(de, c);
	}

	@Tool(name = "save_attribute", description = "Creates or changes a composite attribute of a dimension: pieces made of the dimension's "
			+ "OLAP attributes (describe_cube lists them) and the element's name, shown as one label (the pieces joined by the "
			+ "delimiter, e.g. \"1210 Vienna 21\") or, with multi_column, as one column per piece. A View shows it in place of the "
			+ "element names (\"attribute\" on a layout axis); read_attributes gives its values. Only when the user asked for it. The "
			+ "answer shows its values for a few elements. undo_change takes it back. Needs the role viewmanager or viewadmin.",
			annotations = @Tool.Annotations(title = "Save a composite attribute", readOnlyHint = false, destructiveHint = true,
					idempotentHint = false, openWorldHint = false))
	@Transactional
	public String saveAttribute(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dimension") String dimension,
			@ToolArg(description = "The attribute's name: for a new one (unique in the dimension, not an OLAP attribute's name), or the one "
					+ "to change") String name,
			@ToolArg(description = "The pieces in order, as JSON: [{\"label\": \"Product\"}, {\"attribute\": \"Article number\", \"label\": "
					+ "\"Article\"}, {\"attribute\": \"Since\", \"dateInputFormat\": \"yyyy-MM-dd\", \"dateOutputFormat\": \"dd.MM.yyyy\"}]. "
					+ "attribute: an OLAP attribute of the dimension, left out for the element's name; label: the column header (multi-column); "
					+ "dateInputFormat/dateOutputFormat: show the value as a date in another form (Java SimpleDateFormat). Required for a new "
					+ "one; on a change it replaces all pieces.", required = false) String pieces,
			@ToolArg(name = "multi_column", description = "One column per piece (true) or one label (false, the default for a new one)",
					required = false) Boolean multiColumn,
			@ToolArg(description = "Between the pieces of a one-label attribute, at most 5 characters (default a space; \"\" for the default)",
					required = false) String delimiter,
			@ToolArg(description = "What it shows, for people and models; \"\" removes it", required = false) String description) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		ManagedDimension md = managedDimension(c, dimension);
		if (name == null || name.isBlank()) {
			throw new ToolCallException("Give the attribute's name.");
		}
		SyntheticAttributePayload p = new SyntheticAttributePayload();
		p.name = name.trim();
		p.description = description;
		p.multiColumn = multiColumn;
		p.delimiter = delimiter;
		if (pieces != null && !pieces.isBlank()) {
			try {
				p.pieces = JSON.readValue(pieces, new TypeReference<List<AttributePiecePayload>>() {
				});
			} catch (Exception e) {
				throw new ToolCallException("pieces is no valid JSON list of pieces: " + Errors.describe(e));
			}
		}
		ManagedAttribute existing = md.getSyntheticAttributes().stream().filter(a -> p.name.equals(a.getName())).findFirst().orElse(null);
		boolean created = existing == null;
		SyntheticAttributePayload saved;
		if (created) {
			if (p.pieces == null) {
				throw new ToolCallException("Dimension " + md.getName() + " has no composite attribute '" + p.name + "'"
						+ (md.getSyntheticAttributes().isEmpty() ? "" : " (it has: " + md.getSyntheticAttributes().stream().map(ManagedAttribute::getName)
								.collect(java.util.stream.Collectors.joining(", ")) + ")")
						+ "; a new one needs pieces.");
			}
			saved = (SyntheticAttributePayload) ToolSupport.call(() -> dimensions.createSyntheticAttribute(md.getId(), p)).getEntity();
		} else {
			saved = ToolSupport.call(() -> dimensions.updateSyntheticAttribute(md.getId(), existing.getId(), p));
		}
		ManagedAttribute ma = support.em().find(ManagedAttribute.class, saved.id);
		log.info("MCP: " + user.getUsername() + (created ? " created" : " changed") + " composite attribute " + saved.id + " " + saved.name
				+ " through an AI client");
		return (created ? "Created" : "Changed") + " the composite attribute " + saved.name + " (id " + saved.id + ") of dimension " + md.getName()
				+ (Boolean.TRUE.equals(saved.multiColumn) ? ", one column per piece" : ", one label") + ". A View shows it with \"attribute\": \""
				+ saved.name + "\" on the dimension's axis." + undoHint() + "\n" + attributeSample(c, md.getName(), ma);
	}

	/** The attribute's values for the first few base elements (and the top element), as the save's answer shows them. */
	private String attributeSample(Connection c, String dimension, ManagedAttribute ma) {
		try {
			IDimension dim = KjubMcpTools.dimension(KjubMcpTools.requireDatabase(c), dimension);
			dim.load();
			dim = ma.getDimension().visibleTo(support.kjubUser(), dim); // only elements the user may see
			SyntheticAttribute evaluable = CompositeAttributes.evaluable(ma, dim);
			List<IElement> sample = new ArrayList<>();
			IElement[] roots = dim.getRootElements();
			if (roots.length > 0) {
				sample.add(roots[0]);
			}
			for (IElement e : dim.getBasesElements()) {
				if (sample.size() >= 6) {
					break;
				}
				if (!sample.contains(e)) {
					sample.add(e);
				}
			}
			StringBuilder out = new StringBuilder("| Element | ").append(String.join(" | ", CompositeAttributes.columns(evaluable))).append(" |\n|");
			for (int i = 0; i <= CompositeAttributes.columns(evaluable).size(); i++) {
				out.append(" --- |");
			}
			out.append('\n');
			for (IElement e : sample) {
				out.append("| ").append(e.getName());
				CompositeAttributes.values(evaluable, e).forEach(v -> out.append(" | ").append(v.replace("|", "\\|")));
				out.append(" |\n");
			}
			return out.toString();
		} catch (Exception e) {
			return "(Its values could not be read: " + Errors.describe(e) + ")";
		}
	}

	@Tool(name = "repair_view", description = "Repairs a saved View whose layout no longer fits its cube: removes the dimensions the cube "
			+ "no longer has and the selected elements that no longer exist (get_view lists such dimensions; the View already runs without "
			+ "them, so what it shows stays the same, but its layout can't be saved as it is). Answers what was removed. undo_change takes "
			+ "it back. With dry_run it only lists what it would remove. Only when the user asked for it. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(
					title = "Repair a View's layout", readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String repairView(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The View's name or id") String view,
			@ToolArg(description = "The version get_view showed: refused when the View changed meanwhile", required = false) Integer version,
			@ToolArg(name = "dry_run", description = "true: only list what the repair would remove, change nothing", required = false) Boolean dryRun) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		View v = view(c, view);
		if (version != null && !version.equals(v.getVersion())) {
			throw new ToolCallException("View " + v.getName() + " was changed meanwhile: it has version " + v.getVersion() + ", not " + version
					+ ". Read it again with get_view.");
		}
		if (Boolean.TRUE.equals(dryRun)) {
			@SuppressWarnings("unchecked")
			List<String> would = (List<String>) ToolSupport.call(() -> views.listUnresolved(v.getId())).get("unresolved");
			return would.isEmpty() ? "View " + v.getName() + " needs no repair: its layout fits the cube (version " + v.getVersion() + ")."
					: "A repair of View " + v.getName() + " (version " + v.getVersion() + ") would remove:\n- " + String.join("\n- ", would);
		}
		@SuppressWarnings("unchecked")
		List<String> removed = (List<String>) ToolSupport.call(() -> views.removeUnresolved(v.getId())).get("removed");
		if (removed.isEmpty()) {
			return "View " + v.getName() + " needs no repair: its layout fits the cube (version " + v.getVersion() + ").";
		}
		log.info("MCP: " + user.getUsername() + " repaired View " + v.getId() + " " + v.getName() + " through an AI client: " + String.join("; ", removed));
		return "Repaired View " + v.getName() + " (now version " + v.getVersion() + ")." + undoHint() + " Removed:\n- " + String.join("\n- ", removed);
	}

	@Tool(name = "undo_change", description = "Takes back a change of yours to a View, dynamic element, composite attribute, dashboard or access "
			+ "restriction: a changed one gets its previous state, one you created is deleted (a dynamic element or attribute only when no View "
			+ "or other element uses it: undo those first), one you deleted is there again. Give the change id the save answered or "
			+ "list_changes shows (change); or what and id for your last change of that object through an AI client. What the user changed by "
			+ "hand in KJUB goes back only by its change id, when the user asks for exactly that. An object's changes go back newest first (a "
			+ "dashboard's Views and widgets belong to the dashboard). Changes are kept 30 days; refused when someone else changed it since. "
			+ "Only when the user asked for it; redo_change repeats it. Needs the role viewmanager or viewadmin.",
			annotations = @Tool.Annotations(title = "Undo a change", readOnlyHint = false, destructiveHint = true,
					idempotentHint = false, openWorldHint = false))
	// no transaction: the undo runs in its own
	public String undoChange(@ToolArg(name = "what", description = "view, dynamic_element, attribute or dashboard (with id; not needed with change)", required = false) String whatArg,
			@ToolArg(name = "id", description = "Its id (not needed with change)", required = false) Long idArg,
			@ToolArg(name = "change", description = "The change id the save answered, e.g. 12", required = false) Long changeId) {
		ColibriUser user = support.kjubWriter();
		if (changeId != null) {
			return changes.undo(user, UndoService.KJUB, changeId, null, null);
		}
		if (whatArg == null || whatArg.isBlank() || idArg == null) {
			throw new ToolCallException("Give change (the change id a save answered), or what and id.");
		}
		ObjectType type = kind(whatArg);
		return changes.undo(user, UndoService.KJUB, null, undo.lastOfAiClient(user.getUsername(), type, idArg, null, null, null), type.getLabel() + " " + idArg);
	}

	@Tool(name = "redo_change", description = "Repeats a change that was taken back, as long as the object was not changed again since. Only when "
			+ "the user asked for it. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "Redo a change", readOnlyHint = false,
					destructiveHint = true, idempotentHint = false, openWorldHint = false))
	public String redoChange(@ToolArg(name = "change", description = "The id of the change that was taken back") Long changeId) {
		return changes.redo(support.kjubWriter(), UndoService.KJUB, changeId);
	}

	@Tool(name = "list_changes", description = "The user's own changes in KJUB (Views, dashboards, dynamic elements, attributes, access restrictions), "
			+ "newest first: made through an AI client, in the web interface or through the REST API, with the change id undo_change takes and "
			+ "what stands in the way of an undo. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "List my changes",
					readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String listChanges(@ToolArg(description = "How many (default 20, at most 200)", required = false) Integer limit) {
		return changes.list(support.kjubWriter(), UndoService.KJUB, limit);
	}

	@Prompt(name = "build_view", title = "Build a View", description = "Builds a KJUB View for a question: finds the cube and the elements, "
			+ "adds dynamic elements where a set is needed, previews, and saves on the user's word.")
	PromptMessage buildView(@PromptArg(name = "question", description = "What the View shall show") String question,
			@PromptArg(name = "connection", description = "The connection (project/connection), if known", required = false) String connection) {
		return PromptMessage.withUserRole("""
				Build a KJUB View that shows: %s%s

				1. Find the cube: list_cubes, then describe_cube (dimensions, measures, time, the designers' guide, existing dynamic
				   elements). Look at similar Views (list_views, get_view) and copy what works there.
				2. Find the elements with find_elements; use the names exactly as they come back.
				3. Where the question needs a set (the last 12 months, the top 10, a group of elements, a formula), look for an
				   existing dynamic element first; else propose one and create it with save_dynamic_element only after the user
				   agreed: for this View only (view) unless the user wants it for every View. A View-only element needs the View
				   saved first.
				4. Draft the layout (rows, columns, filters) and run it with preview_view; check that the figures answer the question.
				5. Show the user the preview and the planned name and description; save with save_view only when they agree.
				   Who sees the View follows the project's settings; sharing is set in KJUB.
				6. If the user wants a change back, undo_change does it with the change id the save answered.
				""".formatted(question, connection == null || connection.isBlank() ? "" : "\nConnection: " + connection));
	}

	// --- helpers -----------------------------------------------------------

	/** Where a model finds the Views, for a name that is none. */
	static final String WHERE_VIEWS = "list_views lists the Views, list_dashboards those of dashboards (by id).";

	/** A standalone View of the connection the user may open, by id or name. */
	View view(Connection c, String ref) {
		return view(c, ref, false);
	}

	/**
	 * A saved View the caller may open, by id or name; with {@code dashboardViews} also a dashboard's View by its id (its
	 * names are generated, list_dashboards gives the ids), readable where its dashboard is. Writes take one since 2026-12-23
	 * (save_view, save_dynamic_element; plan dashboard-mcp.md): a dashboard View's change is recorded with its dashboard.
	 */
	View view(Connection c, String ref, boolean dashboardViews) {
		return ToolSupport.find(() -> support.lookup().view(c, ref, dashboardViews), dashboardViews ? WHERE_VIEWS : "list_views lists them.");
	}

	/** Refuses a layout naming a dynamic element that is neither {@code view}'s own nor a global one ({@link ViewLayouts#requireKnownDynamicElements}). */
	void requireKnownDynamicElements(ViewLayout layout, Connection c, View view) {
		ToolSupport.call(() -> {
			ViewLayouts.requireKnownDynamicElements(layout, c, view != null ? view.getId() : null);
			return null;
		});
	}

	@Tool(name = "list_dashboards", description = "Lists the dashboards of a connection that you may open in KJUB, each with its Views: their "
			+ "ids (get_view, run_view and preview_view take them), cube and a short layout (rows, columns, filters). A dashboard's Views "
			+ "often have dynamic elements of their own (\u00b7name): get_view shows them, and preview_view uses them with that View's id "
			+ "as view. get_dashboard shows one with its widgets, check_dashboard what it shows; save_dashboard, add_dashboard_view, "
			+ "save_widget, arrange_dashboard, remove_from_dashboard and set_dashboard_filters change it.", annotations = @Tool.Annotations(title = "List dashboards", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String listDashboards(@ToolArg(description = "The connection (project/connection)") String connection) {
		Connection c = support.connection(connection);
		List<Dashboard> dashboards = ToolSupport.call(() -> support.lookup().dashboards(c).stream().filter(d -> !Boolean.FALSE.equals(d.getActive())).toList());
		if (dashboards.isEmpty()) {
			return "No dashboard of " + McpSupport.qualifiedName(c) + " you may open.";
		}
		StringBuilder out = new StringBuilder();
		for (Dashboard d : dashboards) {
			out.append("## ").append(d.getName()).append(" (id ").append(d.getId()).append(")\n");
			if (d.getDescription() != null && !d.getDescription().isBlank()) {
				out.append(d.getDescription().trim().replaceAll("\\s+", " ")).append('\n');
			}
			for (DashboardView v : d.getViews().stream().sorted(Comparator.comparing(DashboardView::getId)).toList()) {
				if (v.getType() == null || v.getType().isBlank()) {
					continue; // a filter widget: no cube of its own
				}
				out.append("- View id ").append(v.getId()).append(", cube ").append(v.getType());
				long own = v.getDynamicElements().size();
				if (own > 0) {
					out.append(", ").append(own).append(" dynamic element").append(own == 1 ? "" : "s").append(" of its own");
				}
				String shape = shortLayout(OlapDtoMapper.view(v).layout);
				out.append(shape.isEmpty() ? "" : ": " + shape).append('\n');
			}
		}
		return out.toString();
	}

	/** Rows and columns with their first elements, and the filters' active elements, in one line. */
	static String shortLayout(ViewLayout layout) {
		if (layout == null) {
			return "";
		}
		List<String> parts = new ArrayList<>();
		for (var axis : List.of(Map.entry("rows", nullSafe(layout.rows)), Map.entry("columns", nullSafe(layout.columns)))) {
			List<String> dims = new ArrayList<>();
			for (AxisDimension ad : axis.getValue()) {
				List<String> names = ad.selectedElements == null ? List.of()
						: ad.selectedElements.stream().filter(se -> se != null && se.path != null && !se.path.isEmpty())
								.map(se -> se.path.get(se.path.size() - 1)).toList();
				dims.add(ad.dimension + (names.isEmpty() ? "" : " (" + String.join(", ", names.subList(0, Math.min(names.size(), 6)))
						+ (names.size() > 6 ? ", … " + names.size() : "") + ")"));
			}
			if (!dims.isEmpty()) {
				parts.add(axis.getKey() + " " + String.join(" × ", dims));
			}
		}
		List<String> filters = new ArrayList<>();
		for (AxisDimension ad : nullSafe(layout.filters)) {
			if (ad.selectedElements != null) {
				ad.selectedElements.stream().filter(se -> se != null && Boolean.TRUE.equals(se.active) && se.path != null && !se.path.isEmpty())
						.findFirst().ifPresent(se -> filters.add(ad.dimension + " = " + se.path.get(se.path.size() - 1)));
			}
		}
		if (!filters.isEmpty()) {
			parts.add("filters " + String.join(", ", filters));
		}
		return String.join("; ", parts);
	}

	private static List<AxisDimension> nullSafe(List<AxisDimension> axis) {
		return axis == null ? List.of() : axis.stream().filter(Objects::nonNull).toList();
	}

	/** The managed dimension of the connection (created if the dimension has none yet, as KJUB does when it is first opened). */
	private ManagedDimension managedDimension(Connection c, String name) {
		ManagedDimension md = c.getDimensionByName(name, true);
		if (md == null) {
			KjubMcpTools.dimension(KjubMcpTools.requireDatabase(c), name); // throws with the closest names
			throw new ToolCallException("No dimension '" + name + "' in " + McpSupport.qualifiedName(c));
		}
		if (md.getId() == null) {
			support.em().persist(md);
			c.getDimensions().add(md);
		}
		return md;
	}

	/** Adds the cube's dimensions the layout leaves out as filters at their top; their names. */
	static List<String> complete(ViewLayout l, ICube k) {
		Set<String> placed = new HashSet<>();
		for (AxisDimension ad : ViewLayouts.dimensions(l)) {
			if (ad != null && ad.dimension != null) {
				placed.add(ad.dimension);
			}
		}
		List<String> added = new ArrayList<>();
		for (IDimension d : k.getDimensions()) {
			if (!placed.contains(d.getName())) {
				if (l.filters == null) {
					l.filters = new ArrayList<>();
				}
				AxisDimension ad = new AxisDimension();
				ad.dimension = d.getName();
				l.filters.add(ad);
				added.add(d.getName());
			}
		}
		return added;
	}

	/** The layout in words, for get_view. */
	static String outline(ViewLayout l) {
		if (l == null) {
			return "(no layout yet)\n";
		}
		StringBuilder out = new StringBuilder();
		axis(out, "Rows", l.rows);
		axis(out, "Columns", l.columns);
		axis(out, "Filters", l.filters);
		axis(out, "Unused", l.unused);
		if (l.sort != null) {
			out.append("Sort: by ").append(l.sort.by);
			if (l.sort.tuple != null) {
				out.append(' ').append(l.sort.tuple);
			}
			if (l.sort.dimension != null) {
				out.append(" ").append(l.sort.dimension);
			}
			out.append(Boolean.TRUE.equals(l.sort.descending) ? ", descending" : ", ascending").append('\n');
		}
		return out.toString();
	}

	private static void axis(StringBuilder out, String label, List<AxisDimension> axis) {
		if (axis == null || axis.isEmpty()) {
			return;
		}
		out.append(label).append(":\n");
		for (AxisDimension ad : axis) {
			out.append("- ").append(ad.dimension);
			if (ad.attribute != null) {
				out.append(" (shown as ").append(ad.attribute).append(')');
			}
			out.append(": ");
			if (ad.selectedElements == null || ad.selectedElements.isEmpty()) {
				out.append("its top elements");
			} else {
				List<String> names = new ArrayList<>();
				for (SelectedElement se : ad.selectedElements) {
					String n = se.path == null || se.path.isEmpty() ? "?" : se.path.get(se.path.size() - 1);
					List<String> marks = new ArrayList<>();
					if (Boolean.TRUE.equals(se.open)) {
						marks.add("expanded");
					}
					if (Boolean.TRUE.equals(se.active)) {
						marks.add("filtered on");
					}
					names.add(n + (marks.isEmpty() ? "" : " (" + String.join(", ", marks) + ")"));
				}
				out.append(names.size() > 40 ? String.join(", ", names.subList(0, 40)) + " … (" + names.size() + " in all)" : String.join(", ", names));
			}
			out.append('\n');
		}
	}

	/** The elements a saved dynamic element contains, or why they are only known when read. */
	private String members(DynamicElement de, Connection c) {
		if (de.getType() == DynamicType.RANKING) {
			return "Its members come from the data when a View reads it: preview_view shows them.";
		}
		try {
			IDimension dim = de.getDimension().visibleTo(support.kjubUser(), KjubMcpTools.requireDatabase(c).getDimensionByName(de.getDimension().getName()));
			ITreeManager tree = de.getTree(dim, new AtomicLong(Integer.MIN_VALUE / 2));
			List<String> names = new ArrayList<>();
			int count = 0;
			for (ITreeElement root : tree.getRootElements()) {
				for (ITreeElement child : root.getChildCount() > 0 ? root.getChildren() : new ITreeElement[] { root }) {
					count++;
					if (names.size() < MEMBERS_SHOWN) {
						names.add(child.getName());
					}
				}
			}
			if (count == 0) {
				return "It contains no element (check its rules or span).";
			}
			return "It contains " + count + " element" + (count == 1 ? "" : "s") + ": " + String.join(", ", names) + (count > names.size() ? ", …" : "") + ".";
		} catch (Exception e) {
			return "Its elements could not be listed (" + Errors.describe(e) + "); preview_view shows them.";
		}
	}

	/** Whether the layout argument is missing: null, or a blank string. */
	static boolean blank(Object layout) {
		return layout == null || layout instanceof String s && s.isBlank();
	}

	/** The layout argument: a JSON object (as clients send an argument typed as one) or the same JSON as a string. */
	static ViewLayout layout(Object layout) {
		if (blank(layout)) {
			throw new ToolCallException("Give the layout (see the argument's description).");
		}
		try {
			ViewLayout l = layout instanceof String s ? JSON.readValue(s, ViewLayout.class) : JSON.convertValue(layout, ViewLayout.class);
			if (l == null) {
				throw new ToolCallException("The layout is empty.");
			}
			return l;
		} catch (ToolCallException e) {
			throw e;
		} catch (Exception e) {
			throw new ToolCallException("The layout is no valid JSON of the layout's form: " + Errors.describe(e));
		}
	}

	private static ZeroSupMode zeroSupMode(String value) {
		return value == null || value.isBlank() ? ZeroSupMode.NONE : enumValue(ZeroSupMode.class, value, "zero_suppression");
	}

	private static <E extends Enum<E>> E enumValue(Class<E> type, String value, String arg) {
		for (E e : type.getEnumConstants()) {
			if (e.name().equalsIgnoreCase(value.trim())) {
				return e;
			}
		}
		throw new ToolCallException(arg + " '" + value + "' is none of " + Arrays.stream(type.getEnumConstants()).map(Enum::name).toList());
	}

	static String json(Object o) {
		try {
			return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(o);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	static <T> T parse(String json, Class<T> type) {
		try {
			return JSON.readValue(json, type);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static ObjectType kind(String what) {
		return switch (what == null ? "" : what.trim().toLowerCase().replace(' ', '_')) {
			case "view" -> ObjectType.VIEW;
			case "dynamic_element", "element" -> ObjectType.DYNAMIC_ELEMENT;
			case "attribute", "composite_attribute" -> ObjectType.ATTRIBUTE;
			case "dashboard" -> ObjectType.DASHBOARD;
			default -> throw new ToolCallException("what: view, dynamic_element, attribute or dashboard");
		};
	}

	/** The save's answer on undo. */
	static String undoHint() {
		return ChangeTools.hint("undo_change");
	}
}

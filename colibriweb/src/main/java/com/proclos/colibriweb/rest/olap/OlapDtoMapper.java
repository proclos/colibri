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

import java.util.List;
import com.proclos.colibriweb.tags.Tags;
import static com.proclos.colibriweb.rest.olap.OlapRestSupport.idOf;

import java.util.ArrayList;
import java.util.Comparator;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.rest.olap.dto.CellFormatPayloads.CellFormatPayload;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.DynamicElementPayload;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.ElementFilterPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.AttributePiecePayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.ConnectionPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.DimensionPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.ProjectPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.SyntheticAttributePayload;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewPayload;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewSummary;
import com.proclos.etl.core.util.XMLUtil;

import org.jdom2.Element;

import jakarta.ws.rs.core.Response.Status;

/** Entity -> DTO mapping for the OLAP REST API. Read-only: never touches the OLAP server. */
public final class OlapDtoMapper {

    private OlapDtoMapper() {
    }

    static ProjectPayload project(Project p, boolean detail, OlapRestSupport support) {
        ProjectPayload r = new ProjectPayload();
        r.id = p.getId();
        r.version = p.getVersion();
        r.name = p.getName();
        r.tags = tags(p.getTags());
        r.description = p.getDescription();
        r.active = p.getActive();
        r.olapConnectionCount = p.getConnectionQuantity();
        r.viewCount = p.getViewQuantity();
        if (detail) {
            r.viewerGroups = p.getViewerGroups().stream().map(g -> g.getName()).sorted().toList();
            r.connections = support.readable(p.getOlapConnections()).stream().map(c -> connection(c, false)).toList();
            r.views = support.readable(p.getViews()).stream().sorted(Comparator.comparing(View::getName, Comparator.nullsLast(String::compareTo)))
                    .map(v -> (ViewSummary) viewSummary(v, new ViewSummary())).toList();
        }
        return r;
    }

    static ConnectionPayload connection(Connection c, boolean detail) {
        ConnectionPayload r = new ConnectionPayload();
        r.id = c.getId();
        r.projectId = idOf(c.getProject());
        r.projectName = c.getProject() != null ? c.getProject().getName() : null;
        r.name = c.getName();
        r.description = c.getDescription();
        r.database = c.getDatabaseName();
        r.active = c.getActive();
        if (detail) {
            r.dimensions = c.getDimensions().stream().sorted(Comparator.comparing(ManagedDimension::getName, Comparator.nullsLast(String::compareTo)))
                    .map(OlapDtoMapper::dimension).toList();
        }
        return r;
    }

    static DimensionPayload dimension(ManagedDimension d) {
        DimensionPayload r = new DimensionPayload();
        r.id = d.getId();
        r.connectionId = idOf(d.getConnection());
        r.name = d.getName();
        r.friendlyName = d.getFriendlyName();
        r.description = d.getDescription();
        r.sortOrder = d.getSortOrder();
        r.active = d.getActive();
        r.immutable = d.isImmutable();
        r.globalDynamicElementCount = d.getGlobalDynamicElements().size();
        r.syntheticAttributeCount = d.getSyntheticAttributes().size();
        return r;
    }

    /** An object's tags as a list, null (left out of the response) for none. */
    static List<String> tags(String stored) {
        List<String> tags = Tags.parse(stored);
        return tags.isEmpty() ? null : tags;
    }

    /** The text to store for the tags of a request; a word that cannot be a tag is refused. */
    static String storedTags(List<String> tags) {
        for (String tag : tags) {
            String invalid = Tags.invalid(tag);
            if (invalid != null) {
                throw OlapApiException.badRequest("Tag \"" + tag + "\": " + invalid);
            }
        }
        return Tags.format(Tags.parse(String.join(",", tags)));
    }

    public static SyntheticAttributePayload syntheticAttribute(ManagedAttribute a) {
        SyntheticAttributePayload r = new SyntheticAttributePayload();
        r.id = a.getId();
        r.dimensionId = idOf(a.getDimension());
        r.name = a.getName();
        r.tags = tags(a.getTags());
        r.description = a.getDescription();
        r.sortOrder = a.getSortOrder();
        r.active = a.getActive();
        r.multiColumn = a.getMultiColumn();
        r.delimiter = a.getDelimiter();
        r.pieces = attributePieces(a.getXml());
        return r;
    }

    /** The pieces of an attribute's stored content XML, read directly (the entity's value list asks the OLAP server). */
    static List<AttributePiecePayload> attributePieces(String xml) {
        List<AttributePiecePayload> pieces = new ArrayList<>();
        if (xml == null || xml.isBlank()) {
            return pieces;
        }
        try {
            for (Element item : XMLUtil.stringTojdom(xml).getChildren("item")) {
                AttributePiecePayload p = new AttributePiecePayload();
                p.attribute = item.getTextTrim().isEmpty() ? null : item.getTextTrim();
                p.label = item.getAttributeValue("label");
                p.dateInputFormat = item.getAttributeValue("dateInputFormat");
                p.dateOutputFormat = item.getAttributeValue("dateOutputFormat");
                pieces.add(p);
            }
        } catch (Exception e) {
            return null; // unreadable content: left out rather than shown as empty
        }
        return pieces;
    }

    static CellFormatPayload cellFormat(CellFormat f, boolean builtIn) {
        CellFormatPayload r = new CellFormatPayload();
        r.id = f.getId();
        r.pattern = f.getRawPattern();
        r.label = f.getLabel();
        r.preview = f.getLabel(LocaleUtil.getInstance().getLocale());
        r.groupingUsed = f.getGroupingUsed();
        r.percentUsed = f.getPercentUsed();
        r.currencyUsed = f.getCurrencyUsed();
        r.minimumIntegerDigits = f.getMinimumIntegerDigits();
        r.minimumFractionDigits = f.getMinimumFractionDigits();
        r.maximumFractionDigits = f.getMaximumFractionDigits();
        r.builtIn = builtIn;
        return r;
    }

    public static DynamicElementPayload dynamicElement(DynamicElement de) {
        DynamicElementPayload r = new DynamicElementPayload();
        r.id = de.getId();
        r.version = de.getVersion();
        r.dimensionId = idOf(de.getDimension());
        r.dimensionName = de.getDimension() != null ? de.getDimension().getName() : null;
        r.viewId = idOf(de.getView());
        r.name = de.getName();
        r.tags = tags(de.getTags());
        r.description = de.getDescription();
        r.type = de.getType();
        r.operation = de.getOperation();
        r.expansion = de.getExpansion();
        r.visible = de.getVisible();
        r.levelOpen = de.getLevelOpen();
        r.orderProperty = de.getOrderProperty();
        r.orderMode = de.getOrderMode();
        r.calcConsolidates = de.getCalcConsolidates();
        r.showSingleRoot = de.getShowSingleRoot();
        r.active = de.getActive();
        r.script = de.getScript();
        r.treeName = de.getTreeName();
        r.filters = new ArrayList<>();
        for (ElementAccess ea : de.getElementFilters()) {
            r.filters.add(filter(ea));
        }
        return r;
    }

    static ElementFilterPayload filter(ElementAccess ea) {
        ElementFilterPayload r = new ElementFilterPayload();
        r.id = ea.getId();
        r.sortOrder = ea.getSortOrder();
        r.accept = ea.getAccept();
        r.operator = ea.getOperator();
        r.mode = ea.getMode();
        r.value = ea.getValue();
        r.attribute = ea.getAttribute();
        r.ignoreCase = ea.getIgnoreCase();
        r.weight = ea.getWeight();
        r.block = ea.getBlock() != 0 ? ea.getBlock() : null;
        r.active = ea.getActive();
        return r;
    }

    static <T extends ViewSummary> T viewSummary(View v, T r) {
        r.id = v.getId();
        r.version = v.getVersion();
        r.projectId = idOf(v.getProject());
        r.connectionId = idOf(v.getConnection());
        r.name = v.getName();
        r.tags = tags(v.getTags());
        r.cube = v.getType();
        r.rows = v.getRows();
        r.columns = v.getColumns();
        r.active = v.getActive();
        r.kind = kind(v);
        if (v instanceof DashboardView dv) {
            r.dashboardId = idOf(dv.getDashboard());
        }
        return r;
    }

    /** A view's kind as the API names it: view, dashboard (a dashboard's chart view) or dashboardFilter. */
    static String kind(View v) {
        if (v instanceof DashboardView dv) {
            return DashboardView.DashboardViewType.FILTER.equals(dv.getViewType()) ? "dashboardFilter" : "dashboard";
        }
        return "view";
    }

    public static ViewPayload view(View v) {
        ViewPayload r = viewSummary(v, new ViewPayload());
        r.title = v.getTitle();
        r.description = v.getDescription();
        r.numberFormat = v.getNumberFormat();
        r.language = v.getLanguage();
        r.zeroSupMode = v.getZeroSupMode();
        r.maxRows = v.getMaxRows();
        r.appendRowSum = v.getAppendRowSum();
        r.breakLines = v.getBreakLines();
        r.drillthroughEnabled = v.getDrillthroughEnabled();
        String xml = v.getComponentXML();
        if (xml != null && !xml.isBlank()) {
            try {
                r.layout = ViewLayoutCodec.fromXml(XMLUtil.stringTojdom(xml));
            } catch (Exception e) {
                throw new OlapApiException(Status.INTERNAL_SERVER_ERROR, "View " + v.getId() + " has unreadable layout XML: " + e.getMessage(), e);
            }
        }
        return r;
    }
}

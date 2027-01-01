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

package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.editors.olap.ViewLoadResult;
import com.proclos.colibriweb.editors.olap.ViewLoader;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etlcomponents.extract.ViewProcessor;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.rest.ApiLimits;
import com.proclos.joc.ICube;
import com.proclos.joc.ReadControl;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Runs a view definition (the view XML of {@code ViewLoader}, saved or ad hoc) headless and returns its grid:
 * the same path the JSF view editor uses ({@code LayoutDetail.calculateOlapData}) -- ViewLoader, OlapUtil and
 * its post-processor (sort, row limit) -- so figures can't differ between the UI and its callers. The user's
 * portal role (set on the user before calling) drives the dimension restrictions inside
 * {@code ManagedDimension.getDynamicDimension} and demo randomization, like on the portal pages.
 */
@ApplicationScoped
public class OlapQueryService {

    /** Rows a single query may return at most, whatever the view or the caller asks for. */

    /**
     * {@code maxRows}: the page size (0: the API cap), {@code offset}: the data rows skipped before the page (paging a read
     * larger than the cap; the rows before it are still computed, so a later page costs more than the first).
     */
    public record Settings(CellFormat format, Locale locale, ZeroSupMode zeroSupMode, int maxRows, int offset) {

        public Settings(CellFormat format, Locale locale, ZeroSupMode zeroSupMode, int maxRows) {
            this(format, locale, zeroSupMode, maxRows, 0);
        }
    }

    /** A member of a row: the element (or synthetic element) and how the view displays it. */
    public record Member(String dimension, String name, String label, Long id, int level, boolean leaf) {
    }

    public record Cell(Double value, String formatted) {
    }

    public record Row(List<Member> members, List<Cell> cells) {
    }

    /** One data column: its header per column dimension (as displayed). */
    public record Column(List<String> headers) {
    }

    public record Result(List<String> rowDimensions, List<String> rowHeaders, List<String> columnDimensions, List<Column> columns, List<Row> rows,
            boolean truncated) {

        /**
         * The column headers with the blanks of merged header cells filled: as displayed, an outer header is empty right of
         * its first column (["Rechnung","Brutto"], ["","Anzahl"]); filled, each column names its whole tuple
         * (["Rechnung","Anzahl"]).
         */
        public List<List<String>> filledColumnHeaders() {
            List<List<String>> out = new ArrayList<>();
            List<String> previous = List.of();
            for (Column column : columns) {
                List<String> headers = new ArrayList<>(column.headers());
                for (int h = 0; h < headers.size(); h++) {
                    if ((headers.get(h) == null || headers.get(h).isBlank()) && h < previous.size()) {
                        headers.set(h, previous.get(h));
                    }
                }
                out.add(headers);
                previous = headers;
            }
            return out;
        }

        /**
         * The rows with the labels of repeated row members filled: as displayed, an outer member is shown on its first row
         * only, the rows below it have an empty label for the same element; filled, every row names it.
         */
        public List<Row> filledRows() {
            List<Row> out = new ArrayList<>();
            List<Member> previous = List.of();
            for (Row row : rows) {
                List<Member> members = fill(row.members(), previous);
                out.add(new Row(members, row.cells()));
                previous = members;
            }
            return out;
        }
    }

    /**
     * Runs the view. {@code filters} overrides filter (and unused) dimensions by element name, or with
     * {@code *[dd.MM.yyyy-dd.MM.yyyy]} (time span) / {@code *[a|b|c]} (sum of elements) as in the view extract.
     * {@code readControl}: time limit and cancel of the cell reads ({@link ApiReads}); a stopped read throws
     * {@link com.proclos.joc.OlapReadCancelledException}.
     */
    public Result run(Connection connection, ICube cube, Element viewXml, Long viewId, ColibriUser user, IPortalRole portalRole, Map<String, String> filters,
            Settings settings, ReadControl readControl) throws ComponentRuntimeException {
        // ViewLoader builds the dimensions in parallel on the IO pool, and those threads walk the managed dimensions'
        // lazy relations; loading them there concurrently breaks the shared session (ConcurrentModificationException).
        // Load them here first, as the JSF editor has them by the time it loads a view.
        connection.initialize(2);
        String refused = PortalCubeGuard.refusal(cube, portalRole); // a restricted portal group: only cubes a dimension restricts
        if (refused != null) {
            throw new ComponentRuntimeException(refused);
        }
        ViewLoader loader = new ViewLoader(connection, cube.getDimensions(), user, portalRole, viewId, true);
        ViewLoadResult view = loader.load(viewXml, new DynamicElementCache());
        List<DynamicDimension> allFilters = new ArrayList<>(view.filterDimensions);
        allFilters.addAll(view.passiveDimensions);
        if (filters != null) {
            for (Map.Entry<String, String> override : filters.entrySet()) {
                DynamicDimension target = allFilters.stream().filter(d -> d.getName().equals(override.getKey())).findFirst()
                        .orElseThrow(() -> new ComponentRuntimeException("Dimension " + override.getKey() + " is not a filter dimension of this view"));
                ViewProcessor.applyOverrides(target, override.getValue());
            }
        }
        if (view.columnDimensions.isEmpty() || view.rowDimensions.isEmpty()) {
            throw new ComponentRuntimeException("The view needs at least one row and one column dimension");
        }
        OlapUtil util = new OlapUtil(cube, allFilters, view.columnDimensions, view.rowDimensions, settings.format(), settings.locale(), settings.zeroSupMode());
        if (portalRole != null) {
            util.setRandomize(Boolean.TRUE.equals(portalRole.getDemo())); // demo roles see randomized figures, as in the portal
        }
        util.resetLimits();
        int maxRows = settings.maxRows() > 0 ? Math.min(settings.maxRows(), ApiLimits.viewRows()) : ApiLimits.viewRows();
        int offset = Math.max(0, settings.offset());
        if (view.sortColumn == null) {
            // unsorted, the answer is the rows offset .. offset + maxRows: the rest is not laid out, filled or formatted (one
            // more, so `truncated` still tells whether there were more)
            util.MAXROWS = (int) Math.min(Integer.MAX_VALUE, (long) offset + maxRows + 1);
        }
        util.setReadControl(readControl);
        List<OlapDataRow> data = util.getData();
        OlapDataUtil post = util.getPostProcessor();
        if (post != null && !data.isEmpty()) { // like LayoutDetail: the post-processor fails on an empty result
            Map<String, Boolean> sortMap = new LinkedHashMap<>();
            if (view.sortColumn != null) {
                sortMap.put(view.sortColumn.toString(), Boolean.TRUE.equals(view.reverseOrder));
            }
            post.setSortMap(sortMap);
            data = post.getData();
        }
        int rowHeaderColumns = (int) util.getDataHeader().values().stream().filter(h -> h.getRole() == HeaderColumn.ColumnRole.ROW).count();
        return toResult(view, data, rowHeaderColumns, maxRows, offset);
    }

    /**
     * The post-processed rows: one header row per column dimension first (the last also carries the row header
     * labels), then the data rows -- row header columns first, then the cells. Rows build their display data lazily
     * ({@code initFromInfo}; the post-processor resets it).
     */
    private static Result toResult(ViewLoadResult view, List<OlapDataRow> data, int rowHeaderColumns, int maxRows, int skip) {
        List<String> rowDimensions = view.rowDimensions.stream().map(DynamicDimension::getName).toList();
        List<String> columnDimensions = view.columnDimensions.stream().map(DynamicDimension::getName).toList();
        int headerRows = Math.min(view.columnDimensions.size(), data.size());
        data.forEach(OlapDataRow::initFromInfo);
        int width = data.isEmpty() ? rowHeaderColumns : data.get(0).getData().length;
        List<String> rowHeaders = new ArrayList<>();
        for (int i = 0; i < rowHeaderColumns; i++) {
            String label = headerRows > 0 ? data.get(headerRows - 1).getData()[i] : null;
            rowHeaders.add(label == null || label.isBlank() ? (i < rowDimensions.size() ? rowDimensions.get(i) : "") : label);
        }
        List<Column> columns = new ArrayList<>();
        for (int i = rowHeaderColumns; i < width; i++) {
            List<String> headers = new ArrayList<>();
            for (int h = 0; h < headerRows; h++) {
                headers.add(data.get(h).getData()[i]);
            }
            columns.add(new Column(headers));
        }
        // the skipped rows only for their members: a page's first row leaves an outer member blank where the view showed it
        // on a row before the page; filled from those rows, the page names it as one read of all rows does
        List<Member> before = List.of();
        for (int r = headerRows; r < headerRows + skip && r < data.size(); r++) {
            before = fill(members(data.get(r), rowHeaderColumns), before);
        }
        List<Row> rows = new ArrayList<>();
        boolean truncated = false;
        for (int r = headerRows + skip; r < data.size(); r++) {
            if (rows.size() >= maxRows) {
                truncated = true;
                break;
            }
            OlapDataRow row = data.get(r);
            String[] display = row.getData();
            List<Member> members = members(row, rowHeaderColumns);
            if (rows.isEmpty() && !before.isEmpty()) {
                members = fill(members, before);
            }
            List<Cell> cells = new ArrayList<>();
            int offset = row.getRawDataOffset();
            for (int i = rowHeaderColumns; i < display.length; i++) {
                cells.add(new Cell(row.getRawValue(i - offset), display[i]));
            }
            rows.add(new Row(members, cells));
        }
        return new Result(rowDimensions, rowHeaders, columnDimensions, columns, rows, truncated);
    }

    private static List<Member> members(OlapDataRow row, int rowHeaderColumns) {
        String[] display = row.getData();
        List<Member> members = new ArrayList<>();
        for (int i = 0; i < rowHeaderColumns && i < display.length; i++) {
            ElementInfo info = row.getElementInfo(i);
            String label = display[i];
            if (info == null || info.getElement() == null) {
                members.add(new Member(null, label, label, null, 0, true));
            } else {
                DynamicDimension dim = info.getDimWrapper();
                members.add(new Member(dim != null ? dim.getName() : null, info.getElement().getName(), label, info.getPaloId(),
                        info.getLevel() != null ? info.getLevel() : 0, info.isLeaf()));
            }
        }
        return members;
    }

    /** The members with the blank labels of an element the row above names filled from it (filledRows, a page's first row). */
    static List<Member> fill(List<Member> members, List<Member> above) {
        List<Member> out = new ArrayList<>(members);
        for (int i = 0; i < out.size() && i < above.size(); i++) {
            Member m = out.get(i);
            Member a = above.get(i);
            if ((m.label() == null || m.label().isBlank()) && m.name() != null && m.name().equals(a.name())
                    && java.util.Objects.equals(m.dimension(), a.dimension())) {
                out.set(i, new Member(m.dimension(), m.name(), a.label(), m.id(), m.level(), m.leaf()));
            }
        }
        return out;
    }
}

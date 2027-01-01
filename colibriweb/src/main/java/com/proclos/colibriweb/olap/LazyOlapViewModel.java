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
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.json.JSONObject;
import org.primefaces.PrimeFaces;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.LazyDataModel;
import org.primefaces.model.SortMeta;

import com.proclos.colibriweb.editors.olap.LayoutDetail;
import com.proclos.colibriweb.entity.olap.RowSumMode;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;
import com.proclos.colibriweb.modules.ResultController;

import jakarta.faces.context.FacesContext;

public class LazyOlapViewModel extends LazyDataModel<OlapDataRow> {

    public static class PivotHeaderCell {
        private final OlapDataRow headerRow;
        private final HeaderColumn dataHeader;
        private final int columnIndex;
        private final int colspan;
        private final int rowspan;
        private final int width;

        public PivotHeaderCell(OlapDataRow headerRow, HeaderColumn dataHeader, int columnIndex, int colspan, int rowspan, int width) {
            this.headerRow = headerRow;
            this.dataHeader = dataHeader;
            this.columnIndex = columnIndex;
            this.colspan = colspan;
            this.rowspan = rowspan;
            this.width = width;
        }

        public OlapDataRow getHeaderRow() {
            return headerRow;
        }

        public HeaderColumn getDataHeader() {
            return dataHeader;
        }

        public int getColumnIndex() {
            return columnIndex;
        }

        public int getColspan() {
            return colspan;
        }

        public int getRowspan() {
            return rowspan;
        }

        public int getWidth() {
            return width;
        }
    }

    private LayoutDetail<?> dataProvider;
    private final Integer initialBlockSize = ResultController.DEFAULT_MAX_RESULTS;
    private Integer blockSize = initialBlockSize;
    private List<OlapDataRow> selectedRows = new ArrayList<>();
    /**
     * A selection table's selection by element, in the order selected: what the dashboard filters by, kept across the
     * table's recalculations (expanding, collapsing, sorting make new rows). It also holds elements a collapse hid; the
     * visible ones are {@link #selectedRows}. Key: the element's path.
     */
    private final LinkedHashMap<String, SelectedElement> selectedElements = new LinkedHashMap<>();

    /** A selected element of a selection table: path (from the root), name and the row dimension it belongs to. */
    public record SelectedElement(String[] path, String name, DynamicDimension dimension) {
        public String key() {
            return String.join("\u001f", path); // unit separator: not in element names
        }

        boolean isAncestorOf(SelectedElement other) {
            return path.length < other.path.length && Arrays.equals(path, Arrays.copyOf(other.path, path.length));
        }
    }
    private String filter;

    public LazyOlapViewModel(LayoutDetail<?> dataProvider) {
        this.dataProvider = dataProvider;
    }

    protected int getPivotHeaderRowCount() {
        return dataProvider.getColumns().size();
    }

    /**
     * A recalculation (a dashboard filter changed) makes a new post-processor without the search: the search still shown in the
     * box is put on it again. Without this the rows weren't searched until the text changed (typing the same text again did nothing).
     */
    private void carrySearchOver() {
        if (StringUtils.isAllBlank(filter) || dataProvider.getOlapData() == null || dataProvider.getUtil() == null) {
            return;
        }
        OlapDataUtil post = dataProvider.getUtil().getPostProcessor();
        if (post != null && !Objects.equals(filter, post.getFilter())) {
            post.setFilter(filter);
            dataProvider.refreshData();
        }
    }

    @Override
    public int count(Map<String, FilterMeta> filterBy) {
        carrySearchOver();
        if (dataProvider.getOlapData() == null) {
            return 0;
        }
        return Math.max(0, dataProvider.getOlapData().size() - getPivotHeaderRowCount());
    }

    @Override
    public List<OlapDataRow> load(int first, int pageSize, Map<String, SortMeta> sortBy, Map<String, FilterMeta> filterBy) {
        dataProvider.getOlapData(); // ensure calculation
        carrySearchOver();
        List<OlapDataRow> all = dataProvider.getOlapData();
        if (all != null) {
            int headerRows = getPivotHeaderRowCount();
            int start = Math.min(first + headerRows, all.size());
            int end = Math.min(start + pageSize, all.size());
            List<OlapDataRow> data = all.subList(start, end);
            data.forEach(d -> d.initFromInfo());
            syncFooterSumRow();
            return data;
        }
        return new ArrayList<OlapDataRow>();
    }

    public List<OlapDataRow> getPivotHeaderRows() {
        List<OlapDataRow> all = dataProvider.getOlapData();
        if (all == null || all.isEmpty()) {
            return new ArrayList<>();
        }
        int headerRows = Math.min(getPivotHeaderRowCount(), all.size());
        List<OlapDataRow> rows = new ArrayList<>(all.subList(0, headerRows));
        OlapDataRow sumRow = getColumnHeaderSumRow();
        if (sumRow != null) {
            rows.add(sumRow);
        }
        rows.forEach(r -> r.initFromInfo());
        return rows;
    }

    private OlapDataRow getSumRow() {
        if (dataProvider.getUtil() == null || dataProvider.getUtil().getPostProcessor() == null) {
            return null;
        }
        List<OlapDataRow> olapData = dataProvider.getOlapData();
        if (olapData == null || olapData.isEmpty()) {
            return null;
        }
        OlapDataRow sumRow = dataProvider.getUtil().getPostProcessor().getSumRow(olapData);
        return sumRow;
    }

    public OlapDataRow getColumnFooterSumRow() {
        if (dataProvider.getView() == null || dataProvider.getView().getAppendRowSum() != RowSumMode.BOTTOM) {
            return null;
        }
        OlapDataRow sumRow = getSumRow();
        return sumRow;
    }

    public void syncFooterSumRow() {
        if (dataProvider.getView() == null || dataProvider.getView().getAppendRowSum() != RowSumMode.BOTTOM) {
            return;
        }
        // check for rum sum footer resync
        if (getColumnFooterSumRow() != null) {
            String widgetName = getName();
            PrimeFaces.current().executeScript("syncDedicatedDynamicFooter('" + widgetName + "');");
        }
    }

    protected boolean sameHeaderBranch(ElementInfo left, ElementInfo right) {
        if (left == null || right == null) {
            return false;
        }
        return Objects.equals(left.getPath(), right.getPath()) && Objects.equals(left.getColId(), right.getColId()) && Objects.equals(
                left.getDimWrapper() != null ? left.getDimWrapper().getName() : null, right.getDimWrapper() != null ? right.getDimWrapper().getName() : null);
    }

    public List<List<PivotHeaderCell>> getPivotHeaderCellRows() {
        List<List<PivotHeaderCell>> result = new ArrayList<>();
        List<OlapDataRow> headerRows = getPivotHeaderRows();
        List<HeaderColumn> headers = getDataHeader();
        if (headerRows.isEmpty() || headers.isEmpty()) {
            return result;
        }

        OlapDataRow rowHeaderLabelSource = headerRows.stream().filter(r -> !r.isSum()).reduce((first, second) -> second)
                .orElse(headerRows.get(headerRows.size() - 1));
        for (int rowIndex = 0; rowIndex < headerRows.size(); rowIndex++) {
            OlapDataRow headerRow = headerRows.get(rowIndex);
            List<PivotHeaderCell> cells = new ArrayList<>();

            if (rowIndex == 0) {
                for (int columnIndex = 0; columnIndex < headers.size(); columnIndex++) {
                    HeaderColumn header = headers.get(columnIndex);
                    if (header.getRole() != HeaderColumn.ColumnRole.ROW) {
                        continue;
                    }
                    cells.add(new PivotHeaderCell(rowHeaderLabelSource, header, columnIndex, 1, headerRows.size(), header.getWidth()));
                }
            }

            if (headerRow.isSum()) {
                for (int columnIndex = 0; columnIndex < headers.size(); columnIndex++) {
                    HeaderColumn header = headers.get(columnIndex);
                    if (header.getRole() != HeaderColumn.ColumnRole.COLUMN) {
                        continue;
                    }
                    cells.add(new PivotHeaderCell(headerRow, header, columnIndex, 1, 1, header.getWidth()));
                }
                result.add(cells);
                continue;
            }

            for (int columnIndex = 0; columnIndex < headers.size(); columnIndex++) {
                HeaderColumn header = headers.get(columnIndex);
                if (header.getRole() != HeaderColumn.ColumnRole.COLUMN) {
                    continue;
                }
                ElementInfo info = headerRow.getElementInfo(columnIndex);
                if (info == null || headerRow.isPlaceholder(columnIndex)) {
                    continue;
                }

                int colspan = 1;
                int width = header.getWidth();
                for (int next = columnIndex + 1; next < headers.size(); next++) {
                    HeaderColumn nextHeader = headers.get(next);
                    if (nextHeader.getRole() != HeaderColumn.ColumnRole.COLUMN) {
                        break;
                    }
                    ElementInfo nextInfo = headerRow.getElementInfo(next);
                    if (!headerRow.isPlaceholder(next) || !sameHeaderBranch(info, nextInfo)) {
                        break;
                    }
                    colspan++;
                    width += nextHeader.getWidth();
                }

                cells.add(new PivotHeaderCell(headerRow, header, columnIndex, colspan, 1, width));
                columnIndex += colspan - 1;
            }
            result.add(cells);
        }
        return result;
    }

    public List<HeaderColumn> getDataHeader() {
        return dataProvider.getDataHeader();
    }

    public void toggle() {
        if (dataProvider.isDrillable()) {
            String col = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("col");
            String row = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("row");
            OlapDataRow dataRow = dataProvider.getOlapData().get(Integer.parseInt(row));
            int colIndex = Integer.parseInt(col);
            OlapDataUtil post = dataProvider.getUtil() != null ? dataProvider.getUtil().getPostProcessor() : null;
            List<OlapDataUtil.OpenedNode> openedNodes = post != null ? new ArrayList<>(post.getOpenedNodes()) : new ArrayList<>();
            if (post != null && post.isFiltering()) {
                rememberOpenedNode(dataRow, colIndex, openedNodes);
            }
            dataProvider.checkAction(dataRow, colIndex);
            // the recalculation made a new post-processor: the search and the nodes opened while searching carry over
            post = dataProvider.getUtil() != null ? dataProvider.getUtil().getPostProcessor() : null;
            if (post != null && !StringUtils.isAllBlank(filter)) {
                post.setFilter(filter);
                post.setOpenedNodes(openedNodes);
                dataProvider.refreshData();
            }
            scrollRowToTop(dataRow.getId());
            syncFooterSumRow();
            restoreSelection();
        }
    }

    /**
     * While searching, opening a row element shows all rows below it, whatever the search text (as the dimension editor's
     * tree does); closing it hides them again, with the nodes opened below it.
     */
    private void rememberOpenedNode(OlapDataRow dataRow, int colIndex, List<OlapDataUtil.OpenedNode> openedNodes) {
        if (!dataRow.isAction(colIndex) || dataRow.getId() < dataProvider.getColumns().size() || colIndex >= dataRow.getRawDataOffset()) {
            return; // not a row element's toggle (a column header's, for instance)
        }
        ElementInfo info = dataRow.getElementInfo(colIndex);
        int dimension = info != null ? dataProvider.getRows().indexOf(info.getDimWrapper()) : -1;
        if (dimension < 0 || info.getElementWrapper() == null) {
            return;
        }
        OlapDataUtil.OpenedNode node = OlapDataUtil.OpenedNode.of(dataRow, dimension);
        if (dataRow.isExpanded(colIndex)) {
            openedNodes.removeIf(node::covers);
        } else {
            openedNodes.add(node);
        }
    }

    protected String getSortKey(Integer col, Integer row) {
        OlapDataRow dataRow = dataProvider.getOlapData().get(row);
        ElementInfo info = dataRow.getElementInfo(col);
        if (info != null) {
            JSONObject keyInfo = new JSONObject();
            switch (dataProvider.getDataHeader().get(col).getRole()) {
                case COLUMN: {
                    keyInfo.put("type", 0);
                    JSONObject dimInfo = new JSONObject();
                    keyInfo.put("dim", dimInfo);
                    dimInfo.put(info.getDimWrapper().getManagedDimension().getName(), info.getPath());
                    for (int i = 0; i < row; i++) {
                        ElementInfo rowInfo = dataProvider.getOlapData().get(i).getElementInfo(col);
                        if (rowInfo != null) {
                            dimInfo.put(rowInfo.getDimWrapper().getManagedDimension().getName(), rowInfo.getPath());
                        }
                    }
                    break;
                }
                default: {
                    String dimName = info.getDimWrapper().getName();
                    keyInfo.put("type", 1);
                    JSONObject dimInfo = new JSONObject();
                    keyInfo.put("dim", dimInfo);
                    dimInfo.put(dimName, info.getColId());
                    break;
                }
            }
            return keyInfo.toString();
        }
        return null;
    }

    /**
     * @param descending stored as the sort map's value: {@code true} sorts descending, {@code false}
     *                   ascending (persisted as the layout's {@code reverseOrder}, read back by the sorter
     *                   in {@code OlapDataUtil}; this parameter used to be misnamed {@code ascending})
     */
    protected void doSort(String key, boolean descending, boolean append) {
        if (dataProvider.getUtil().getPostProcessor() != null && dataProvider.getUtil().getPostProcessor().isEnabled()) {
            Map<String, Boolean> sortMap = dataProvider.getUtil().getPostProcessor().getSortMap();
            if (!append) {
                sortMap.clear();
            }
            sortMap.remove(key);
            sortMap.put(key, descending);
            dataProvider.refreshData();
            syncFooterSumRow();
        }
    }

    public void setSortReset(JSONObject key, boolean append) {
        if (dataProvider.getUtil().getPostProcessor() != null && dataProvider.getUtil().getPostProcessor().isEnabled()) {
            if (append && key != null) {
                dataProvider.getSortMap().remove(key.toString());
            } else {
                dataProvider.getSortMap().clear();
            }
            dataProvider.refreshData();
        }
    }

    public void sort() {
        String col = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("col");
        String row = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("row");
        String multi = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("multi");
        boolean append = "true".equalsIgnoreCase(multi);
        String key = getSortKey(Integer.parseInt(col), Integer.parseInt(row));
        if (key != null) {
            Boolean state = dataProvider.getSortMap().get(key);
            if (state == null) { // cycle: ascending -> descending -> unsorted
                doSort(key, false, append);
            } else if (Boolean.FALSE.equals(state)) {
                doSort(key, true, append);
            } else {
                setSortReset(new JSONObject(key), append);
            }
            restoreSelection();
        }
    }

    public boolean isSortable(Integer row) {
        return row == dataProvider.getColumns().size() - 1 && dataProvider.isSortable();
    }

    public boolean isSearchable() {
        return dataProvider.isSearchable();
    }

    public String getSortIcon(Integer col, Integer row) {
        String key = getSortKey(col, row);
        Boolean state = dataProvider.getSortMap().get(key);
        if (state == null)
            return "pi-sort-alt";
        if (state == false)
            return "pi-sort-amount-up";
        return "pi-sort-amount-down";
    }

    public int getActiveSortCount() {
        return dataProvider.getSortMap().size();
    }

    public Integer getSortPriority(Integer col, Integer row) {
        String key = getSortKey(col, row);
        if (key == null) {
            return null;
        }
        int priority = 1;
        for (String sortKey : dataProvider.getSortMap().keySet()) {
            if (Objects.equals(sortKey, key)) {
                return priority;
            }
            priority++;
        }
        return null;
    }

    public String getTableWidth() {
        int width = 0;
        for (HeaderColumn col : dataProvider.getDataHeader()) {
            width += col.getWidth();
        }
        width += 25; // scroll;
        width = Math.max(480, width);
        return width + "px";
    }

    private int getVisibleColumnsWidth() {
        return dataProvider.getDataHeader().stream().filter(col -> !Boolean.FALSE.equals(col.getVisible())).mapToInt(HeaderColumn::getWidth).sum();
    }

    /**
     * The table's width, as viewtable.css variables: its columns' configured pixels, or with fitWidth (dashboard widgets)
     * its container's width, but at least the visible columns' configured pixels: the configured widths are the
     * columns' minimums, a narrower container scrolls horizontally.
     */
    public String tableWidthStyle(boolean fitWidth) {
        if (!fitWidth) {
            return "--olap-table-width:" + getTableWidth() + ";";
        }
        return "--olap-table-width:100%;--olap-table-min-width:" + getVisibleColumnsWidth() + "px;";
    }

    /**
     * A column's (or a spanning header cell's) CSS width for the given configured pixels: those pixels, or with fitWidth
     * their share of the visible columns' width, so the fitted table keeps the configured proportions.
     */
    public String columnWidth(int width, boolean fitWidth) {
        int total = getVisibleColumnsWidth();
        if (!fitWidth || total <= 0) {
            return width + "px";
        }
        return String.format(Locale.ROOT, "%.4f%%", width * 100.0 / total);
    }

    public String getMargin(Integer col, Integer row) {
        // a render with rows of the previous data (the data shrank in between) asks past its end: no margin then
        List<OlapDataRow> rows = dataProvider.getOlapData();
        if (rows == null || row == null || col == null || row < 0 || row >= rows.size() || col < 0 || col >= dataProvider.getDataHeader().size()) {
            return "0px";
        }
        OlapDataRow dataRow = rows.get(row);
        ElementInfo info = dataRow.getElementInfo(col);
        if (info != null) {
            if (HeaderColumn.ColumnRole.ROW.equals(dataProvider.getDataHeader().get(col).getRole())) {
                int margin = Math.max(info.getLevel() * 8, 4);
                return margin + "px";
            }
            if (HeaderColumn.ColumnRole.COLUMN.equals(dataProvider.getDataHeader().get(col).getRole())) {
                boolean isLeaf = dataProvider.isLeaf(info);
                return isLeaf ? "4px" : "0px";
            }
        }
        return "0px";
    }

    public Integer getBlockSize() {
        return blockSize;
    }

    public void setBlockSize(Integer blockSize) {
        this.blockSize = blockSize;
    }

    public void scrollRowToTop(Long selectedIndex) {
        if (selectedIndex >= 0) {
            // Update the table and scroll in the oncomplete callback
            PrimeFaces.current().executeScript("scrollDataTableRows('" + getName() + "'," + selectedIndex + ")");
            this.setBlockSize(initialBlockSize + (Long.valueOf(selectedIndex).intValue() / initialBlockSize) * initialBlockSize);
        }
    }

    public String getName() {
        return "olapViewModel_" + hashCode();
    }

    public Integer getFrozenRowCount() {
        return dataProvider.getColumns().size();
    }

    public OlapDataRow getSelectedRow() {
        return selectedRows != null && !selectedRows.isEmpty() ? selectedRows.get(0) : null;
    }

    /** The single selection; null (a single-selection table's empty selection) selects nothing. */
    public void setSelectedRow(OlapDataRow selectedRow) {
        if (selectedRows == null) {
            selectedRows = new ArrayList<>();
        }
        selectedRows.clear();
        if (selectedRow != null) {
            selectedRows.add(selectedRow);
        }
        if (dataProvider.isSelectionTable()) {
            selectedElements.clear(); // a single selection replaces everything, a hidden element too
            addSelectedElement(selectedRow);
        }
    }

    public List<OlapDataRow> getSelectedRows() {
        return selectedRows;
    }

    /**
     * The table's PrimeFaces selection mode: single for a widget set to single selection (and a PDF list), else multiple.
     * Without it PrimeFaces takes the list binding for multiple selection, and Ctrl/Shift marked several rows of a
     * single-selection widget.
     */
    public String getSelectionMode() {
        return dataProvider.isSingleRowSelection() ? "single" : "multiple";
    }

    /**
     * What a click on a row does: in a dashboard's multiple-selection table it adds or removes the row ("add", no Ctrl
     * needed, also on touch devices), elsewhere it selects only that row ("new"; Ctrl adds).
     */
    public String getSelectionRowMode() {
        return dataProvider.isToggleRowSelection() ? "add" : "new";
    }

    /**
     * The property the table binds its selection to ({@code #{model[model.selectionProperty]}}): PrimeFaces wants the
     * row in single mode and a list in multiple mode, by the property's type.
     */
    public String getSelectionProperty() {
        return dataProvider.isSingleRowSelection() ? "selectedRow" : "selectedRows";
    }

    /**
     * The visible selection, as PrimeFaces submits it (and the preselection sets it). In a selection table the rows that
     * left it leave the element selection and the new ones join it; elements a collapse hid stay.
     */
    public void setSelectedRows(List<OlapDataRow> selectedRows) {
        if (dataProvider.isSelectionTable()) {
            List<OlapDataRow> previous = this.selectedRows != null ? new ArrayList<>(this.selectedRows) : new ArrayList<>();
            List<OlapDataRow> next = selectedRows != null ? selectedRows : new ArrayList<>();
            for (OlapDataRow row : previous) {
                if (!next.contains(row)) {
                    SelectedElement element = selectedElement(row);
                    if (element != null) {
                        selectedElements.remove(element.key());
                    }
                }
            }
            for (OlapDataRow row : next) {
                if (!previous.contains(row)) {
                    addSelectedElement(row);
                }
            }
        }
        this.selectedRows = selectedRows;
    }

    // --- a selection table's selection by element -----------------------------------------------------------

    /** The selected elements in the order selected, hidden ones included (what the dashboard filters by). */
    public List<SelectedElement> getSelectedElements() {
        return new ArrayList<>(selectedElements.values());
    }

    private void addSelectedElement(OlapDataRow row) {
        SelectedElement element = selectedElement(row);
        if (element != null) {
            selectedElements.remove(element.key()); // a reselected element moves to the end (the newest)
            selectedElements.put(element.key(), element);
        }
    }

    /** The element of a row's first row-dimension column, as {@link SelectedElement}; null for a row without one. */
    public SelectedElement selectedElement(OlapDataRow row) {
        Integer col = firstRowColumn();
        ElementInfo info = row != null && col != null ? row.getElementInfo(col) : null;
        if (info == null || info.getElementWrapper() == null || info.getElement() == null || info.getElementWrapper().getPath() == null) {
            return null;
        }
        return new SelectedElement(info.getElementWrapper().getPath(), info.getElement().getName(), info.getDimWrapper());
    }

    private Integer firstRowColumn() {
        List<HeaderColumn> header = dataProvider.getDataHeader();
        for (int i = 0; header != null && i < header.size(); i++) {
            if (ColumnRole.ROW.equals(header.get(i).getRole())) {
                return i;
            }
        }
        return null;
    }

    /**
     * The table was recalculated, its rows are new: the old selected rows no longer apply. A selection table shows its
     * selected elements again ({@link #restoreSelection()}); other tables drop the selection, as always.
     */
    public void afterRecalculation() {
        if (dataProvider.isSelectionTable()) {
            restoreSelection();
        } else {
            selectedRows = null;
        }
    }

    /**
     * After the table was recalculated (new rows): the visible rows of the selected elements, so that the table shows
     * the selection it had. The element selection, and with it the dashboard's filter, doesn't change.
     */
    public void restoreSelection() {
        if (!dataProvider.isSelectionTable() || dataProvider.getOlapData() == null) {
            return;
        }
        List<OlapDataRow> visible = new ArrayList<>();
        List<OlapDataRow> rows = dataProvider.getOlapData();
        for (int i = getPivotHeaderRowCount(); i < rows.size(); i++) {
            SelectedElement element = selectedElement(rows.get(i));
            if (element != null && selectedElements.containsKey(element.key())) {
                visible.add(rows.get(i));
            }
        }
        this.selectedRows = visible;
    }

    /**
     * After a dashboard filter changed the rows: the selected elements no longer among them go, so that the dashboard doesn't
     * filter by an element the list no longer shows. An element stays when its row is shown, or when a shown row above it is
     * collapsed (no shown row below that one): a collapse hid it, the filter didn't. Returns whether any went.
     */
    public boolean dropMissingSelectedElements() {
        if (!dataProvider.isSelectionTable() || dataProvider.getOlapData() == null || selectedElements.isEmpty()) {
            return false;
        }
        List<SelectedElement> shown = new ArrayList<>();
        Set<String> shownKeys = new HashSet<>();
        List<OlapDataRow> rows = dataProvider.getOlapData();
        for (int i = getPivotHeaderRowCount(); i < rows.size(); i++) {
            SelectedElement element = selectedElement(rows.get(i));
            if (element != null) {
                shown.add(element);
                shownKeys.add(element.key());
            }
        }
        List<SelectedElement> collapsed = shown.stream().filter(s -> shown.stream().noneMatch(s::isAncestorOf)).toList();
        boolean dropped = selectedElements.values()
                .removeIf(e -> !shownKeys.contains(e.key()) && collapsed.stream().noneMatch(c -> c.isAncestorOf(e)));
        if (dropped) {
            selectedRows = visibleSelectedRows();
        }
        return dropped;
    }

    /**
     * A multiple selection holds no element together with one above or below it (a chart that adds up the selection
     * would count the lower one twice): the row just selected drops them, visible or hidden. Returns whether any went.
     */
    public boolean dropRelatives(OlapDataRow selected) {
        SelectedElement chosen = selectedElement(selected);
        if (chosen == null) {
            return false;
        }
        boolean dropped = selectedElements.values().removeIf(e -> e.isAncestorOf(chosen) || chosen.isAncestorOf(e));
        if (dropped) {
            selectedRows = visibleSelectedRows();
        }
        return dropped;
    }

    /**
     * The widget's maximum (0 = none) over all selected elements, hidden ones included: the earliest selected go.
     * Returns whether any went.
     */
    public boolean limitSelectedElements(int max) {
        if (max <= 0 || selectedElements.size() <= max) {
            return false;
        }
        Iterator<SelectedElement> it = selectedElements.values().iterator();
        while (selectedElements.size() > max && it.hasNext()) {
            it.next();
            it.remove();
        }
        selectedRows = visibleSelectedRows();
        return true;
    }

    /** Ctrl-click in a multiple-selection table: this row alone, the other selected elements (hidden ones too) go. */
    public void selectOnly(OlapDataRow row) {
        selectedElements.clear();
        selectedRows = new ArrayList<>();
        if (row != null) {
            selectedRows.add(row);
            addSelectedElement(row);
        }
    }

    /** Nothing selected, hidden elements neither (the widget's default selection is then applied by its editor). */
    public void clearSelection() {
        selectedElements.clear();
        selectedRows = new ArrayList<>();
    }

    /** The keys of the selected elements, hidden ones included. */
    public Set<String> getSelectedElementKeys() {
        return new HashSet<>(selectedElements.keySet());
    }

    /** A name for the table's script functions (a JavaScript identifier, unlike {@link #getName()} with a negative hash). */
    public String getScriptName() {
        return "olapViewModel" + Integer.toUnsignedString(hashCode());
    }

    /** The visible selected rows that are still selected elements (a mutable copy). */
    private List<OlapDataRow> visibleSelectedRows() {
        List<OlapDataRow> rows = new ArrayList<>();
        for (OlapDataRow r : selectedRows != null ? selectedRows : List.<OlapDataRow>of()) {
            SelectedElement e = selectedElement(r);
            if (e != null && selectedElements.containsKey(e.key())) {
                rows.add(r);
            }
        }
        return rows;
    }

    /** Row style class: a row whose element has a selected element below it that a collapse hid (not shown). */
    public String selectionMarker(OlapDataRow row) {
        if (!dataProvider.isSelectionTable() || selectedElements.isEmpty()) {
            return "";
        }
        SelectedElement element = selectedElement(row);
        if (element == null || selectedElements.containsKey(element.key())) {
            return "";
        }
        List<String> visible = selectedRows == null ? List.of()
                : selectedRows.stream().map(this::selectedElement).filter(Objects::nonNull).map(SelectedElement::key).toList();
        return selectedElements.values().stream().anyMatch(e -> element.isAncestorOf(e) && !visible.contains(e.key())) ? " selection-below" : "";
    }

    /**
     * The script that expands or collapses a row element, for its cell ({@code icon} false) or its toggle icon: in a
     * selection table only the icon expands, without the click reaching the row (a click on the name selects the row);
     * elsewhere the whole cell, as before. Empty where the other one carries it.
     */
    public String toggleScript(int col, long row, boolean icon) {
        boolean iconOnly = dataProvider.isSelectionTable();
        if (icon != iconOnly) {
            return "";
        }
        String toggle = "window['toggle" + getName() + "']({col: '" + col + "', row: '" + row + "'});";
        return icon ? "event.stopPropagation(); " + toggle : toggle;
    }

    @Override
    public OlapDataRow getRowData(String rowKey) {
        Integer rowIndex = Integer.parseInt(rowKey);
        if (rowIndex >= 0 && rowIndex < dataProvider.getOlapData().size()) {
            OlapDataRow result = dataProvider.getOlapData().get(rowIndex);
            return result;
        }
        return null;
    }

    @Override
    public String getRowKey(OlapDataRow row) {
        Object rowKey = row.getId();
        return rowKey == null ? null : String.valueOf(rowKey);
    }

    /** The rows stop at the row limit: the table shows it next to the search ({@link LayoutDetail#getRowLimit()}). */
    public boolean isRowsLimited() {
        return dataProvider != null && dataProvider.isRowsLimited();
    }

    public int getShownRowLimit() {
        return dataProvider != null ? dataProvider.getShownRowLimit() : 0;
    }

    public String getFilter() {
        return filter;
    }

    public void setFilter(String filter) {
        if (dataProvider.getUtil() != null && dataProvider.getUtil().getPostProcessor() != null) {
            if (!Objects.equals(filter, this.filter)) {
                dataProvider.getUtil().getPostProcessor().setOpenedNodes(null); // a new search starts with nothing opened
                if (StringUtils.isAllBlank(filter)) {
                    dataProvider.getUtil().getPostProcessor().setFilter("");
                } else {
                    dataProvider.getUtil().getPostProcessor().setFilter(filter);
                }
                dataProvider.refreshData();
            }
        }
        this.filter = filter;
    }

    public OlapDataRow getColumnHeaderSumRow() {
        if (dataProvider.getView() == null || dataProvider.getView().getAppendRowSum() != RowSumMode.TOP) {
            return null;
        }
        return getSumRow();
    }

}

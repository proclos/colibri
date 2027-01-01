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

import static org.omnifaces.util.Messages.addGlobalError;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.primefaces.PrimeFaces;
import org.primefaces.event.SelectEvent;
import org.primefaces.event.data.SortEvent;
import org.primefaces.expression.SearchExpressionUtils;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.LazyDataModel;
import org.primefaces.model.SortMeta;
import org.primefaces.model.SortOrder;
import org.primefaces.model.StreamedContent;
import org.primefaces.model.TreeNode;

import io.quarkus.logging.Log;
import com.proclos.colibriweb.editors.TreeFilter;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.modules.DataExporter;
import com.proclos.colibriweb.modules.ResultController;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager.ElementSorter;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import jakarta.faces.context.FacesContext;

/**
 * Dummy implementation of LazyDataModel that uses a list to mimic a real datasource like a database.
 */
public class LazyOlapTreeModel extends LazyDataModel<OlapDataRow> {

    public class LazySorter implements Comparator<TreeNode<ElementInfo>> {

        private Map<String, Boolean> sortDefinition = new LinkedHashMap<>();
        private ElementSorter sorter;

        public LazySorter(Map<String, SortMeta> sortMap, List<String> dataHeader) {
            for (String key : sortMap.keySet()) {
                SortMeta meta = sortMap.get(key);
                if (!SortOrder.UNSORTED.equals(meta.getOrder())) {
                    int index = Integer.valueOf(key.substring(key.lastIndexOf(":") + 1));
                    String field = index == 0 ? NamingUtil.getElementnameElement() : dataHeader.get(index);
                    sortDefinition.put(field, meta.getOrder().equals(SortOrder.ASCENDING));
                }
            }
            sorter = new ElementSorter(sortDefinition, false);
        }

        @Override
        public int compare(TreeNode<ElementInfo> n1, TreeNode<ElementInfo> n2) {
            return sorter.compare(n1.getData().getElement(), n2.getData().getElement());
        }

    }

    private static final long serialVersionUID = 1L;

    /** Numbers the instances: two tables of the same dimension on one page (dimension editor and dynamic element panel) need distinct widgetVars. */
    private static final java.util.concurrent.atomic.AtomicLong WIDGET_SEQUENCE = new java.util.concurrent.atomic.AtomicLong();
    private final long widgetNumber = WIDGET_SEQUENCE.incrementAndGet();

    private List<OlapDataRow> datasource = null;
    private IDimension treeManager;
    private TreeFilter<ElementInfo> treeFilter = new TreeFilter<>();
    private Integer openLevel = 1;
    private TreeNode<ElementInfo> filterRootNode;
    private List<String> dataHeader;
    private LinkedHashMap<String, HeaderColumn> header = null;
    private OlapDataRow selectedRow;
    private final Integer initialBlockSize = ResultController.DEFAULT_MAX_RESULTS;
    SyntheticAttribute attribute;

    private Integer blockSize = initialBlockSize;
    private Map<String, SortMeta> sortMap = new LinkedHashMap<>();
    private DynamicForrest forrest = null;

    private Consumer<OlapDataRow> doubleClickListener;
    private Consumer<String> filterChangeListener;
    private String rowSelectUpdate;
    private String rowDblClickUpdate;

    public LazyOlapTreeModel(IDimension treeManager) {
        this.treeManager = treeManager;
        List<AttributePiece> attList = new ArrayList<>();
        attList.add(new AttributePiece(null)); // element
        attList.addAll(Arrays.asList(treeManager.getAttributes()).stream().filter(a -> !a.getName().startsWith(NamingUtil.internalPrefix()))
                .map(a -> new AttributePiece(a.getName())).collect(Collectors.toList()));
        for (int i = 4; i < attList.size(); i++) {
            attList.get(i).setVisible(false);
        }
        if (treeManager.getRootElements().length > 1) {
            openLevel = 0;
        }
        setAttribute(new SyntheticAttribute(-1l, treeManager.getName(), attList, treeManager, true, ""));
    }

    public void updateAttribute() {
        if (attribute != null) {
            dataHeader = attribute.getAttributeDisplayList();
        } else {
            dataHeader = Arrays.asList(NamingUtil.getElementnameElement());
        }
        header = null;
        resetDatasource();
    }

    public void setAttribute(SyntheticAttribute attribute) {
        this.attribute = attribute;
        updateAttribute();
    }

    public void setFilterChangeListener(Consumer<String> filterChangeListener) {
        this.filterChangeListener = filterChangeListener;
    }

    protected void filterChanged() {
        if (!getTreeFilter().hasFilter() && filterRootNode != null) {
            for (TreeNode<ElementInfo> n : getDescendants(filterRootNode)) {
                if (n.getData().getLevel() >= getOpenLevel()) {
                    n.setExpanded(false);
                    n.getData().setExpanded(false);
                }
                n.setSelected(false);
                n.getData().setSelected(false);
            }
        }
        resetDatasource();
        if (filterChangeListener != null) {
            filterChangeListener.accept(getTreeFilter().getFilter());
        }
    }

    public SyntheticAttribute getAttribute() {
        return attribute;
    }

    public IDimension getDimension() {
        return treeManager;
    }

    public Integer getOpenLevel() {
        return openLevel;
    }

    public void setOpenLevel(Integer openLevel) {
        this.openLevel = openLevel;
        resetDatasource();
        refreshTree(openLevel);
    }

    @Override
    public OlapDataRow getRowData(String rowKey) {
        Integer key = Integer.valueOf(rowKey);
        if (key < 0 || key >= getDatasource().size()) {
            return null;
        }
        return getDatasource().get(key);
    }

    @Override
    public String getRowKey(OlapDataRow row) {
        return String.valueOf(row.getId());
    }

    public TreeFilter<ElementInfo> getTreeFilter() {
        return treeFilter;
    }

    protected void buildTree(String[] parentPath, IElement[] children, TreeNode<ElementInfo> parentNode, int openLevel) {
        if (children.length > 0) {
            List<TreeNode<ElementInfo>> childNodes = new ArrayList<>(children.length);
            for (int i = 0; i < children.length; i++) {
                IElement element = children[i];
                ElementInfo elementInfo = new ElementInfo(new ElementWrapper(element, parentPath), parentNode.getData().getAttribute());
                TreeNode<ElementInfo> node = new DefaultTreeNode<>("default", elementInfo, null);
                if (openLevel > 0) {
                    node.getData().setExpanded(true);
                } else {
                    node.getData().setExpanded(false);
                }
                node.setExpanded(node.getData().isExpanded());
                childNodes.add(node);
                buildTree(elementInfo.getElementWrapper().getPath(), element.getChildren(), node, openLevel - 1);
            }
            parentNode.getChildren().addAll(childNodes);
            openLevel--;
        }
    }

    protected void refreshNode(TreeNode<ElementInfo> n, int openLevel) {
        int level = n.getData().getLevel();
        n.setSelected(level == openLevel);
        n.getData().setSelected(level == openLevel);
        boolean expanded = level < openLevel && n.getChildCount() > 0;
        n.setExpanded(expanded);
        n.getData().setExpanded(expanded);
        for (TreeNode<ElementInfo> c : n.getChildren()) {
            refreshNode(c, openLevel);
        }
    }

    protected void refreshTree(int openLevel) {
        for (TreeNode<ElementInfo> r : getTreeFilter().getContent().getChildren()) {
            refreshNode(r, openLevel);
        }
    }

    public void resetDatasource() {
        datasource = null;
        selectedRow = null;
    }

    private List<TreeNode<ElementInfo>> getDescendants(TreeNode<ElementInfo> node, boolean includeCollapsed) {
        List<TreeNode<ElementInfo>> result = new LinkedList<>();
        for (TreeNode<ElementInfo> c : node.getChildren()) {
            result.add(c);
            if (c.isExpanded() || includeCollapsed) {
                result.addAll(getDescendants(c, includeCollapsed));
            }
        }
        return result;
    }

    private List<TreeNode<ElementInfo>> getDescendants(TreeNode<ElementInfo> node) {
        return getDescendants(node, false);
    }

    protected OlapDataRow createRow(ElementInfo info, Long index) {
        OlapDataRow row = new OlapDataRow();
        row.setElementInfo(new ElementInfo[] { info });
        row.setHeader(header);
        row.setId(index);
        return row;
    }

    public Long getSelectedDynamicId() {
        if (selectedRow != null && forrest != null) {
            IElement e = selectedRow.getElementInfo(0).getElementWrapper().getElement();
            ITreeManager manager = forrest.getTreeManagerInternal(e.getName());
            if (manager != null) {
                return manager.getId();
            }
        }
        return null;
    }

    public List<OlapDataRow> getDatasource() {
        if (datasource == null) {
            datasource = new ArrayList<>();
            long index = 0;
            if (forrest != null) {
                for (ITreeManager manager : forrest.getAll()) {
                    IElement root = manager.getElementByName(manager.getName());
                    if (root != null) {
                        ElementInfo node = new ElementInfo(new ElementWrapper(root, new String[0]), attribute);
                        node.setLevel(0);
                        node.setLeaf(true); // do not open root nodes of forrest, as they are just containers for dynamic elements
                        node.setPlaceholder(true);
                        OlapDataRow row = createRow(node, index++);
                        datasource.add(row);
                    } else {
                        Log.error("Root element not found for dimension " + manager.getName());
                    }
                }
            }
            for (TreeNode<ElementInfo> node : getDescendants(getPreviewTree())) {
                OlapDataRow row = createRow(node.getData(), index++);
                row.getElementInfo(0).setSelected(node.isSelected());
                row.getElementInfo(0).setExpanded(node.isExpanded());
                datasource.add(row);
            }
        }
        return datasource;
    }

    public TreeNode<ElementInfo> getPreviewTree() {
        if (filterRootNode == null) {
            IElement root = treeManager.getRoot();
            ElementInfo filterRoot = new ElementInfo(new ElementWrapper(root, new String[0]), attribute);
            filterRootNode = new DefaultTreeNode<ElementInfo>("default", filterRoot, null);
            buildTree(filterRoot.getElementWrapper().getParentPath(), treeManager.getRootElements(), filterRootNode, getOpenLevel());
            treeFilter.setContent(filterRootNode);
            treeFilter.setFilterChangeListener(() -> filterChanged());
            sortTreeNode(filterRootNode, sortMap, new LazySorter(sortMap, dataHeader));
        }
        return filterRootNode;
    }

    @Override
    public int count(Map<String, FilterMeta> filterBy) {
        return (int) getDatasource().size();
    }

    @Override
    public List<OlapDataRow> load(int offset, int pageSize, Map<String, SortMeta> sortBy, Map<String, FilterMeta> filterBy) {
        // apply offset & filters
        List<OlapDataRow> rows = getDatasource();
        List<OlapDataRow> result = rows.subList(Math.min(offset, rows.size()), Math.min(offset + pageSize, rows.size()));
        result.forEach(r -> r.initFromInfo());
        return result;
    }

    public void toggleColumnByName(String colName) {
        List<HeaderColumn> cols = getDataHeader();
        cols.stream()
                .filter(c -> colName.equals(c.getName()))
                .findFirst()
                .ifPresent(c -> {
                    boolean newVisible = !Boolean.TRUE.equals(c.getVisible());
                    c.setVisible(newVisible);
                    int index = dataHeader.indexOf(colName);
                    if (index >= 0 && attribute != null) {
                        attribute.setVisible(index, newVisible);
                    }
                });
    }

    public List<HeaderColumn> getDataHeader() {
        if (header == null && dataHeader != null) {
            header = new LinkedHashMap<String, HeaderColumn>();
            int i = 0;
            for (String h : dataHeader) {
                HeaderColumn c = new HeaderColumn();
                c.setName(h);
                c.setType(String.class);
                c.setId(i++);
                header.put(c.getName(), c);
            }
        }
        return new ArrayList<>(header.values());
    }

    /**
     * Insert new rows after the specified target row. Works correctly with pagination and scrolling.
     * 
     * @param targetRow
     *            the row after which new rows will be inserted
     * @param newRows
     *            the rows to insert
     */
    public Integer insertRowsAfter(OlapDataRow targetRow, List<OlapDataRow> newRows) {
        if (newRows == null || newRows.isEmpty()) {
            return -1;
        }

        List<OlapDataRow> currentDatasource = getDatasource();
        int targetIndex = targetRow.getId().intValue();
        if (targetIndex >= 0) {
            // Insert after target row (from position 0 in the full list)
            currentDatasource.addAll(targetIndex + 1, newRows);
            setRowCount(currentDatasource.size());
        }
        return targetIndex;
    }

    public String eval(OlapDataRow row, HeaderColumn col) {
        if (col.getId() >= 0 && col.getId() < row.getData().length) {
            return row.getData()[col.getId()];
        }
        return "";
    }

    public StreamedContent getPreviewXLSX() {
        getDatasource().forEach(d -> d.initFromInfo()); // ensure full datat is initialized
        return DataExporter.getPreviewXLSX(treeManager.getFriendlyName(), getDataHeader(), getDatasource(), m -> addGlobalError(m));
    }

    public StreamedContent getPreviewCSV() {
        getDatasource().forEach(d -> d.initFromInfo()); // ensure full datat is initialized
        return DataExporter.getPreviewCSV(treeManager.getFriendlyName(), getDataHeader(), getDatasource(), m -> addGlobalError(m));
    }

    public OlapDataRow getSelectedRow() {
        return selectedRow;
    }

    public void setSelectedRow(OlapDataRow selectedRow) {
        this.selectedRow = selectedRow;
    }

    protected void sortTreeNode(TreeNode<ElementInfo> node, Map<String, SortMeta> sortMap, LazySorter sorter) {
        if (!sortMap.isEmpty()) {
            if (node.getChildCount() > 0) {
                for (TreeNode<ElementInfo> c : node.getChildren()) {
                    sortTreeNode(c, sortMap, sorter);
                }
            }
            // sort the children
            Collections.sort(node.getChildren(), sorter);
        }
    }

    public void onSort(SortEvent event) {
        sortMap.putAll(event.getSortBy());
        sortTreeNode(getPreviewTree(), sortMap, new LazySorter(sortMap, dataHeader));
        resetDatasource();
    }

    protected TreeNode<ElementInfo> findNodeByInfo(TreeNode<ElementInfo> node, ElementInfo info) {
        if (node.getData().getElementWrapper().equals(info.getElementWrapper()))
            return node;
        if (node.getParent() == null || info.getPath().startsWith(node.getData().getPath())) {
            for (TreeNode<ElementInfo> c : node.getChildren()) {
                TreeNode<ElementInfo> result = findNodeByInfo(c, info);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    protected TreeNode<ElementInfo> findNodeByInfo(List<TreeNode<ElementInfo>> nodes, ElementInfo info) {
        for (TreeNode<ElementInfo> n : nodes) {
            TreeNode<ElementInfo> result = findNodeByInfo(n, info);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    protected void onRowSelect(OlapDataRow selectedRow) {
        ElementInfo info = selectedRow.getElementInfo(0);
        if (!info.isLeaf()) {
            if (!info.isExpanded()) {
                TreeNode<ElementInfo> unfilteredNode = findNodeByInfo(treeFilter.getRootNodes(), info);
                unfilteredNode.setExpanded(true);
                info.setExpanded(true);
                long nextId = getRowCount();
                List<OlapDataRow> newRows = new ArrayList<>();
                for (TreeNode<ElementInfo> descInfo : getDescendants(unfilteredNode)) {
                    descInfo.getData().setExpanded(descInfo.isExpanded());
                    OlapDataRow row = createRow(descInfo.getData(), nextId++);
                    newRows.add(row);
                }
                insertRowsAfter(selectedRow, newRows);
            } else {
                // If the node is already expanded, we can assume that its children are already loaded in the datasource
                List<OlapDataRow> currentDatasource = getDatasource();
                int targetIndex = getSelectedRow().getId().intValue();
                List<OlapDataRow> rowsToRemove = new ArrayList<>();
                while (targetIndex + 1 < currentDatasource.size()) {
                    OlapDataRow nextRow = currentDatasource.get(targetIndex + 1);
                    if (SectionExpansion.below(nextRow.getElementInfo(0).getPath(), info.getPath())) { // not a sibling whose name starts the same
                        rowsToRemove.add(nextRow);
                        targetIndex++;
                    } else {
                        break;
                    }
                }
                getDatasource().removeAll(rowsToRemove);
                setRowCount(getDatasource().size());
                info.setExpanded(false);
            }
            for (int i = 0; i < getDatasource().size(); i++) {
                getDatasource().get(i).setId(Integer.valueOf(i).longValue());
            }
            scrollSelectedRowToTop();
        }
    }

    public void onRowClick() {
        // remote command callback
        String rowKey = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("rowKey");
        selectedRow = getRowData(rowKey);
        onRowSelect(selectedRow);
    }

    public void onRowDoubleClick(SelectEvent<OlapDataRow> event) {
        // remote command callback
        if (doubleClickListener != null) {
            selectedRow = event.getObject();
            doubleClickListener.accept(selectedRow);
            if (rowDblClickUpdate != null) {
                FacesContext ctx = FacesContext.getCurrentInstance();
                String[] clientIds = SearchExpressionUtils.resolveClientIdsAsString(ctx, event.getComponent(), rowDblClickUpdate).split(",");
                PrimeFaces.current().ajax().update(clientIds);
            }
        }
    }

    public void onRowSelect(SelectEvent<OlapDataRow> event) {
        // Since PrimeFaces DataTable doesn't send ctrlKey in the SelectEvent,
        // we check the FacesContext request parameter map for the ctrlKey state
        // that was set by client-side JavaScript tracking
        boolean isCtrlOrMetaPressed = isCtrlKeyPressed();

        if (isCtrlOrMetaPressed || event.isCtrlKey() || event.isMetaKey()) {
            onRowDoubleClick(event);
        } else {
            selectedRow = event.getObject();
            onRowSelect(selectedRow);
            if (rowSelectUpdate != null) {
                FacesContext ctx = FacesContext.getCurrentInstance();
                String[] clientIds = SearchExpressionUtils.resolveClientIdsAsString(ctx, event.getComponent(), rowSelectUpdate).split(",");
                PrimeFaces.current().ajax().update(clientIds);
            }
        }
    }

    /**
     * Checks if the Ctrl or Meta key is currently pressed by reading request parameters injected by client-side JavaScript.
     * 
     * @return true if ctrlKey or metaKey was detected in the request
     */
    private boolean isCtrlKeyPressed() {
        try {
            FacesContext context = FacesContext.getCurrentInstance();
            Map<String, String> params = context.getExternalContext().getRequestParameterMap();
            String ctrlKeyState = params.get("ctrlKeyPressed");
            String metaKeyState = params.get("metaKeyPressed");

            return "true".equalsIgnoreCase(ctrlKeyState) || "true".equalsIgnoreCase(metaKeyState);
        } catch (Exception e) {
            // If we can't read from context, fall back to event's own flags
            return false;
        }
    }

    public String getName() {
        return attribute != null ? attribute.getName() : treeManager.getName();
    }

    /**
     * Unique per instance: PrimeFaces keeps one widget per widgetVar and re-points an existing one (refresh) at a second table
     * of the same name, which left the first table without its widget (context menu, filter, scrolling of the other table).
     * The templates derive the names of the table's search field and of its selection table from it.
     */
    public String getWidgetVar() {
        // Unique per instance; the prefix keeps it a valid JSF id (the column toggler derives its id from it).
        return "tw_" + widgetNumber;
    }

    /**
     * Scroll the selected row to the top of the visible table. Works with virtual scrolling by first loading the data range, then scrolling.
     */
    public void scrollSelectedRowToTop() {
        if (selectedRow == null || selectedRow.getElementInfo(0).isLeaf) {
            return;
        }

        long selectedIndex = getSelectedRow().getId();

        if (selectedIndex >= 0) {
            // Update the table and scroll in the oncomplete callback
            PrimeFaces.current().executeScript("scrollDataTableRows('" + getWidgetVar() + "'," + selectedIndex + ")");
            this.setBlockSize(initialBlockSize + (Long.valueOf(selectedIndex).intValue() / initialBlockSize) * initialBlockSize);
        }
    }

    public Integer getBlockSize() {
        return blockSize;
    }

    public void setBlockSize(Integer blockSize) {
        this.blockSize = blockSize;
    }

    public Consumer<OlapDataRow> getDoubleClickListener() {
        return doubleClickListener;
    }

    public void setDoubleClickListener(Consumer<OlapDataRow> doubleClickListener) {
        this.doubleClickListener = doubleClickListener;
    }

    public List<ElementWrapper> getSelectedElementWrappers() {
        return getDatasource().stream().filter(r -> r.getElementInfo(0).isSelected()).map(r -> r.getElementInfo(0).getElementWrapper())
                .collect(Collectors.toList());
    }

    public List<ElementWrapper> getAllElementWrappers() {
        List<ElementWrapper> allElementWrappers = new ArrayList<>();
        for (TreeNode<ElementInfo> r : getTreeFilter().getRootNodes()) {
            allElementWrappers.addAll(getDescendants(r, true).stream().map(n -> n.getData().getElementWrapper()).collect(Collectors.toList()));
        }
        return allElementWrappers;
    }

    public DynamicForrest getForrest() {
        return forrest;
    }

    public void setForrest(DynamicForrest forrest) {
        this.forrest = forrest;
    }

    /** The elements the table lists: the dimension's, plus the dynamic elements at its top (the forrest roots, as {@link #getDatasource()}). */
    public Integer count() {
        int count = treeManager.getElementsSet().size();
        if (forrest != null) {
            for (ITreeManager manager : forrest.getAll()) {
                if (manager.getElementByName(manager.getName()) != null) {
                    count++;
                }
            }
        }
        return count;
    }

    public String getRowSelectUpdate() {
        return rowSelectUpdate;
    }

    public void setRowSelectUpdate(String rowSelectUpdate) {
        this.rowSelectUpdate = rowSelectUpdate;
    }

    public String getRowDblClickUpdate() {
        return rowDblClickUpdate;
    }

    public void setRowDblClickUpdate(String rowDblClickUpdate) {
        this.rowDblClickUpdate = rowDblClickUpdate;
    }

}
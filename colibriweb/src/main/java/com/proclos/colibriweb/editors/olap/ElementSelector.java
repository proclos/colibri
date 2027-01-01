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

package com.proclos.colibriweb.editors.olap;

import static org.omnifaces.util.Messages.addGlobalError;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.collections4.ComparatorUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.primefaces.event.ReorderEvent;
import org.primefaces.event.SelectEvent;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.LazyDataModel;
import org.primefaces.model.SortMeta;
import org.primefaces.model.SortOrder;
import org.primefaces.model.TreeNode;
import org.primefaces.model.filter.FilterConstraint;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.TreeFilter;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicForrest;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.LazyOlapTreeModel;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;

public class ElementSelector extends LazyDataModel<ElementWrapper> {

	public class LazySorter implements Comparator<ElementWrapper> {

		private SortOrder sortOrder;

		public LazySorter(SortOrder sortOrder) {
			this.sortOrder = sortOrder;
		}

		@Override
		public int compare(ElementWrapper row1, ElementWrapper row2) {
			try {
				String value1 = row1.toString(getAttributeListSelector().getSelection());
				String value2 = row2.toString(getAttributeListSelector().getSelection());

				int value = value1.compareTo(value2);

				return SortOrder.ASCENDING.equals(sortOrder) ? value : -1 * value;
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}

	}

	public class NotificationList<T> extends ArrayList<T> {

		private static final long serialVersionUID = -3402337376108659629L;

		@Override
		public boolean add(T item) {
			try {
				return super.add(item);
			} finally {
				notifyChange();
			}
		}

		@Override
		public void add(int index, T item) {
			super.add(index, item);
			notifyChange();
		}

		@Override
		public boolean addAll(Collection<? extends T> items) {
			try {
				return super.addAll(items);
			} finally {
				notifyChange();
			}
		}

		@Override
		public void clear() {
			super.clear();
			notifyChange();
		}

		@Override
		public T remove(int index) {
			try {
				return super.remove(index);
			} finally {
				notifyChange();
			}
		}

		@Override
		public boolean remove(Object item) {
			try {
				return super.remove(item);
			} finally {
				notifyChange();
			}
		}

		@Override
		public boolean removeAll(Collection<?> items) {
			try {
				return super.removeAll(items);
			} finally {
				notifyChange();
			}
		}

	}

	public final static String SELECT = "Select";
	public final static String MANAGE = "Manage";

	private List<ElementWrapper> sampleDimensionElements;

	private DynamicDimension dimension;
	private boolean elementsDirty = false;
	private String defaultNumberFormat;
	private String language;

	private int minFilterDigits = 1;
	private String activeArea = SELECT;

	// --- displayAttribute ------------------------------------------
	private SelectOneMenuListSelector<IAttribute> attributeListSelector = null;
	private SelectOneMenuListSelector<IAttribute> attributeTreeSelector = null;
	private SelectOneMenuListSelector<IAttribute> attributeSelectorTemplate = null;

	private String prefix = DimensionMetadataUtil.SYNPREFIX;

	private Runnable changeListener;
	private LazyOlapTreeModel treeModel;
	private LazyOlapTreeModel inspectModel; // read-only tree of one dynamic element, shown over the selection table
	private ElementWrapper selectedElement;
	private Map<Long, ElementWrapper> rowKeys = new HashMap<>();
	protected boolean includeForrest = true;
	private Map<String, SortMeta> lastSortBy = new LinkedHashMap<>();

	protected static final Logger log = LogManager.getLogger(ElementSelector.class);

	public ElementSelector(DynamicDimension dimension, String defaultNumberFormat, String language, String prefix,
			SelectOneMenuListSelector<IAttribute> attributeSelectorTemplate, boolean includeForrest) {
		this.prefix = prefix;
		this.dimension = dimension;
		this.defaultNumberFormat = defaultNumberFormat;
		this.language = language;
		this.attributeSelectorTemplate = attributeSelectorTemplate;
		this.includeForrest = includeForrest;
		refresh();
	}

	public LazyOlapTreeModel getTreeModel() {
		if (treeModel == null) {
			treeModel = new LazyOlapTreeModel(getDimension().getDimension());
			// set updates server side, so that we can route behaviour based on meta-keys.
			treeModel.setRowDblClickUpdate("@parent:selection @parent:selectedCount");
			treeModel.setRowSelectUpdate("selectTree");
			if (includeForrest) {
				treeModel.setForrest(getDimension().getDynamicForrest());
			}
			treeModel.setDoubleClickListener((OlapDataRow row) -> addToSample(0, Arrays.asList(row.getElementInfo(0).getElementWrapper())));
		}
		return treeModel;
	}

	public void setTreeModel(LazyOlapTreeModel treeModel) {
		this.treeModel = treeModel;
	}

	public DynamicDimension getDimension() {
		return dimension;
	};

	public String getLanguage() {
		return language;
	}

	public Locale getLocale() {
		return LocaleUtil.getInstance().getLocale(language);
	}

	public boolean isGlobal() {
		return DimensionMetadataUtil.DYNPREFIX.equals(getPrefix());
	}

	public void refresh() {
		TreeFilter<ElementInfo> filter = getFilter();
		elementsDirty = false;
		inspectModel = null; // the dynamic element may have changed

		DynamicDimension w = dimension;

		filter.setMaxChildNodes(w.getMaxChildNodes());
		filter.setMinFilterDigits(getMinFilterDigits());
		setTreeModelAttribute();
		updateSampleSelection();

	}

	/**
	 * As {@link #refresh()}, but keeps the selection being edited (Selected, not yet applied to the View): saving or deleting a
	 * dynamic element or attribute in the area Manage must not reset it to the View's selection.
	 */
	public void refreshKeepingSelection() {
		List<ElementWrapper> kept = sampleDimensionElements;
		boolean dirty = elementsDirty;
		refresh();
		if (kept != null) {
			sampleDimensionElements = kept;
			elementsDirty = dirty;
		}
	}

	/** Puts the element first in the selection being edited (a new dynamic element); applied with the dimension editor. */
	public void selectFirst(IElement element) {
		if (element == null || sampleDimensionElements == null) {
			return;
		}
		ElementWrapper wrapper = new ElementWrapper(element, new String[0]);
		sampleDimensionElements.remove(wrapper);
		sampleDimensionElements.add(0, wrapper);
		elementsDirty = true;
	}

	/** A dynamic element saved under a new name or as a new tree: its entries in the selection being edited show the new element. */
	public void replaceElement(String oldName, IElement element) {
		if (element == null || sampleDimensionElements == null) {
			return;
		}
		for (ElementWrapper w : sampleDimensionElements) {
			if (w.getElement() != null && (w.getElement().getName().equals(oldName) || w.getElement().getName().equals(element.getName()))) {
				w.setElement(element);
			}
		}
	}

	/** A deleted dynamic element leaves the selection being edited. */
	public void removeElement(String name) {
		if (sampleDimensionElements != null && name != null) {
			sampleDimensionElements.removeIf(w -> w.getElement() != null && name.equals(w.getElement().getName()));
		}
	}

	protected void setTreeModelAttribute() {
		setTreeModelAttribute(getTreeModel(), dimension.getName() + "Selection");
		if (inspectModel != null) {
			setTreeModelAttribute(inspectModel, dimension.getName() + "Inspect");
		}
	}

	private void setTreeModelAttribute(LazyOlapTreeModel model, String name) {
		model.getAttribute().setMultiColumn(false);
		model.getAttribute().setName(name);
		IAttribute a = getAttributeTreeSelector().getSelection();
		String attributeName = a != null ? a.getName() : null;
		if (a == null || !a.isDynamic()) {
			AttributePiece ts = new AttributePiece(attributeName);
			model.getAttribute().setValueList(Arrays.asList(ts));
			model.getAttribute().setLabel(dimension.getName());
		} else {
			model.getAttribute()
					.setValueList(a.getMultiColumnNames().stream().map(n -> new AttributePiece(n)).collect(Collectors.toList()));
		}
		model.updateAttribute(); // force reinit
	}

	/**
	 * The dynamic element of the tree's context row, or null if that row is not one. Dynamic elements are not expandable in the
	 * selection tree (they are containers whose content is calculated), so their content is shown separately on request.
	 */
	private ITreeManager getContextDynamicElement() {
		OlapDataRow row = getTreeModel().getSelectedRow();
		DynamicForrest forrest = getTreeModel().getForrest();
		if (row == null || forrest == null || row.getElementInfo(0).getElementWrapper() == null) {
			return null;
		}
		return forrest.getTreeManagerInternal(row.getElementInfo(0).getElementWrapper().getElement().getName());
	}

	public boolean isInspectable() {
		return getContextDynamicElement() != null;
	}

	public void inspectDynamicElement() {
		ITreeManager manager = getContextDynamicElement();
		if (manager == null) {
			inspectModel = null;
			return;
		}
		inspectModel = new LazyOlapTreeModel(manager);
		inspectModel.setRowSelectUpdate("selectTree");
		setTreeModelAttribute(inspectModel, dimension.getName() + "Inspect");
	}

	public void closeInspect() {
		inspectModel = null;
	}

	public LazyOlapTreeModel getInspectModel() {
		return inspectModel;
	}

	public void updateSampleSelection() {
		if (getDimension() != null) {
			DynamicDimension w = getDimension();
			sampleDimensionElements = new NotificationList<>();
			sampleDimensionElements.addAll(w.getSelectionHandler().getSelectedElementObjects());
		}
	}

	private void updateElementSelectionInternal(DynamicDimension w) {
		List<ElementWrapper> ordered = load(0, Integer.MAX_VALUE, lastSortBy, new LinkedHashMap<>());
		if (!ordered.equals(w.getSelectionHandler().getSelectedElementObjects())) {
			w.getSelectionHandler().getSelectedElementObjects().clear();
			w.getSelectionHandler().getSelectedElementObjects().addAll(ordered);
			w.getSelectionHandler().setSelectedFilterElement(null); // clears internal filter element cache
			w.setExpanded(false); // reprocess potential invisible elements
		}
		if (w.getSelectionHandler().getSelectedElementObjects().isEmpty()) {
			if (getFilter().getRootNodes().size() > 0) {
				for (TreeNode<ElementInfo> n : getFilter().getRootNodes()) {
					ElementInfo s = n.getData();
					w.getSelectionHandler().getSelectedElementObjects().add(s.getElementWrapper());
					sampleDimensionElements.add(s.getElementWrapper());
				}
			}
			if (w.getSelectionHandler().getSelectedElementObjects().isEmpty()) { // e.g. a search that matches nothing
				w.addRootElements(w.getSelectionHandler());
				sampleDimensionElements.addAll(w.getSelectionHandler().getSelectedElementObjects());
			}
		}
		lastSortBy.clear();
		resetSelectionTableServerState();
	}

	private void resetSelectionTableServerState() {
		FacesContext context = FacesContext.getCurrentInstance();
		if (context == null || context.getViewRoot() == null) {
			return;
		}

		UIComponent table = context.getViewRoot().findComponent("dimensionPanel:selection");

		invokeIfPresent(table, "setFirst", new Class<?>[] { int.class }, new Object[] { 0 });
		invokeIfPresent(table, "setSortByAsMap", new Class<?>[] { Map.class }, new Object[] { new LinkedHashMap<>() });
		invokeIfPresent(table, "setSortBy", new Class<?>[] { Object.class }, new Object[] { null });
		invokeIfPresent(table, "reset", new Class<?>[] {}, new Object[] {});
	}

	private void invokeIfPresent(Object target, String methodName, Class<?>[] parameterTypes, Object[] args) {
		try {
			Method method = target.getClass().getMethod(methodName, parameterTypes);
			method.invoke(target, args);
		} catch (Exception e) {
			// optional API: ignore if not available for current PrimeFaces version
		}
	}

	public boolean updateElementSelection(boolean isFilter) {
		DynamicDimension w = getDimension();
		if (w != null) {
			if (!isFilter) { // foreground dimension
				List<ElementWrapper> oldSelection = new ArrayList<>(w.getSelectionHandler().getSelectedElementObjects());
				updateElementSelectionInternal(w);
				List<ElementWrapper> newSelection = new ArrayList<>(w.getSelectionHandler().getSelectedElementObjects());
				boolean changed = !newSelection.equals(oldSelection);
				if (changed) {
					w.getSelectionHandler().notifyChange(null);
				}
				elementsDirty = elementsDirty || changed;
			} else {
				ElementWrapper filter = w.getSelectionHandler().getSelectedFilterElement();
				updateElementSelectionInternal(w);
				ElementWrapper newFilter = w.getSelectionHandler().getSelectedFilterElement();
				boolean changed = !Objects.equals(newFilter, filter);
				if (changed) {
					w.getSelectionHandler().notifyChange(newFilter);
				}
				elementsDirty = elementsDirty || changed;
			}
		}
		return elementsDirty;
	}

	public void removeFromSample() {
		sampleDimensionElements.removeAll(getSelectedDimensionElements());
	}

	public void removeAllFromSample() {
		sampleDimensionElements.clear();
	}

	public void removeRow(SelectEvent<ElementWrapper> event) {
		ElementWrapper item = event.getObject();
		sampleDimensionElements.remove(item);
	}

	private List<ElementWrapper> getElementDescendants(ElementWrapper selection) {
		List<ElementWrapper> result = new ArrayList<>();
		result.add(selection);
		for (IElement child : selection.getElement().getChildren()) {
			ElementWrapper c = new ElementWrapper(child, selection.getPath());
			result.addAll(getElementDescendants(c));
		}
		return result;
	}

	public void addAllToSample() {
		sampleDimensionElements.clear();
		List<ElementWrapper> allElementWrappers = getTreeModel().getAllElementWrappers();
		sampleDimensionElements.addAll(allElementWrappers);
	}

	// -------------------------------------------------------------------------

	// -------------------------------------------------------------------------
	// public Object evaluate(ElementSelection element, IAttribute attribute)
	// -------------------------------------------------------------------------
	// returns the appropriate attributeValue of an element
	// -------------------------------------------------------------------------
	public Object evaluate(ElementInfo element, IAttribute attribute) {
		return element.toString(attribute);
	}
	// -------------------------------------------------------------------------
	// -------------------------------------------------------------------------

	// -------------------------------------------------------------------------
	// public void onAttributeChanged(AjaxBehaviorEvent _event)
	// -------------------------------------------------------------------------
	// processes Attribute Selection
	// -------------------------------------------------------------------------
	public void onTreeAttributeChanged() {
		setTreeModelAttribute();
	}
	// -------------------------------------------------------------------------

	protected void addToSample(int mode, List<ElementWrapper> elements) {
		Set<ElementWrapper> lookup = new HashSet<>(sampleDimensionElements);
		List<ElementWrapper> newElements = new LinkedList<>();
		for (ElementWrapper item : elements) {
			switch (mode) {
			// -------------------------------------------------------
			case 0: {
				if (!lookup.contains(item)) {
					newElements.add(item);
					lookup.add(item);
				}
				break;
			}
			// -------------------------------------------------------
			case 1: {
				for (IElement child : item.getElement().getChildren()) {
					ElementWrapper c = new ElementWrapper(child, item.getPath());
					if (!lookup.contains(c)) {
						newElements.add(c);
						lookup.add(c);
					}
				}
				break;
			}
			// -------------------------------------------------------
			case 2: {
				for (ElementWrapper e : getElementDescendants(item)) {
					if (e != item && e.getElement().getChildCount() == 0) {
						if (!lookup.contains(e)) {
							newElements.add(e);
							lookup.add(e);
						}
					}
				}
				break;
			}
			// -------------------------------------------------------
			case 3: {
				for (ElementWrapper e : getElementDescendants(item)) {
					if (e != item) {
						if (!lookup.contains(e)) {
							newElements.add(e);
							lookup.add(e);
						}
					}
				}
				break;
			}
			// -------------------------------------------------------
			default: {
				break;
			}
			}
		}
		sampleDimensionElements.addAll(newElements);
	}

	public void addToSample(int mode) {
		addToSample(mode, getSelectedDimensionElements());
	}

	public void contextToSample(int mode) {
		OlapDataRow row = getTreeModel().getSelectedRow();
		addToSample(mode, Arrays.asList(row.getElementInfo(0).getElementWrapper()));
	}

	public boolean isEditable() {
		OlapDataRow row = getTreeModel().getSelectedRow();
		if (row != null && row.getElementInfo(0).getElementWrapper() != null) {
			ElementWrapper e = row.getElementInfo(0).getElementWrapper();
			return e.isArteficial() && e.getElement().getName().startsWith(DimensionMetadataUtil.SYNPREFIX);
		}
		return false;
	}

	public List<ElementWrapper> getSelectedDimensionElements() {
		return getTreeModel().getSelectedElementWrappers();
	}

	public List<ElementWrapper> getSampleDimensionElements() {
		return sampleDimensionElements;
	}

	public void setSampleDimensionElements(List<ElementWrapper> sampleDimensionElements) {
		this.sampleDimensionElements = sampleDimensionElements;
	}

	public TreeFilter<ElementInfo> getFilter() {
		return getTreeModel().getTreeFilter();
	}

	public void error(String message) {
		addGlobalError(message);
	}

	public SelectOneMenuListSelector<IAttribute> getAttributeListSelector() {
		if (attributeListSelector == null) {
			// directly use config selector to be able to use lazy model in autocomplete filtering
			attributeListSelector = attributeSelectorTemplate;
		}
		return attributeListSelector;
	}

	public void setAttributeListSelector(SelectOneMenuListSelector<IAttribute> attributeListSelector) {
		this.attributeListSelector = attributeListSelector;
	}

	public SelectOneMenuListSelector<IAttribute> getAttributeTreeSelector() {
		if (attributeTreeSelector == null) {
			attributeTreeSelector = new SelectOneMenuListSelector<IAttribute>(attributeSelectorTemplate.getSelection(),
					attributeSelectorTemplate.getSelectionRoot());
			attributeTreeSelector.setSelectCallback(() -> onTreeAttributeChanged());
		}
		return attributeTreeSelector;
	}

	public void setAttributeTreeSelector(SelectOneMenuListSelector<IAttribute> attributeTreeSelector) {
		this.attributeTreeSelector = attributeTreeSelector;
	}

	public String getPrefix() {
		return prefix;
	}

	public void setPrefix(String prefix) {
		this.prefix = prefix;
	}

	public int getMinFilterDigits() {
		return minFilterDigits;
	}

	public void setMinFilterDigits(int minFilterDigits) {
		this.minFilterDigits = minFilterDigits;
		if (getFilter() != null) {
			getFilter().setMinFilterDigits(minFilterDigits);
		}
	}

	public Runnable getChangeListener() {
		return changeListener;
	}

	public void setChangeListener(Runnable changeListener) {
		this.changeListener = changeListener;
	}

	protected void notifyChange() {
		if (changeListener != null) {
			changeListener.run();
		}
	}

	public void resetDirty() {
		elementsDirty = false;
	}

	public void setDirty() {
		elementsDirty = true;
	}

	public String getNumerFormat(ElementInfo elementInfo) {
		String formatPattern = elementInfo.getFormatPattern();
		return formatPattern != null ? formatPattern : defaultNumberFormat;
	}

	public ElementWrapper getSelectedElement() {
		return selectedElement;
	}

	public void setSelectedElement(ElementWrapper selectedElement) {
		this.selectedElement = selectedElement;
	}

	public void onRowReorder(ReorderEvent event) {
		Integer fromIndex = event.getFromIndex();
		Integer toIndex = event.getToIndex();
		ElementWrapper item = sampleDimensionElements.get(fromIndex);
		sampleDimensionElements.remove(item);
		sampleDimensionElements.add(toIndex, item);
		notifyChange();
	}

	public boolean isShowFormat() {
		return getDimension() != null && getDimension().getManagedDimension().isMeasuresDimension();
	}

	private boolean filter(FacesContext context, Collection<FilterMeta> filterBy, ElementWrapper row) {
		boolean matching = true;

		for (FilterMeta filter : filterBy) {
			FilterConstraint constraint = filter.getConstraint();
			Object filterValue = filter.getFilterValue();
			if (filterValue == null || String.valueOf(filterValue).isEmpty()) {
				continue;
			}
			try {
				Object columnValue = row.toString(getAttributeListSelector().getSelection());
				matching = constraint.isMatching(context, columnValue, filterValue, getLocale());
			} catch (Exception e) {
				matching = false;
			}

			if (!matching) {
				break;
			}
		}
		return matching;
	}

	@Override
	public int count(Map<String, FilterMeta> filterBy) {
		return (int) getSampleDimensionElements().stream().filter(e -> filter(FacesContext.getCurrentInstance(), filterBy.values(), e)).count();
	}

	private void updateRowKeys(List<ElementWrapper> data) {
		for (ElementWrapper e : data) {
			rowKeys.put(e.getId(), e);
		}
	}

	@Override
	public List<ElementWrapper> load(int first, int pageSize, Map<String, SortMeta> sortBy, Map<String, FilterMeta> filterBy) {
		boolean isFilterDropdown = sortBy.values().stream().anyMatch(m -> "weUseAttributeInstead".equals(m.getField()));
		List<ElementWrapper> result = null;
		if (!isFilterDropdown) {
			result = getSampleDimensionElements().stream().filter(e -> filter(FacesContext.getCurrentInstance(), filterBy.values(), e))
					.collect(Collectors.toList());
		} else {
			result = getDimension().getExpandedSelection().getSelectedElementObjects().stream()
					.filter(e -> filter(FacesContext.getCurrentInstance(), filterBy.values(), e)).collect(Collectors.toList());
		}
		if (!sortBy.isEmpty()) {
			SortMeta meta = sortBy.values().stream().findFirst().orElse(null);
			if (meta != null && isFilterDropdown) { // hack for autocomplete controls
				sortBy = lastSortBy;
			} else {
				lastSortBy = sortBy;
			}
			if (!sortBy.isEmpty()) {
				List<Comparator<ElementWrapper>> comparators = sortBy.values().stream().map(o -> new LazySorter(o.getOrder())).collect(Collectors.toList());
				Comparator<ElementWrapper> cp = ComparatorUtils.chainedComparator(comparators); // from apache
				result.sort(cp);
			}
		}
		if (!isFilterDropdown) {
			updateRowKeys(result);
		}
		return result;
	}

	@Override
	public ElementWrapper getRowData(String rowKey) {
		ElementWrapper result = rowKeys.get(Long.parseLong(rowKey));
		return result;
	}

	@Override
	public String getRowKey(ElementWrapper row) {
		Object rowKey = row.getId();
		return rowKey == null ? null : String.valueOf(rowKey);
	}

	public List<String> getAreas() {
		return Arrays.asList(SELECT, MANAGE);
	}

	public String getActiveArea() {
		return activeArea;
	}

	public void setActiveArea(String activeArea) {
		this.activeArea = activeArea;
	}

	public SelectOneMenuListSelector<IAttribute> getAttributeSelectorTemplate() {
		return attributeSelectorTemplate;
	}

	public void setAttributeSelectorTemplate(SelectOneMenuListSelector<IAttribute> attributeSelectorTemplate) {
		this.attributeSelectorTemplate = attributeSelectorTemplate;
	}

	public Integer count() {
		return getSampleDimensionElements().size();
	}

}

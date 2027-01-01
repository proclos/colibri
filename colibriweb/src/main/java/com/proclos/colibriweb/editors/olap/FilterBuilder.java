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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.primefaces.PrimeFaces;
import org.primefaces.event.ReorderEvent;
import org.primefaces.event.SelectEvent;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.LazyDataModel;
import org.primefaces.model.SortMeta;

import com.proclos.colibriweb.editors.etl.EditComponent;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ElementAccess.Mode;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.LazyOlapTreeModel;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.joc.IAttribute;

public class FilterBuilder<T extends IDynamicAccess> extends LazyDataModel<ElementAccessUI> implements IElementAccessProvider {

	private static final Logger log = LogManager.getLogger(FilterBuilder.class);

	private List<ElementAccessUI> filters;
	private DynamicAccessUI<T> parent;
	private Long tmpFilterId = 0L;
	private EditComponent<ElementAccessUI> filterEdit;
	private ElementAccessUI selectedFilter;
	private LazyOlapTreeModel treeModel;

	public FilterBuilder(DynamicAccessUI<T> parent) {
		this.parent = parent;
		this.filters = new ArrayList<>();
		if (DynamicType.FILTER.equals(parent.getElement().getType())) {
			for (ElementAccess ea : parent.getElement().getElementFilters()) {
				ea.setId(getTmpFilterId());
				ElementAccessUI ea_ui = new ElementAccessUI(parent.getElement(), ea, this);
				filters.add(ea_ui);
			}
			if (filters.isEmpty()) {
				ElementAccess ea = buildDefaultFilter(null);
				ElementAccessUI ea_ui = new ElementAccessUI(parent.getElement(), ea, this);
				filters.add(ea_ui);
			}
			selectedFilter = filters.get(0);
		}
	}

	public ElementAccessUI getSelectedFilter() {
		return selectedFilter;
	}

	public void setSelectedFilter(ElementAccessUI selectedFilter) {
		this.selectedFilter = selectedFilter;
	}

	protected void applySelection(ElementWrapper selectedElement) {
		if (selectedFilter != null) {
			IAttribute attribute = parent.getDynamicDimension().getDimension().getAttributeByName(selectedFilter.getFilter().getAttribute());
			String value = selectedElement.toString(attribute, false);
			selectedFilter.setSourceFilterValue(value);
			selectedFilter.onFilterSearch();
			PrimeFaces.current().ajax().update(getParent().getPanel().getPanelPath() + ":filterEdit");
		}
	}

	public LazyOlapTreeModel getTreeModel() {
		if (treeModel == null) {
			try {
				DynamicDimension parentDynamicDimension = getParent().getDynamicDimension();
				treeModel = new LazyOlapTreeModel(parentDynamicDimension.getDimension());
				updateTreeModelAttributes();
				treeModel.setDoubleClickListener((OlapDataRow row) -> applySelection(row.getElementInfo(0).getElementWrapper()));
			} catch (Exception e) {
				log.warn("Filter tree not built: " + Errors.describe(e), e);
			}
		}
		return treeModel;
	}

	protected void updateTreeModelAttributes() {
		List<AttributePiece> attributeList = new ArrayList<>();
		AttributePiece noAttribute = new AttributePiece(null);
		AttributePiece predefined = new AttributePiece(parent.getAttributeSelector().getSelection().getName());
		AttributePiece context = null;
		if (selectedFilter != null) {
			context = new AttributePiece(selectedFilter.getFilter().getAttribute());
		}
		attributeList.add(noAttribute);
		if (context != null && context.getValue() != null) {
			attributeList.add(context);
		} else if (predefined.getValue() != null) {
			attributeList.add(predefined);
		}
		treeModel.getAttribute().setName("sourceSelection");
		treeModel.getAttribute().setValueList(attributeList);
		treeModel.updateAttribute();
	}

	public void onRowSelect(SelectEvent<ElementAccessUI> event) {
		selectedFilter = event.getObject();
		if (selectedFilter != null) {
			updateTreeModelAttributes();
			PrimeFaces.current().ajax().update(getParent().getPanel().getPanelPath() + ":searchTree:previewTree");
		}
	}

	public EditComponent<ElementAccessUI> getFilterEdit() {
		if (filterEdit == null) {
			filterEdit = new EditComponent<>(getFilters(), ElementAccessUI.class, 1, 99) {
				protected ElementAccessUI createNewItem() {
					ElementAccess ea = buildDefaultFilter(null);
					ea.setBlock(newItemBlock != null ? newItemBlock : lastBlock()); // "create" adds to the last block
					ElementAccessUI newItem = super.createNewItem();
					newItem.setParent(FilterBuilder.this);
					newItem.setOrigin(parent.getElement());
					newItem.setFilter(ea);
					selectedFilter = newItem;
					return newItem;
				}

				@Override
				protected void listChanged() {
					normalize(); // a deleted rule may have been the last of its block
					refresh();
				}
			};
		}
		return filterEdit;
	}

	// --- blocks: runs of rules; the rules of a block apply in order, the results of the blocks are united ---------

	private Integer newItemBlock; // the block of the rule being created, null: the last block

	private int lastBlock() {
		return filters.isEmpty() ? 0 : filters.get(filters.size() - 1).getFilter().getBlock();
	}

	public int getBlockCount() {
		return (int) filters.stream().map(f -> f.getFilter().getBlock()).distinct().count();
	}

	/** Adds a rule at the end of the given block. */
	public void createInBlock(int block) {
		if (!getFilterEdit().canCreateNewItem()) {
			return;
		}
		ElementAccessUI last = null;
		for (ElementAccessUI f : filters) {
			if (f.getFilter().getBlock() == block) {
				last = f;
			}
		}
		newItemBlock = block;
		try {
			if (last != null) {
				getFilterEdit().createAfter(last);
			} else {
				getFilterEdit().create();
			}
		} finally {
			newItemBlock = null;
		}
	}

	/** Adds a rule that starts a new block after the last one. */
	public void createBlock() {
		createInBlock(lastBlock() + 1);
	}

	/**
	 * A rule was dragged to another row. The table is backed by this model, not by a list, so PrimeFaces leaves
	 * the move to us. The rule joins the block it lands in: that of the rule now above it, or of the one below if
	 * it is first.
	 */
	public void onRowReorder(ReorderEvent event) {
		int from = event.getFromIndex();
		int to = event.getToIndex();
		if (from != to && from >= 0 && from < filters.size() && to >= 0 && to < filters.size()) {
			ElementAccessUI moved = filters.remove(from);
			filters.add(to, moved);
			ElementAccessUI neighbour = to > 0 ? filters.get(to - 1) : filters.size() > 1 ? filters.get(1) : moved;
			moved.getFilter().setBlock(neighbour.getFilter().getBlock());
		}
		normalize();
		refresh();
	}

	/** Rules in list order, blocks numbered 0, 1, 2 ... without gaps: every change of block along the list starts the next one. */
	private void normalize() {
		int block = -1;
		Integer previous = null;
		for (int i = 0; i < filters.size(); i++) {
			ElementAccess ea = filters.get(i).getFilter();
			if (previous == null || ea.getBlock() != previous) {
				block++;
			}
			previous = ea.getBlock();
			ea.setBlock(block);
			ea.setSortOrder(i);
		}
	}

	public Long getTmpFilterId() {
		return --tmpFilterId;
	}

	public void setTmpFilterId(Long tmpFilterId) {
		this.tmpFilterId = tmpFilterId;
	}

	protected ElementAccess buildDefaultFilter(ElementAccess init) {
		T element = getParent().getElement();
		ElementAccess ea;
		if (init == null) {
			ea = new ElementAccess();
		} else
			ea = init.copyOf();
		ea.setOperator(ElementAccess.Operator.equal);
		ea.setValue(null);
		ea.setMode(Mode.nodesToBases);
		ea.setId(getTmpFilterId());
		ea.setSortOrder(element.getElementFilters().size());
		element.getElementFilters().add(ea);
		getParent().handleFilterParent(ea);
		return ea;
	}

	public List<ElementAccessUI> getFilters() {
		return filters;
	}

	public void setFilters(List<ElementAccessUI> filters) {
		this.filters = filters;
	}

	public DynamicAccessUI<T> getParent() {
		return parent;
	}

	public void refresh() {
		parent.refresh(true);
	}

	@Override
	public void save(DynamicAccessUI<?> holder, boolean allowNameAutoUpdate) {
		IDynamicAccess element = holder.getElement();
		normalize();
		List<ElementAccess> list = new ArrayList<>();
		for (int i = 0; i < filters.size(); i++) {
			ElementAccessUI eui = filters.get(i);
			ElementAccess ea = eui.getFilter();
			ea.setSortOrder(i);
			list.add(ea);
		}
		element.getElementFilters().clear();
		element.getElementFilters().addAll(list);
		element.setScript(null);
	}

	@Override
	public String getRowKey(ElementAccessUI object) {
		return String.valueOf(object.getId());
	}

	@Override
	public ElementAccessUI getRowData(String rowKey) {
		Long id = Long.valueOf(rowKey);
		return getFilters().stream().filter(e -> e.getId().equals(id)).findFirst().orElse(null);
	}

	@Override
	public int count(Map<String, FilterMeta> filterBy) {
		return getFilters().size();
	}

	@Override
	public List<ElementAccessUI> load(int first, int pageSize, Map<String, SortMeta> sortBy, Map<String, FilterMeta> filterBy) {
		return getFilters();
	}

}

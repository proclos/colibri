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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ElementAccess.Logic;
import com.proclos.colibriweb.entity.olap.ElementAccess.Mode;
import com.proclos.colibriweb.entity.olap.ElementAccess.Operator;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;

public class ElementAccessUI {

	private boolean expanded = false;
	private String name;
	private ElementAccess filter;
	private IDynamicAccess origin = null;
	private FilterBuilder<?> parent = null;
	private String sourceFilterValue;

	private SelectOneMenuListSelector<String> attributeSelector;
	private SelectOneMenuListSelector<Operator> searchSelector;
	private SelectOneMenuListSelector<Mode> modeSelector;
	private SelectOneMenuListSelector<Logic> acceptSelector;

	public ElementAccessUI() {
	}

	public ElementAccessUI(IDynamicAccess de, ElementAccess ea, FilterBuilder<?> parent) {
		this.setFilter(ea);
		this.origin = de;
		this.parent = parent;
		this.sourceFilterValue = ea.getValue();
	}

	/** The rule's block, for the table's header rows. */
	public int getBlock() {
		return getFilter().getBlock();
	}

	public void onFilterSearch() {

		// --- init vars -------------------------------
		if (StringUtils.isAllBlank(getSourceFilterValue()))
			getFilter().setValue(null);
		else
			getFilter().setValue(getSourceFilterValue());
		refresh();
	}

	public void onFilterAttributeChanged() {
		String newAttribute = getAttributeSelector().getSelection();
		getFilter().setAttribute(newAttribute);
		refresh();
	}

	public void onFilterOperatorChanged() {

		Operator newOperator = getSearchSelector().getSelection();
		getFilter().setOperator(newOperator);

		if (Operator.isEmpty.equals(newOperator)) {
			getFilter().setValue(null);
		}

		refresh();
	}

	public void onFilterModeChanged() {
		Mode newMode = getModeSelector().getSelection();
		getFilter().setMode(newMode);

		refresh();
	}

	public void onFilterLogicChanged() {

		Logic newLogic = getAcceptSelector().getSelection();
		getFilter().setAccept(newLogic);

		refresh();
	}

	public void toggleIgnoreCase() {

		// --- toggle ignoreCase -----------------------
		filter.setIgnoreCase(!filter.getIgnoreCase());
		refresh();
	}

	public void activate() {
		filter.setActive(true);
		select();
		parent.refresh();
	}

	public void deactivate() {
		filter.setActive(false);
		parent.refresh();
	}

	public void refresh() {
		parent.refresh();
	}

	public boolean isExpanded() {
		return expanded;
	}

	public void setExpanded(boolean expanded) {
		this.expanded = expanded;
		parent.refresh();
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public ElementAccess getFilter() {
		return filter;
	}

	public void setFilter(ElementAccess filter) {
		this.filter = filter;
	}

	public SelectOneMenuListSelector<String> getAttributeSelector() {
		if (attributeSelector == null) {
			List<String> availableAttributes = new ArrayList<>();
			availableAttributes.addAll(parent.getParent().getDynamicDimension().getAvailableAttributes(false, false));
			attributeSelector = new SelectOneMenuListSelector<String>(new ArrayList<>(), availableAttributes);
			attributeSelector.getSelectionList().add(getFilter().getAttribute());
			attributeSelector.setSelectCallback(() -> onFilterAttributeChanged());
		}
		return attributeSelector;
	}

	public void setAttributeSelector(SelectOneMenuListSelector<String> attributeSelector) {
		this.attributeSelector = attributeSelector;
	}

	public SelectOneMenuListSelector<Operator> getSearchSelector() {
		if (searchSelector == null) {
			searchSelector = new SelectOneMenuListSelector<Operator>(new ArrayList<>(), Arrays.asList(Operator.values()));
			searchSelector.getSelectionList().add(getFilter().getOperator());
			searchSelector.setSelectCallback(() -> onFilterOperatorChanged());
		}
		return searchSelector;
	}

	public void setSearchSelector(SelectOneMenuListSelector<Operator> searchSelector) {
		this.searchSelector = searchSelector;
	}

	public SelectOneMenuListSelector<Mode> getModeSelector() {
		if (modeSelector == null) {
			modeSelector = new SelectOneMenuListSelector<Mode>(new ArrayList<>(), Arrays.asList(Mode.values()));
			modeSelector.getSelectionList().add(getFilter().getMode());
			modeSelector.setSelectCallback(() -> onFilterModeChanged());
		}
		return modeSelector;
	}

	public void setModeSelector(SelectOneMenuListSelector<Mode> modeSelector) {
		this.modeSelector = modeSelector;
	}

	public SelectOneMenuListSelector<Logic> getAcceptSelector() {
		if (acceptSelector == null) {
			acceptSelector = new SelectOneMenuListSelector<Logic>(new ArrayList<>(), Arrays.asList(Logic.values()));
			acceptSelector.getSelectionList().add(getFilter().getAccept());
			acceptSelector.setSelectCallback(() -> onFilterLogicChanged());
		}
		return acceptSelector;
	}

	public void setAcceptSelector(SelectOneMenuListSelector<Logic> acceptSelector) {
		this.acceptSelector = acceptSelector;
	}

	public String getSourceFilterValue() {
		return sourceFilterValue;
	}

	public void setSourceFilterValue(String sourceFilterValue) {
		this.sourceFilterValue = sourceFilterValue;
	}

	public IDynamicAccess getOrigin() {
		return origin;
	}

	public void setOrigin(IDynamicAccess origin) {
		this.origin = origin;
	}

	public FilterBuilder<?> getParent() {
		return parent;
	}

	public void setParent(FilterBuilder<?> parent) {
		this.parent = parent;
	}

	public void select() {
		parent.setSelectedFilter(this);
	}

	public Long getId() {
		return filter.getId();
	}
}

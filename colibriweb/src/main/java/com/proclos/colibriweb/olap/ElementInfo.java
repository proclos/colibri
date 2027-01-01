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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.IcuCollationUtil;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

public class ElementInfo implements ITreeFilterable, Comparable<ElementInfo> {

	private static final Logger log = LogManager.getLogger(ElementInfo.class);
	protected ElementWrapper wrapper;
	protected boolean isLeaf;
	protected boolean isExpanded;
	protected boolean isPlaceholder;
	protected Integer level;
	private DynamicDimension dimWrapper;
	private IAttribute attribute;
	private boolean visible = true;
	private boolean selected = false;
	private boolean expandMultiColumn = true;
	private Integer columnCount = null;
	private Integer colId = 0;
	private boolean isAttributeColumn = false;

	private String formatPattern;
	private SelectOneMenuListSelector<CellFormat> measureFormatSelector = null;

	public ElementInfo(ElementWrapper wrapper, IAttribute attribute, boolean isLeaf, boolean isExpanded, boolean isPlaceholder, DynamicDimension dimWrapper) {
		this.wrapper = wrapper;
		this.attribute = attribute;
		this.isLeaf = isLeaf;
		this.isExpanded = isExpanded;
		this.isPlaceholder = isPlaceholder;
		this.dimWrapper = dimWrapper;
	}

	public ElementInfo(ElementWrapper wrapper, IAttribute attribute) {
		this(wrapper, attribute, wrapper.getElement().getChildCount() == 0, false, false, null);
	}

	public ElementWrapper getElementWrapper() {
		return wrapper;
	}

	public IAttribute getAttribute() {
		if (attribute != null) {
			return attribute;
		}
		if (dimWrapper != null) {
			return dimWrapper.getSelectionHandler().getAttribute();
		}
		return null;
	}

	public IElement getElement() {
		return wrapper != null ? wrapper.getElement() : null;
	}

	public String getPath() {
		return wrapper != null ? wrapper.getStringPath() : null;
	}

	public boolean isLeaf() {
		return isLeaf;
	}

	public void setLeaf(boolean isLeaf) {
		this.isLeaf = isLeaf;
	}

	public boolean isExpanded() {
		return isExpanded;
	}

	public void setExpanded(boolean isExpanded) {
		this.isExpanded = isExpanded;
	}

	public boolean isPlaceHolder() {
		return isPlaceholder;
	}

	public void setPlaceholder(boolean isPlaceholder) {
		this.isPlaceholder = isPlaceholder;
	}

	public ElementInfo getSuccessor() {
		ElementInfo info = new ElementInfo(this.wrapper, this.attribute, this.isLeaf, this.isExpanded, true, dimWrapper);
		return info;
	}

	public ElementInfo copyOf() {
		ElementInfo info = new ElementInfo(this.wrapper, this.attribute, this.isLeaf, this.isExpanded, this.isPlaceholder, this.dimWrapper);
		info.setLevel(this.getLevel());
		info.setExpandMultiColumn(this.isExpandMultiColumn());
		info.isAttributeColumn = this.isAttributeColumn;
		return info;
	}

	public ElementInfo getAttributeInfo() {
		ElementInfo info = new ElementInfo(this.wrapper, this.attribute, true, false, this.isPlaceholder, dimWrapper);
		info.setLevel(this.getLevel());
		info.setExpandMultiColumn(this.isExpandMultiColumn());
		info.isAttributeColumn = true;
		return info;
	}

	public Long getPaloId() {
		return wrapper != null ? wrapper.getPaloElementId() : null;
	}

	public Integer getLevel() {
		if (level == null) {
			level = wrapper != null ? wrapper.getPath().length - 1 : 0;
		}
		return level;
	}

	public void setLevel(Integer level) {
		this.level = level;
	}

	public Long getDimensionId() {
		return dimWrapper != null ? dimWrapper.getDimension().getId() : null;
	}

	public String toString(IAttribute attribute, boolean fallbackToId) {
		if (getElement() == null) {
			return getDimWrapper() != null ? getDimWrapper().getDimension().getFriendlyName() : ""; // fallback to dimension name if element is null
		}
		if (attribute != null) {
			try {
				String value = attribute.evaluate(getElement(), fallbackToId).toString();
				// where the name stands in for a missing attribute value, the element's label does
				return value.equals(getElement().getName()) ? ElementLabel.of(getElement()) : value;
			} catch (Exception e) {
				// no attribute value: the fallback below
			}
		}
		return ElementLabel.of(getElement()); // fallback if attribute is null or error occurs on attribute evaluation
	}

	public String toString(IAttribute attribute) {
		return toString(attribute, true);
	}

	@Override
	public String toString() {
		return toString(attribute);
	}

	public DynamicDimension getDimWrapper() {
		return dimWrapper;
	}

	public void setDimWrapper(DynamicDimension dimWrapper) {
		this.dimWrapper = dimWrapper;
	}

	@Override
	public boolean isVisible() {
		return visible;
	}

	@Override
	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	/** What the table shows for this element: its labels, blank in a placeholder (the repeated coordinates of follow-up rows). */
	public List<String> getDisplayData() {
		List<String> labels = getLabels();
		return dimWrapper != null && isPlaceHolder() ? Collections.nCopies(labels.size(), "") : labels;
	}

	/** The label of this column: of the element's labels the one at {@link #getColId()}; also for a placeholder. */
	public String getLabel() {
		List<String> labels = getLabels();
		return colId < labels.size() ? labels.get(colId) : "";
	}

	/** The labels of the element's columns, one per attribute column; for a placeholder too. */
	public List<String> getLabels() {
		List<String> data = new ArrayList<>();
		if (getAttribute() != null && isExpandMultiColumn()) {
			if (getElement() == null) {
				if (getAttribute().isMultiColumn() || dimWrapper == null) {
					data.addAll(getAttribute().getAttributeDisplayList());
				} else {
					data.add(dimWrapper.getFriendlyName());
				}
			} else {
				List<String> values = getAttribute().evaluateList(getElement());
				if (values.size() == 1 && values.get(0) != null && values.get(0).equals(getElement().getName())) {
					data.add(ElementLabel.of(getElement())); // as toString: the label where the name would stand
				} else {
					data.addAll(values);
				}
			}
		} else {
			data.add(toString(getAttribute(), true));
		}
		return data;
	}

	public boolean isSelected() {
		return selected;
	}

	public void setSelected(boolean selected) {
		this.selected = selected;
	}

	@Override
	public int compareTo(ElementInfo o) {
		IAttribute _ia = getAttribute();
		return IcuCollationUtil.compare(toString(_ia, false), o.toString(_ia, false));
	}

	public String getFormatPattern() {
		if (formatPattern == null) {
			try {
				formatPattern = (String) getElement().getAttributeValue(DimensionMetadataUtil.ATT_MEASUREFORMAT);
			} catch (JocException e) {
			}
		}
		return formatPattern;
	}

	public void setFormatPattern(String formatPattern) {
		getElementWrapper().getElement().setAttributeValue(DimensionMetadataUtil.ATT_MEASUREFORMAT, formatPattern);
		this.formatPattern = formatPattern;
	}

	public void onFormatChanged() {
		try {
			CellFormat selectedMeasureFormat = getMeasureFormatSelector().getSelection();
			setFormatPattern(selectedMeasureFormat.getRawPattern());
		} catch (Exception e) {
			log.warn("Number format not applied: " + Errors.describe(e), e);
		}
	}

	public SelectOneMenuListSelector<CellFormat> getMeasureFormatSelector() {
		if (measureFormatSelector == null) {
			List<CellFormat> selectionList = new ArrayList<CellFormat>();
			List<CellFormat> selectionRoot = new ArrayList<>(ViewFormats.getInstance().getFormats());
			selectionList.add(ViewFormats.getInstance().getCellFormat(getFormatPattern()));
			measureFormatSelector = new SelectOneMenuListSelector<>(selectionList, selectionRoot);
			measureFormatSelector.setSelectCallback(() -> onFormatChanged());
		}
		return measureFormatSelector;
	}

	public void setMeasureFormatSelector(SelectOneMenuListSelector<CellFormat> measureFormatSelector) {
		this.measureFormatSelector = measureFormatSelector;
	}

	public boolean isExpandMultiColumn() {
		return expandMultiColumn;
	}

	public void setExpandMultiColumn(boolean expandMultiColumn) {
		this.expandMultiColumn = expandMultiColumn;
	}

	public Integer getColumnCount() {
		if (columnCount == null) {
			columnCount = isExpandMultiColumn() && getAttribute() != null ? getAttribute().getAttributeDisplayList().size() : 1;
		}
		return columnCount;
	}

	public Integer getColId() {
		return colId;
	}

	public void setColId(Integer colId) {
		this.colId = colId;
	}

	public void reset() {
		columnCount = null;
		formatPattern = null;
	}

	public boolean isAttributeColumn() {
		return isAttributeColumn;
	}
}

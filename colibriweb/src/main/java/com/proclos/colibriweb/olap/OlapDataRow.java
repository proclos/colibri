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

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.ICellMarkup;
import com.proclos.joc.IElement;

public class OlapDataRow extends DataRow {

	private List<CellContent> rawValues;
	private ElementInfo[] elementInfo;
	private Map<Integer, ElementInfo> multiColumnInfo = null;

	public boolean isAction(int i) {
		ElementInfo info = getElementInfo(i);
		if (info != null) {
			return !info.isLeaf();
		}
		return false;
	}

	public boolean isExpanded(int i) {
		ElementInfo info = getElementInfo(i);
		if (info != null) {
			return info.isExpanded();
		}
		return false;
	}

	public boolean isData(int i) {
		return elementInfo == null || i >= getMultiColumnInfo().size();
	}

	public int getLevel(int i) {
		ElementInfo info = getElementInfo(i);
		if (info != null) {
			return info.getLevel();
		}
		return 0;
	}

	public boolean isPlaceholder(int i) {
		ElementInfo info = getElementInfo(i);
		if (info != null) {
			return info.isPlaceHolder();
		}
		return false;
	}

	public IElement getElement(int i) {
		ElementInfo info = getElementInfo(i);
		if (info != null) {
			return info.getElement();
		}
		return null;
	}

	public Double getRawValue(int i) {
		if (rawValues != null && i >= 0 && i < rawValues.size()) {
			return rawValues.get(i).getValue();
		}
		return null;
	}

	public DecimalFormat getFormat(int i) {
		if (rawValues != null && i >= 0 && i < rawValues.size()) {
			return rawValues.get(i).getFormat();
		}
		return null;
	}

	public ICellMarkup getMarkup(int i) {
		if (i < 0) {
			return null;
		}
		CellContent c = getCellContent(i - getRawDataOffset());
		return c != null ? c.getMarkup() : null;
	}

	public CellContent getCellContent(int i) {
		if (rawValues != null && i >= 0 && i < rawValues.size()) {
			CellContent c = rawValues.get(i);
			return c;
		}
		return null;
	}

	public int getRawDataOffset() {
		return (getData() != null && rawValues != null) ? getData().length - rawValues.size() : 0;
	}

	/** The number of cell values: 0 in a column header row. */
	public int getRawValueCount() {
		return rawValues != null ? rawValues.size() : 0;
	}

	public void setRawValues(List<CellContent> rawValues) {
		this.rawValues = rawValues;
	}

	protected Map<Integer, ElementInfo> getMultiColumnInfo() {
		if (elementInfo == null) {
			return new LinkedHashMap<>();
		}
		if (multiColumnInfo == null) {
			multiColumnInfo = new LinkedHashMap<>();
			int shift = 0;
			for (int j = 0; j < elementInfo.length; j++) {
				ElementInfo info = elementInfo[j];
				multiColumnInfo.put(j + shift, info);
				for (int k = 1; k < info.getColumnCount(); k++) {
					ElementInfo attributeInfo = info.getAttributeInfo();
					attributeInfo.setLevel(0);
					attributeInfo.setColId(k);
					multiColumnInfo.put(j + shift + k, attributeInfo);
				}
				shift += info.getColumnCount() - 1;
			}
		}
		return multiColumnInfo;
	}

	public ElementInfo getElementInfo(Integer i) {
		Map<Integer, ElementInfo> multiColumnInfo = getMultiColumnInfo();
		return multiColumnInfo.get(i);
	}

	public void setElementInfo(ElementInfo[] elementInfo) {
		this.elementInfo = new ElementInfo[elementInfo.length];
		for (int i = 0; i < elementInfo.length; i++) { // clone elementInfo to make sure we have our own copy, which can be modified independently.
			this.elementInfo[i] = elementInfo[i].copyOf();
		}
	}

	public Element toXML() {
		Element row = new Element("row");
		for (int i = 0; i < size(); i++) {
			Element column = new Element("column");
			row.addContent(column);
			ElementInfo info = getElementInfo(i);
			if (info != null) {
				column.setAttribute("expanded", String.valueOf(info.isExpanded()));
				column.setAttribute("display", String.valueOf(!info.isPlaceHolder()));
				column.setAttribute("level", String.valueOf(info.getLevel()));
				column.setAttribute("dimId", String.valueOf(info.getDimensionId()));
				column.setAttribute("leaf", String.valueOf(info.isLeaf()));
			}
			column.setAttribute("data", getData()[i]);
			if (isData(i)) {
				column.setAttribute("raw", String.valueOf(getRawValue(i - getRawDataOffset())));
			}
		}
		return row;
	}

	public OlapDataRow copyOf() {
		OlapDataRow r = new OlapDataRow();
		r.setData(this.getData());
		if (this.elementInfo != null) {
			r.setElementInfo(this.elementInfo);
		}
		r.setHeader(headerColumns);
		r.setId(getId());
		r.setRawValues(this.rawValues);
		r.multiColumnInfo = this.multiColumnInfo;
		return r;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((getId() == null) ? 0 : getId().hashCode());
		return result;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (obj == null)
			return false;
		if (getClass() != obj.getClass())
			return false;
		OlapDataRow other = (OlapDataRow) obj;
		if (getId() == null) {
			if (other.getId() != null)
				return false;
		} else if (!getId().equals(other.getId()))
			return false;
		return true;
	}

	public String getStyle(String property) {
		HeaderColumn col = headerColumns.get(property);
		switch (col.getRole()) {
		case COLUMN:
			return getElementInfo(col.getId()) == null ? "data" : "header " + col.getName();
		default: {
			ElementInfo info = getElementInfo(col.getId());
			if (info != null && info.getElement() == null) {
				return Arrays.stream(elementInfo).anyMatch(e -> e.equals(info)) ? "header" : "attribute";
			}
			return "";
		}
		}
	}

	public String toString() {
		try {
			return XMLUtil.jdomToString(toXML());
		} catch (Exception e) {
			return super.toString();
		}
	}

	public void initFromInfo() {
		if (getData() != null) {
			return;
		} else {
			List<String> displayData = new ArrayList<>();
			if (elementInfo != null) {
				for (ElementInfo info : elementInfo) {
					displayData.addAll(info.getDisplayData());
				}
			}
			if (rawValues != null) {
				for (CellContent c : rawValues) {
					displayData.add(CellsUtil.getFormattedValue(c.getValue(), c.getFormat()));
				}
			}
			setData(displayData.toArray(new String[displayData.size()]));
		}
	};

	public String getRowStyle() {
		if (isSum()) {
			return "sum-row";
		}
		for (int i = 0; i < elementInfo.length; i++) {
			if (isPlaceholder(i)) {
				return "placeholder-row";
			}
		}
		return "";
	}

	public void resetInfo() {
		for (ElementInfo info : elementInfo) {
			info.reset();
		}
		setData(null);
		multiColumnInfo = null;
	}

	public ElementInfo[] getDimensionElementInfos() {
		return elementInfo;
	}

	public Integer translateDimensionCoordinate(Integer dimIndex) {
		Integer target = 0;
		if (dimIndex == 0) {
			return 0;
		}
		for (int i = 0; i < elementInfo.length && i < dimIndex; i++) {
			ElementInfo info = elementInfo[i];
			target = target + info.getColumnCount();
		}
		return target;
	}

	public boolean isSum() {
		return elementInfo == null;
	}
}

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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;

import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.joc.IAttributeManager;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class SyntheticAttribute extends Attribute {

	private Long id;
	private List<AttributePiece> valueList = null;
	private IAttributeManager dimension;
	private boolean multiColumn;
	private String delimiter = " ";
	private String label;

	private Map<String, Tuple<SimpleDateFormat, SimpleDateFormat>> dateFormatMap = new HashMap<>();

	public SyntheticAttribute() {
	}

	public SyntheticAttribute(Long id, String name, List<AttributePiece> vals, IAttributeManager dimension, boolean multiColumn, String delimiter) {
		setName(name);
		setType(ElementType.ELEMENT_DYNAMIC);
		this.id = id;
		this.multiColumn = multiColumn;
		this.dimension = dimension;
		if (delimiter != null && !delimiter.isEmpty()) {
			this.delimiter = delimiter;
		}
		setValueList(vals);
	}

	public void setMulticolumn(boolean multiColumn) {
		this.multiColumn = multiColumn;
	}

	public void setDelimter(String delimter) {
		this.delimiter = delimter;
	}

	/**
	 * The pieces, and with them the date formats of those that have one. A piece whose input or output format is not a
	 * date pattern shows its value as it is ({@link #invalidDateFormats} names such patterns).
	 */
	public void setValueList(List<AttributePiece> vals) {
		this.valueList = vals;
		dateFormatMap.clear();
		for (AttributePiece ts : vals) {
			if (ts.getDateInputFormat() != null || ts.getDateOutputFormat() != null) {
				SimpleDateFormat inputFormat = dateFormat(ts.getDateInputFormat(), "yyyy-MM-dd", null);
				SimpleDateFormat outputFormat = dateFormat(ts.getDateOutputFormat(), "dd.MM.yyyy", null);
				if (inputFormat != null && outputFormat != null) {
					dateFormatMap.put(ts.getValue(), new Tuple<>(inputFormat, outputFormat));
				}
			}
		}
	}

	/** The pieces' date formats that are not date patterns, each with the reason; empty if all are. */
	public static List<String> invalidDateFormats(List<AttributePiece> pieces) {
		List<String> invalid = new ArrayList<>();
		for (AttributePiece ts : pieces) {
			dateFormat(ts.getDateInputFormat(), null, invalid);
			dateFormat(ts.getDateOutputFormat(), null, invalid);
		}
		return invalid;
	}

	/** The format of the pattern (the default pattern if it is null), null if it is not a date pattern. */
	private static SimpleDateFormat dateFormat(String pattern, String defaultPattern, List<String> invalid) {
		if (pattern == null && defaultPattern == null) {
			return null;
		}
		try {
			return new SimpleDateFormat(pattern != null ? pattern : defaultPattern);
		} catch (IllegalArgumentException e) {
			if (invalid != null) {
				invalid.add("'" + pattern + "' (" + e.getMessage() + ")");
			}
			return null;
		}
	}

	private String tryParseDate(String value, String attribute) {
		Tuple<SimpleDateFormat, SimpleDateFormat> dateFormats = dateFormatMap.get(attribute);
		if (dateFormats != null) {
			try {
				Date d = dateFormats.getFirst().parse(value);
				return dateFormats.getSecond().format(d);
			} catch (Exception e) {
				// not a date in this format: the value as it is
			}
		}
		return value;
	}

	/**
	 * A piece's value as a key that sorts in time order, if the piece has a date format and the value is a date in
	 * its input format: the instant in ISO form. A missing or unreadable value stays as it is, so such rows sort by
	 * their text, together and apart from the dated ones (an empty value first).
	 */
	private String dateSortKey(String value, String attribute) {
		Tuple<SimpleDateFormat, SimpleDateFormat> dateFormats = dateFormatMap.get(attribute);
		if (dateFormats != null && value != null && !value.isEmpty()) {
			try {
				return dateFormats.getFirst().parse(value).toInstant().toString();
			} catch (Exception e) {
				// not a date: the value as sort key
			}
		}
		return value;
	}

	/**
	 * The one label of an element: the values of the visible pieces in their order, joined by the delimiter. A piece
	 * without a value for this element is left out; if no piece's attribute has one, the label is the element's name.
	 */
	public Object evaluate(IElement element, boolean fallbackToId) {
		List<String> values = new ArrayList<>();
		boolean visible = false;
		boolean hasAttribute = false;
		for (AttributePiece piece : valueList) {
			if (!piece.isVisible()) {
				continue;
			}
			visible = true;
			String attribute = piece.getValue();
			if (attribute == null || attribute.isEmpty()) { // the element's own name
				values.add(tryParseDate(element.getName(), attribute));
				continue;
			}
			String value = attributeValue(element, attribute);
			if (value != null) {
				hasAttribute = true;
				values.add(tryParseDate(value, attribute));
			}
		}
		if (!visible) {
			return "";
		}
		if (!hasAttribute) {
			return tryParseDate(element.getName(), null);
		}
		return String.join(delimiter, values);
	}

	/** An attribute's value for the element, null if the dimension has no such attribute or the value is blank. */
	private String attributeValue(IElement element, String attribute) {
		IAttribute a = dimension.getAttributeByName(attribute);
		if (a == null || a.toString().isEmpty()) {
			return null;
		}
		try {
			Object value = a.evaluate(element, false);
			return value == null || value.toString().trim().isEmpty() ? null : value.toString();
		} catch (Exception e) {
			return null;
		}
	}

	public List<String> evaluateList(IElement element) {
		return columnValues(element, false);
	}

	/**
	 * The values to sort rows by, one per column as {@link #evaluateList(IElement)}: a piece with a date format gives
	 * its date in a form that sorts in time order, whatever its output format shows ("31.10.2026" would sort after
	 * "01.11.2026" as text); every other piece gives what it shows.
	 */
	public List<String> evaluateSortList(IElement element) {
		return columnValues(element, true);
	}

	private List<String> columnValues(IElement element, boolean sortKeys) {
		if (isMultiColumn()) {

			List<String> ret = new ArrayList<>();
			boolean fallbackToId = true;

			for (AttributePiece ts : valueList) {

				if (ts.getValue() == null || ts.getValue().isEmpty()) {
					ret.add(sortKeys ? dateSortKey(element.getName(), ts.getValue()) : tryParseDate(element.getName(), ts.getValue()));
					fallbackToId = false;
				} else {
					IAttribute aValue = dimension.getAttributeByName(ts.getValue());
					if (aValue == null || aValue.toString().isEmpty()) {
						ret.add("");
					} else {
						List<String> values = aValue.evaluateList(element, fallbackToId);
						values.forEach(v -> ret.add(sortKeys ? dateSortKey(v, ts.getValue()) : tryParseDate(v, ts.getValue())));
						fallbackToId = false;
					}
				}
			}
			return ret;
		} else {
			return super.evaluateList(element);
		}
	}

	public Object evaluateList(IElement element, String name) {
		List<String> result = evaluateList(element);
		if (result.size() == getAttributeDisplayList().size()) {
			return result.get(getAttributeDisplayList().indexOf(name));
		} else {
			return result.get(0); // no attributes set at all. Default value is in first column.
		}
	}

	public List<String> getAttributeDisplayList() {
		if (isMultiColumn()) {
			return valueList.stream().map(ts -> StringUtils.isAllBlank(ts.getDisplayName()) ? dimension.getFriendlyName() : ts.getDisplayName())
					.collect(Collectors.toList());
		} else {
			return super.getAttributeDisplayList();
		}
	}

	public List<String> getAttributeValueList() {
		if (isMultiColumn()) {
			return valueList.stream().map(ts -> ts.getValue()).collect(Collectors.toList());
		} else {
			return super.getAttributeValueList();
		}
	}

	public Boolean isFile(Integer index) {
		List<String> values = getAttributeValueList();
		if (index < values.size()) {
			IAttribute aValue = dimension.getAttributeByName(values.get(index));
			if (aValue == null || aValue.toString().isEmpty())
				return false;
			return aValue.isFile();
		} else
			return false;
	}

	public String getFileType(Integer index) {
		if (!isFile(index)) {
			return null;
		} else {
			List<String> values = getAttributeValueList();
			IAttribute aValue = dimension.getAttributeByName(values.get(index));
			if (aValue == null || aValue.toString().isEmpty())
				return null;
			String type = aValue.getName().substring(2, aValue.getName().length() - 2);
			return "File".equalsIgnoreCase(type) ? "pdf" : type;
		}
	}

	public boolean isMultiColumn() {
		return multiColumn;
	}

	public void setMultiColumn(boolean multiColumn) {
		this.multiColumn = multiColumn;
	}

	@Override
	public Long getId() {
		return id;
	}

	public void setVisible(int index, boolean visibility) {
		valueList.get(index).setVisible(visibility);
	}

	@Override
	public List<String> getMultiColumnNames() {
		return valueList.stream().map(ts -> ts.getValue()).collect(Collectors.toList());
	}

	@Override
	public String getLabel() {
		return label != null ? label : getName();
	}

	public void setLabel(String label) {
		this.label = label;
	}

}

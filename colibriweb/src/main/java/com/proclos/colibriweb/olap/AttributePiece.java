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
import java.util.List;

import com.proclos.colibriweb.entity.ICopyable;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;

/**
 * One piece of a composite attribute ({@link SyntheticAttribute}, stored by ManagedAttribute): an attribute of the
 * dimension, or with an empty value the element's own name, with its column header and date formats.
 */
public class AttributePiece implements ICopyable<AttributePiece> {

	private Integer id;
	/** The attribute's name; null or empty: the element's name. */
	private String value = null;
	private String label = null;
	private String dateInputFormat = null;
	private String dateOutputFormat = null;
	private boolean visible = true;

	private SelectOneMenuListSelector<String> attributeSelector = null;

	/** The piece a new composite attribute starts with: the element's name. */
	public static AttributePiece elementPiece(List<String> availableAttributes) {
		AttributePiece ts = new AttributePiece();
		ts.setId(0);
		ts.setLabel("Element");
		List<String> chooseRoot = new ArrayList<String>(availableAttributes);
		ts.setAttributeSelector(new SelectOneMenuListSelector<String>(ts.getValue(), chooseRoot));
		return ts;
	}

	public AttributePiece() {
	}

	public AttributePiece(String value) {
		this.value = value;
	}

	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
	}

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public String getDateInputFormat() {
		return dateInputFormat;
	}

	public void setDateInputFormat(String dateInputFormat) {
		this.dateInputFormat = dateInputFormat;
	}

	public String getDateOutputFormat() {
		return dateOutputFormat;
	}

	public void setDateOutputFormat(String dateOutputFormat) {
		this.dateOutputFormat = dateOutputFormat;
	}

	public String getDisplayName() {
		return label != null ? label : value;
	}

	@Override
	public AttributePiece copyOf() {
		return copyOf(new AttributePiece());
	}

	@Override
	public <S extends AttributePiece> S copyOf(S copy) {
		copy.setValue(getValue());
		copy.setLabel(getLabel());
		copy.setDateInputFormat(getDateInputFormat());
		copy.setDateOutputFormat(getDateOutputFormat());
		copy.setAttributeSelector(getAttributeSelector().copyOf());
		return copy;
	}

	public SelectOneMenuListSelector<String> getAttributeSelector() {
		return attributeSelector;
	}

	public void setAttributeSelector(SelectOneMenuListSelector<String> attributeSelector) {
		this.attributeSelector = attributeSelector;
	}

	public boolean isVisible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	public Integer getId() {
		return id;
	}

	public void setId(Integer id) {
		this.id = id;
	}

}

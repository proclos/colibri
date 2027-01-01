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

package com.proclos.etl.core.node.tree;

import java.util.Arrays;
import java.util.List;

import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class ElementAttribute extends Attribute {

	private String displayName;
	private String label;

	public ElementAttribute() {
		super(null, ElementType.ELEMENT_CONSOLIDATED);
	}

	public ElementAttribute(String label, String displayName) {
		super(null, ElementType.ELEMENT_CONSOLIDATED);
		this.displayName = displayName;
		this.label = label;
	}

	public Object evaluate(IElement element, boolean fallbackToId) {
		return element != null ? element.getName() : "";
	}

	public List<String> getAttributeDisplayList() {
		return Arrays.asList(displayName);
	}

	public List<String> getAttributeValueList() {
		return Arrays.asList(displayName);
	}

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public String getDisplayName() {
		return displayName;
	}

	public void setDisplayName(String displayName) {
		this.displayName = displayName;
	}

	@Override
	public String getKey() {
		return label;
	}

}

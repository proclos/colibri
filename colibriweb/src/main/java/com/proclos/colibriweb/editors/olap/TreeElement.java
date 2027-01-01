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

import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

public class TreeElement extends ElementWrapper {

	IAttribute attribute;
	private DynamicDimension dimension;

	public TreeElement(IElement element, IAttribute atr, DynamicDimension dim) {
		this.setElement(element);
		this.attribute = atr;
		this.setDimension(dim);
	}

	public String toString() {
		IAttribute att = attribute;
		if (dimension != null)
			att = dimension.getSelectionHandler().getAttribute();
		return toString(att);
	}

	public DynamicDimension getDimension() {
		return dimension;
	}

	public void setDimension(DynamicDimension dimension) {
		this.dimension = dimension;
	}

	public IAttribute getAttribute() {
		return attribute;
	}
}

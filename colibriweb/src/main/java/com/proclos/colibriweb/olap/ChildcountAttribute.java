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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IElement;

public class ChildcountAttribute extends Attribute {

	private DynamicDimension dimension;
	private List<ElementWrapper> selectedElements;
	private Map<IElement, Integer> results;

	public ChildcountAttribute(DynamicDimension dimensionWrapper) {
		this.dimension = dimensionWrapper;
		setName(DimensionMetadataUtil.ATT_CHILDREN.getName());
		this.selectedElements = new ArrayList<>(dimensionWrapper.getSelectionHandler().getSelectedElementObjects());
	}

	private void calculateResults() {
		this.selectedElements = new ArrayList<>(dimension.getSelectionHandler().getSelectedElementObjects());
		results = new HashMap<>();
		Map<String, Integer> lookup = new HashMap<>();
		for (ElementWrapper w : selectedElements) {
			String parentPath = w.getParentStringPath();
			Integer count = lookup.getOrDefault(parentPath, 0) + 1;
			lookup.put(parentPath, count);
		}
		for (ElementWrapper w : selectedElements) {
			results.put(w.getElement(), lookup.getOrDefault(w.getStringPath(), 0));
		}
	}

	public Object evaluate(IElement element, boolean fallbackToId) {
		if (results == null || !selectedElements.equals(dimension.getSelectionHandler().getSelectedElementObjects())) {
			calculateResults();
		}
		Integer value = results.get(element) != null ? results.get(element) : element.getChildCount();
		return (element.getChildCount() > 0 && value > 0) ? "(" + value + ")" : "";
	}

}

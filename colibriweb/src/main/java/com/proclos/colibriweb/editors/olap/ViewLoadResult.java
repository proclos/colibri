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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.collections4.ListUtils;
import org.jdom2.Element;

import com.proclos.colibriweb.olap.DynamicDimension;

public class ViewLoadResult {
	public List<DynamicDimension> filterDimensions = new ArrayList<>();
	public List<DynamicDimension> passiveDimensions = new ArrayList<>();
	public List<DynamicDimension> columnDimensions = new ArrayList<>();
	public List<DynamicDimension> rowDimensions = new ArrayList<>();
	public String sortColumn;
	public Boolean reverseOrder;
	public String errorMessage;

	public List<DynamicDimension> getAll() {
		List<DynamicDimension> result = new ArrayList<>();
		result.addAll(filterDimensions);
		result.addAll(passiveDimensions);
		result.addAll(columnDimensions);
		result.addAll(rowDimensions);
		return result;
	}

	public boolean isValid() {
		return errorMessage == null;
	}

	public Set<String> getAllNames() {
		Set<String> result = new HashSet<>();
		for (DynamicDimension w : getAll()) {
			result.add(w.getName());
		}
		return result;
	}

	public Element toXMLOverview() {
		Element dimensions = new Element("dimensions");
		Element rows = new Element("rows");
		dimensions.addContent(rows);
		for (DynamicDimension w : rowDimensions) {
			Element d = new Element("d");
			d.setAttribute("name", w.getName());
			if (w.getSelectionHandler().getAttributeName() != null) {
				d.setAttribute("attribute", w.getSelectionHandler().getAttributeName());
			}
			d.setAttribute("id", String.valueOf(w.getPaloDimension().getId()));
			rows.addContent(d);
		}
		Element columns = new Element("columns");
		dimensions.addContent(columns);
		for (DynamicDimension w : columnDimensions) {
			Element d = new Element("d");
			d.setAttribute("name", w.getName());
			if (w.getSelectionHandler().getAttributeName() != null) {
				d.setAttribute("attribute", w.getSelectionHandler().getAttributeName());
			}
			d.setAttribute("id", String.valueOf(w.getPaloDimension().getId()));
			columns.addContent(d);
		}
		Element filters = new Element("filters");
		dimensions.addContent(filters);
		for (DynamicDimension w : ListUtils.union(filterDimensions, passiveDimensions)) {
			Element d = new Element("d");
			d.setAttribute("name", w.getName());
			if (w.getSelectionHandler().getAttributeName() != null) {
				d.setAttribute("attribute", w.getSelectionHandler().getAttributeName());
			}
			d.setAttribute("id", String.valueOf(w.getPaloDimension().getId()));
			d.setAttribute("selected", w.getSelectedFilterElementName());
			filters.addContent(d);
		}
		return dimensions;
	}

}
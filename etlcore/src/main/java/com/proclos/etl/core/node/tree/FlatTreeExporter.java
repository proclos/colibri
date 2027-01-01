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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.IcuCollationUtil;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class FlatTreeExporter implements ITreeExporter {

	private IProcessor rows;
	private int bulkSize;
	private boolean withAttributes = false;
	private List<Attribute> attributes;
	private Row row = null;

	public FlatTreeExporter(IProcessor sourceProcessor) throws ComponentRuntimeException {
		this.rows = sourceProcessor;
		row = rows.next();
	}

	public IElement[] getNextBulk() throws ComponentRuntimeException {
		List<FlatElement> elements = new ArrayList<FlatElement>();
		int count = 0;
		while (row != null && count < bulkSize) {
			FlatElement elem = new FlatElement(row.getColumn(0).getValueAsString(), ElementType.ELEMENT_NUMERIC);
			elements.add(elem); // don't check if element is existing due to performance

			if (withAttributes && row.size() > 1) {
				HashMap<String, Object> attributes = new HashMap<String, Object>();
				for (int i = 1; i < row.size(); i++) {
					String key = IcuCollationUtil.sanitize(row.getColumn(i).getName());
					attributes.put(key, row.getColumn(i).getValueAsString());
				}
				elem.setAttributes(attributes);
			}
			count++;
			row = rows.next();
		}
		;
		return elements.toArray(new FlatElement[elements.size()]);
	}

	public boolean hasNext() throws ComponentRuntimeException {
		return row != null && row.size() > 0;
	}

	public void reset() throws ComponentRuntimeException {
		rows.close();
		rows.initialize();
	}

	public void setWithAttributes(boolean withAttributes) {
		this.withAttributes = withAttributes;
		if (withAttributes) {
			attributes = new ArrayList<Attribute>();
			if (row != null) {
				for (int i = 1; i < row.size(); i++) {
					Attribute a = new Attribute(row.getColumn(i).getName(), ElementType.ELEMENT_STRING);
					attributes.add(a);
				}
			}
		}
	}

	public void setBulkSize(int bulkSize) {
		this.bulkSize = bulkSize;
	}

	public Attribute[] getAttributes() {
		if (withAttributes)
			return attributes.toArray(new Attribute[attributes.size()]);
		else
			return null;
	}

}

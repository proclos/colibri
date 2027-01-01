/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.source.processor.views;

import com.proclos.etl.core.node.ColumnNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class AttributesUtil {
	private Row columns = new Row();

	public AttributesUtil(Row attributeRow) {
		for (IColumn c : attributeRow.getColumns()) {
			// if (!c.getName().startsWith(NamingUtil.internalPrefix())) //CSCHW: uncomment to suppress internal attributes
			columns.addColumn(c);
		}
	}

	public ColumnNode fillAttribute(IElement node, int pos, IDimension manager) {
		ColumnNode c = (ColumnNode) columns.getColumn(pos);
		Object attributeValue = manager.getAttributeValue(manager.getAttributeByName(c.getName()), node, true);
		c.setValue(attributeValue != null ? attributeValue : "");
		return c;
	}

	public Row getAttributes() {
		return columns;
	}

}

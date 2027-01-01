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

import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.joc.IElement;

public class ParentChildWeightAttributesView extends ParentChildWeightView {
	private AttributesUtil attributes;

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		// get a parent child row
		Row row = super.setupRow(attributeRow);
		attributes = new AttributesUtil(attributeRow);
		// add the weight coordinate
		row.addColumns(attributes.getAttributes());
		return row;
	}

	public Row fillRow(int current) {
		List<IElement> arow = getSourceRows().get(current);
		for (int i = 0; i < attributes.getAttributes().size(); i++) {
			attributes.fillAttribute((arow.get(1)), i, getTree());
		}
		return super.fillRow(current);
	}

}

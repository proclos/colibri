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

package com.proclos.etl.core.node.tree;

import java.util.Map;

import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

public class TreeColumn extends Column implements IElement {

	private IElement element;

	public TreeColumn() {
		super("Element");
	}

	public void setElement(IElement element) {
		this.element = element;
		setValue(element.getName());
	}

	@Override
	public Object getAttributeValue(IAttribute arg0) throws JocException, OlapException {
		return element.getAttributeValue(arg0);
	}

	@Override
	public int getChildCount() throws OlapException, JocException {
		return element.getChildCount();
	}

	@Override
	public IElement[] getChildren() throws OlapException, JocException {
		return element.getChildren();
	}

	@Override
	public int getParentCount() throws OlapException, JocException {
		return element.getParentCount();
	}

	@Override
	public IElement[] getParents() throws OlapException, JocException {
		return element.getParents();
	}

	@Override
	public int getPosition() {
		return element.getPosition();
	}

	@Override
	public Map<String, IElement[]> getSubTree() throws OlapException, JocException {
		return element.getSubTree();
	}

	@Override
	public Map<String, Map<String, Object>> getSubTreeAttributes() throws OlapException, JocException {
		return element.getSubTreeAttributes();
	}

	@Override
	public ElementType getType() {
		return element.getType();
	}

	@Override
	public Double getWeight(IElement arg0) throws OlapException, JocException {
		return element.getWeight(arg0);
	}

	public void mimic(IColumn source) {
		super.mimic(source);
		if (source instanceof TreeColumn) {
			TreeColumn n = (TreeColumn) source;
			this.element = n.element;
		}
	}

	@Override
	public Long getId() {
		return element.getId();
	}

	@Override
	public Map<String, Object> getAttributes() {
		return element.getAttributes();
	}

}

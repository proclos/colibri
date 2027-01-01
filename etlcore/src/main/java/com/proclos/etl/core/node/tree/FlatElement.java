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

import java.util.HashMap;
import java.util.Map;

import com.proclos.etl.core.node.NamedValue;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class FlatElement extends NamedValue<ElementType> implements IElement, Cloneable {

	private HashMap<String, Object> attributes;

	protected FlatElement(String name, ElementType type) {
		setName(name);
		setValue(type);
	}

	@Override
	public Object getAttributeValue(IAttribute attribute) throws JocException, OlapException {
		return (attributes != null) ? attributes.get(attribute.getKey()) : null;
	}

	@Override
	public ElementType getType() {
		return getValue();
	}

	public FlatElement clone() {
		FlatElement e = new FlatElement(getName(), getType());
		e.attributes = attributes;
		return e;
	}

	public HashMap<String, Object> getAttributes() {
		return attributes;
	}

	protected void setAttributes(HashMap<String, Object> attributes) {
		this.attributes = attributes;
	}

	@Override
	public int getChildCount() throws OlapException, JocException {
		return 0;
	}

	@Override
	public IElement[] getChildren() throws OlapException, JocException {
		return null;
	}

	@Override
	public int getParentCount() throws OlapException, JocException {
		return 0;
	}

	@Override
	public IElement[] getParents() throws OlapException, JocException {
		return null;
	}

	@Override
	public int getPosition() {
		return 0;
	}

	@Override
	public Map<String, IElement[]> getSubTree() throws OlapException, JocException {
		return null;
	}

	@Override
	public Map<String, Map<String, Object>> getSubTreeAttributes() throws OlapException, JocException {
		return null;
	}

	@Override
	public Double getWeight(IElement arg0) throws OlapException, JocException {
		return 1.0;
	}

	@Override
	public Long getId() {
		return Integer.valueOf(getName().hashCode()).longValue();
	}

}

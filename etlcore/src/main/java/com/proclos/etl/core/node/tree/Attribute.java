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

import com.proclos.etl.core.util.IcuCollationUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement.ElementType;

public class Attribute implements IAttribute {

	private ElementType type;
	private String name;
	private String key;

	public Attribute() {
	}

	public Attribute(String name) {
		setName(name);
	}

	public Attribute(String name, ElementType type) {
		setName(name);
		setType(type);
	}

	public Attribute(IAttribute attribute) {
		setName(attribute.getName());
		setType(attribute.getType());
		setKey(attribute.getKey());
	}

	@Override
	public ElementType getType() {
		return (type != null) ? type : ElementType.ELEMENT_STRING;
	}

	public void setType(ElementType type) {
		this.type = type;
	}

	public void setName(String name) {
		this.name = name;
		key = null;
	}

	protected void setKey(String key) {
		this.key = key;
	}

	public String getName() {
		return name;
	}

	@Override
	public String getKey() {
		if (key == null) {
			// cached (setName resets it): getKey is called per attribute value read/write, e.g. twice per comparison in TreeManager.sort
			key = IcuCollationUtil.sanitize(getName());
		}
		return key;
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof Attribute) || getKey() == null) {
			return false;
		}
		Attribute other = (Attribute) obj;
		return this.getKey().equals(other.getKey());
	}

	@Override
	public int hashCode() {
		return getKey() != null ? getKey().hashCode() : super.hashCode();
	}

}

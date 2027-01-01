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

import com.proclos.joc.IConsolidation;
import com.proclos.joc.IElement;

public class Consolidation implements IConsolidation {
	private IElement parent;
	private IElement child;
	private Double weight;

	public Consolidation(IElement parent, IElement child, Double weight) {
		this.parent = parent;
		this.child = child;
		this.weight = weight;
	}

	@Override
	public IElement getParent() {
		return parent;
	}

	@Override
	public IElement getChild() {
		return child;
	}

	@Override
	public Double getWeight() {
		return weight;
	}

	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + (parent == null ? 0 : parent.getName().hashCode());
		result = prime * result + (child == null ? 0 : child.getName().hashCode());
		return result;
	}

	protected boolean equals(IElement source, IElement target) {
		if (source == null && target == null)
			return true;
		if (source != null && target == null)
			return false;
		if (source == null && target != null)
			return false;
		return source.getName().equals(target.getName());
	}

	public boolean equals(Object obj) {
		if (obj instanceof IConsolidation) {
			IConsolidation c = (IConsolidation) obj;
			return equals(parent, c.getParent()) && equals(child, c.getChild());
		}
		return false;
	}

}

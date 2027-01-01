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

public class UniqueConsolidation extends Consolidation {

	public UniqueConsolidation(IElement parent, IElement child, Double weight) {
		super(parent, child, weight);
	}

	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + (getChild() == null ? 0 : getChild().getName().hashCode());
		return result;
	}

	public boolean equals(Object obj) {
		if (obj instanceof IConsolidation) {
			IConsolidation c = (IConsolidation) obj;
			return equals(getChild(), c.getChild());
		}
		return false;
	}

}

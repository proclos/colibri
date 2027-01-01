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

import com.proclos.etl.core.node.INamedValue;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public interface ITreeElement extends INamedValue<ElementType>, IElement {

	public ITreeElement[] getChildren() throws OlapException, JocException;

	public ITreeElement[] getParents() throws OlapException, JocException;

	public void setVisible(boolean visible);

	public void setOperation(ElementOperation operation);

	public void setScript(String script);

	public void invertChildrenOrder();

	public default ElementPermission getPermission() {
		return null;
	}

	public void setId(Long id);
}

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

package com.proclos.colibriweb.olap;

import java.util.List;

import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellMarkup;
import com.proclos.joc.IDimension;

public class OverlayCell implements ICell {

	private ICell cell;
	private Double value;
	private ICellMarkup markup;

	public OverlayCell(ICell cell, Double value) {
		this.cell = cell;
		this.value = value;
	}

	@Override
	public String[] getPathNames() throws OlapException, JocException {
		return cell.getPathNames();
	}

	@Override
	public String getPathNameAt(int index) throws OlapException, JocException {
		return cell.getPathNameAt(index);
	}

	@Override
	public Object getValue() {
		return value;
	}

	@Override
	public CellType getType() {
		return cell.getType();
	}

	@Override
	public List<Integer> getPathIds() {
		return cell.getPathIds();
	}

	protected ICell getBaseCell() {
		return cell;
	}

	@Override
	public IDimension[] getDimensions() {
		return cell.getDimensions();
	}

	public ICellMarkup getMarkup() {
		return markup;
	}

	public void setMarkup(ICellMarkup markup) {
		this.markup = markup;
	}

}
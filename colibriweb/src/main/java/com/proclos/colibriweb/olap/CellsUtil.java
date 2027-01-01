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

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.proclos.joc.ICell;

public class CellsUtil {

	private Map<List<Integer>, ICell> lookup = new HashMap<List<Integer>, ICell>();
	private DecimalFormat format;

	public CellsUtil(Map<List<Integer>, ICell> lookup) {
		this.lookup = lookup;
	}

	/**
	 * The lookup to fill with up to {@code expected} cells ({@code -1}: unknown): a lookup still empty is replaced by a map sized
	 * for them once (a map of millions of entries grown from empty rehashes its entries again and again).
	 */
	public Map<List<Integer>, ICell> lookupFor(long expected) {
		if (expected > 0 && lookup.isEmpty() && lookup instanceof HashMap) {
			lookup = HashMap.newHashMap((int) Math.min(expected, Integer.MAX_VALUE - 8));
		}
		return lookup;
	}

	public String getFormattedValue(List<Integer> coordinates) {
		ICell cell = lookup.get(coordinates);
		if (cell != null) {
			Object value = cell.getValue();
			String formatedValue = null;
			if (value instanceof Number) {
				formatedValue = format.format(value);
			} else {
				formatedValue = value != null ? value.toString() : "";
			}
			return formatedValue;
		} else {
			return format.format(0);
		}
	}

	public static String getFormattedValue(Object value, DecimalFormat cellFormat) {
		String formatedValue = null;
		if (value instanceof Number) {
			formatedValue = LocaleUtil.getInstance().checkFormat(cellFormat, null, value); // replace unbouded currency symbol with default currency symbol.
		} else {
			formatedValue = LocaleUtil.getInstance().checkFormat(cellFormat, null, 0);
		}
		return formatedValue;
	}

	public ICell getCell(List<Integer> coordinates) {
		return lookup.get(coordinates);
	}

	public static Double getNumericValue(Object value) {
		if (value instanceof Number) {
			return ((Number) value).doubleValue();
		}
		return 0.0;
	}

	public Double getNumericValue(List<Integer> coordinates) {
		ICell cell = lookup.get(coordinates);
		if (cell != null) {
			Object value = cell.getValue();
			if (value instanceof Number) {
				return ((Number) value).doubleValue();
			}
		}
		return 0.0;
	}

	public Object getRawValue(List<Integer> coordinates) {
		ICell cell = lookup.get(coordinates);
		return cell == null ? null : cell.getValue();
	}

	public DecimalFormat getFormat() {
		return format;
	}

	public void setFormat(DecimalFormat format) {
		this.format = format;
	}

	public boolean isEmpty() {
		return lookup.isEmpty();
	}

	public List<ICell> getCellList() {
		return new ArrayList<ICell>(lookup.values());
	}

	public Map<List<Integer>, ICell> getLookup() {
		return lookup;
	}

}

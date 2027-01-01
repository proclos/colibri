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

package com.proclos.colibriweb.util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.olap.LocaleUtil;

public class ViewFormats {

	private static final ViewFormats instance = new ViewFormats();

	// changed by startup, the JSF cell-format editor and the REST API while views iterate it
	private final List<CellFormat> customFormats = new CopyOnWriteArrayList<>();

	public static final CellFormat DEFAULTFORMAT = new CellFormat(LocaleUtil.DEFAULT_NUMBERFORMAT, CellFormat.DEFAULT_NUMBERFORMAT_LABEL);

	public static ViewFormats getInstance() {
		return instance;
	}

	public List<CellFormat> getFormats() {
		List<CellFormat> results = new ArrayList<>();
		results.add(new CellFormat("#,##0", CellFormat.DEFAULT_NUMBERFORMAT_LABEL));
		results.add(DEFAULTFORMAT);
		results.add(new CellFormat(LocaleUtil.CURRENCYPLACEHOLDER + " #,##0.00", CellFormat.DEFAULT_NUMBERFORMAT_LABEL));
		results.add(new CellFormat("# %", 0.12));
		results.add(new CellFormat("#0.00 %", 0.1234));
		results.addAll(customFormats);
		return results;
	}

	public synchronized void addCustomFormat(CellFormat cellFormat) {
		if (!customFormats.contains(cellFormat)) {
			customFormats.add(cellFormat);
		} else {
			int index = customFormats.indexOf(cellFormat);
			customFormats.set(index, cellFormat);
		}
	}

	public synchronized void removeCustomFormat(CellFormat cellFormat) {
		customFormats.remove(cellFormat);
	}

	private boolean comparePattern(String pattern1, String pattern2) {
		if (pattern1 == null || pattern2 == null)
			return false;
		pattern1 = LocaleUtil.getInstance().getGenericPattern(pattern1);
		pattern2 = LocaleUtil.getInstance().getGenericPattern(pattern2);
		return pattern1.equals(pattern2);
	}

	public CellFormat getCellFormat(String formatPattern) {
		if (formatPattern != null) {
			for (CellFormat f : getFormats()) {
				String pattern = f.getRawPattern();
				if (comparePattern(pattern, formatPattern)) {
					return f;
				}
			}
		}
		return DEFAULTFORMAT;
	}

}

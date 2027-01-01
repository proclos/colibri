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

package com.proclos.etl.core.util;

import java.util.Date;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

import org.apache.logging.log4j.LogManager;

/**
 * @author khaddadin
 *
 */
public class ExcelUtil {

	private static final Logger log = LogManager.getLogger(ExcelUtil.class);

	public static Object ConvertToColumnType(Object cellValue, IColumn column) {
		if (cellValue == null)
			return null;

		if (column.getValueType().equals(String.class)) {
			return cellValue.toString();
		}
		if (column.getValueType().equals(Double.class)) {
			try {
				return Double.valueOf(cellValue.toString());
			} catch (NumberFormatException e) {
				log.warn(cellValue + " in column " + column.getName() + " is not a double value although double is the column type.");
				return null;
			}
		}
		if (column.getValueType().equals(Date.class)) {
			if (cellValue instanceof Date) {
				return cellValue;
			} else {
				log.warn(cellValue + " in column  " + column.getName() + " is not a Date value although Date is the column type.");
				return null;
			}
		}
		log.warn("Cell type " + column.getValueType().getSimpleName() + " is not supported and will be mapped to String.");
		return cellValue.toString();
	}

	public static void logRowTypes(Row row) {
		StringBuilder logMessage = new StringBuilder();
		logMessage.append("Column types: ");
		for (int i = 0; i < row.getColumns().size(); i++) {
			logMessage.append(row.getColumn(i).getName() + "=" + row.getColumn(i).getValueType().getSimpleName() + ",");
		}

		log.debug(logMessage.deleteCharAt(logMessage.length() - 1));
	}

}

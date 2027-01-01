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

package com.proclos.colibriweb.editors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParseException;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;


/** Which texts become numbers in an Excel file. */
class ExcelHelperNumbersTest {

	private static final DecimalFormat GERMAN = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(Locale.GERMANY));

	@Test
	void onlyAWholeNumberIsOne() throws Exception {
		assertEquals(1234.5, ExcelHelper.parseWhole(GERMAN, "1.234,50").doubleValue());
		for (String text : List.of("12 Monkeys", "2026-12-20", "3,5 %", "")) {
			assertThrows(ParseException.class, () -> ExcelHelper.parseWhole(GERMAN, text), text);
		}
	}
}

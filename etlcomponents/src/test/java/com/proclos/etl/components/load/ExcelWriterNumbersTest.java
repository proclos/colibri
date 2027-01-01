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

package com.proclos.etl.components.load;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;


/** Which texts become numbers in an Excel file. */
class ExcelWriterNumbersTest {

	/** Codes: Excel would drop the zeros, and the digits after the 15th. */
	@Test
	void codesStayText() {
		for (String text : List.of("0123", "0128", "-007", "00.5", "1234567890123456")) {
			assertNull(ExcelWriter.plainNumber(text), text);
		}
		assertEquals(0.0, ExcelWriter.plainNumber("0"));
		assertEquals(0.5, ExcelWriter.plainNumber("0.5"));
		assertEquals(123456789012345.0, ExcelWriter.plainNumber("123456789012345"));
		assertEquals(1.0 / 3, ExcelWriter.plainNumber("0.33333333333333333333"), 1e-15);
	}

	@Test
	void javaLiteralsStayText() {
		assertEquals(-1.5e3, ExcelWriter.plainNumber("-1.5e3"));
		assertEquals(10.0, ExcelWriter.plainNumber("10"));
		for (String text : List.of("10d", "5f", "7L", "0x1F", "abc", "")) {
			assertNull(ExcelWriter.plainNumber(text), text);
		}
		assertNull(ExcelWriter.plainNumber(null));
	}
}

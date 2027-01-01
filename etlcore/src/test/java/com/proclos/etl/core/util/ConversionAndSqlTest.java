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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;

class ConversionAndSqlTest {

	private static Object convert(Object value, Class<?> type) throws ComponentRuntimeException {
		Column c = new Column("c");
		c.setValueType(type);
		c.setValue(value);
		return TypeConversionUtil.convert(c);
	}

	@Test
	void longNumbersKeepTheirDigits() throws Exception {
		assertEquals(1234567890123456789L, convert("1234567890123456789", Long.class));
		assertEquals(1234L, convert("1.234,56", Long.class));
		assertEquals(1L, convert("true", Long.class));
		assertEquals(-3L, convert("-3.9", Long.class));
	}

	@Test
	void aNumberThatDoesNotFitIsAnError() throws Exception {
		assertEquals(Integer.MIN_VALUE, convert((long) Integer.MIN_VALUE, Integer.class));
		assertEquals(5, convert(5.7, Integer.class));
		assertThrows(ComponentRuntimeException.class, () -> convert(3_000_000_000L, Integer.class));
		assertThrows(ComponentRuntimeException.class, () -> convert(40_000, Short.class));
		assertEquals(Long.MAX_VALUE, convert(new BigDecimal("9223372036854775807.9"), Long.class));
		assertEquals(0L, convert(new BigDecimal("1e-999999999"), Long.class));
		assertEquals(Long.MIN_VALUE, convert("-9223372036854775808", Long.class));
		for (Object tooLarge : new Object[] { new BigDecimal("9223372036854775808"), new BigDecimal("1e20"), new BigDecimal("1e999999999"), new BigInteger("-9223372036854775809"), 1e19,
				Double.POSITIVE_INFINITY, "9223372036854775808" }) {
			assertThrows(ComponentRuntimeException.class, () -> convert(tooLarge, Long.class), tooLarge.toString());
		}
	}

	/** Nothing says in which language the numbers of the data are written. */
	@Test
	void aCommaIsADecimalCommaOrAnError() throws Exception {
		assertEquals(1234.56, convert("1234,56", Double.class));
		assertEquals(1234.56, convert("1.234,56", Double.class));
		assertEquals(1234567.5, convert("1.234.567,5", Double.class));
		assertEquals(1.234, convert("1,234", Double.class));
		assertEquals(1234.56, convert("1234.56", Double.class));
		for (String text : List.of("1,234.56", "1,234,567.5", "1,234,567")) {
			for (Class<?> type : List.of(Double.class, Long.class, Integer.class)) {
				assertThrows(ComponentRuntimeException.class, () -> convert(text, type), text);
			}
		}
	}

	@Test
	void excludedValuesStayExcludedWhenThereAreMany() {
		String condition = SQLUtil.getWhereCondition(List.of("a", "b"), List.of("1", "2", "3", "4", "5", "9"), List.of(-5, 1), 3);
		assertEquals("(NOT((aIN(1,2,3))OR(aIN(4,5)))ANDb=9)", condition.replace(" ", ""));
	}
}

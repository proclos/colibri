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

package com.proclos.etl.core.function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;

/** The results a function remembers: one per different input, an empty one included. */
class FunctionCacheTest {

	private final Column input = new Column("v");
	private final Column rowCount = new Column("row");
	private int rows = 0;

	private final Function function = new Function() {
		{
			addInput(input);
			setRowCountColumn(rowCount);
			setCacheSize(2);
		}

		@Override
		protected Object transform(Row row) {
			String value = row.getColumn(0).getValueAsString();
			return value.startsWith("-") ? null : value + "!";
		}

		@Override
		public Class<?> getValueType() {
			return String.class;
		}

		@Override
		protected void validateParameters() {
		}

		@Override
		protected void validateInputs() {
		}
	};

	private Object value(String v) {
		rowCount.setValue(++rows);
		input.setValue(v);
		return function.getValue();
	}

	@Test
	void anEmptyResultIsCalculatedOnce() {
		for (int i = 0; i < 5; i++) {
			assertNull(value("-"));
		}
		assertEquals(1, function.getCalculationCount());
	}

	@Test
	void repeatedEmptyResultsPushNoOtherOut() {
		assertEquals("a!", value("a"));
		for (int i = 0; i < 5; i++) {
			assertNull(value("-"));
		}
		assertEquals("a!", value("a"));
		assertEquals(2, function.getCalculationCount());
		value("b"); // the third: the oldest one goes
		assertNull(value("-"));
		assertEquals(3, function.getCalculationCount());
		assertEquals("a!", value("a"));
		assertEquals(4, function.getCalculationCount());
	}
}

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
package com.proclos.etl.core.source.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.filter.Conditions.LogicalOperators;
import com.proclos.etl.core.source.filter.RowFilter.Operators;

class RowFilterTest {

	private static Row row(String... namesAndValues) {
		Row row = new Row();
		for (int i = 0; i < namesAndValues.length; i += 2) {
			Column c = new Column(namesAndValues[i]);
			c.setValue(namesAndValues[i + 1]);
			row.addColumn(c);
		}
		return row;
	}

	private static boolean passes(LogicalOperators junction, String... namesAndValues) throws Exception {
		RowFilter filter = new RowFilter(junction);
		filter.getConditions().addCondition("accept", Operators.equal.getEvaluator("1", true), "a");
		filter.getConditions().addCondition("accept", Operators.inRange.getEvaluator("[5,]", true), "b");
		Row row = row(namesAndValues);
		filter.init(row);
		return filter.evaluate(row);
	}

	@Test
	void allOrOneOfTheConditions() throws Exception {
		assertTrue(passes(LogicalOperators.AND, "a", "1", "b", "7"));
		assertFalse(passes(LogicalOperators.AND, "a", "1", "b", "3"));
		assertTrue(passes(LogicalOperators.OR, "a", "1", "b", "3"));
		assertFalse(passes(LogicalOperators.OR, "a", "2", "b", "x"));
	}

	@Test
	void theLastConditionThatAppliesToAColumnDecides() throws Exception {
		RowFilter filter = new RowFilter(LogicalOperators.AND);
		filter.getConditions().addCondition("accept", Operators.like.getEvaluator("^A", false), "a");
		filter.getConditions().addCondition("deny", Operators.contains.getEvaluator("x", true), "a");
		for (String[] c : new String[][] { { "Abc", "true" }, { "AbX", "false" }, { "Bc", "false" } }) {
			Row row = row("a", c[0]);
			filter.init(row);
			assertEquals(Boolean.valueOf(c[1]), filter.evaluate(row), c[0]);
		}
	}

	/** Before, the row was taken, and only the log said so. */
	@Test
	void aRowThatCannotBeJudgedIsAnError() throws Exception {
		RowFilter filter = new RowFilter(LogicalOperators.AND);
		filter.getConditions().addCondition("accept", new IEvaluator() {
			@Override
			public boolean evaluate(Object value) throws ComponentRuntimeException {
				throw new ComponentRuntimeException("no idea");
			}

			@Override
			public boolean isIgnoreCase() {
				return false;
			}
		}, "a");
		Row row = row("a", "1");
		filter.init(row);
		assertTrue(assertThrows(ComponentRuntimeException.class, () -> filter.evaluate(row)).getMessage().contains("no idea"));
	}

	@Test
	void aColumnThatIsNotThereIsAnError() {
		String message = assertThrows(ComponentRuntimeException.class, () -> passes(LogicalOperators.AND, "a", "1", "c", "2")).getMessage();
		assertTrue(message.contains("column b") && message.contains("a, c"), message);
	}
}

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

package com.proclos.etl.core.transform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;

class ParallelTransformInputProcessorTest {

	@Test
	@Timeout(30)
	void anInterruptionIsNotTheEndOfTheData() throws Exception {
		Row row = new Row();
		row.addColumn(new Column("a"));
		Processor source = new Processor() {
			private int next = 0;

			@Override
			protected boolean fillRow(Row target) throws Exception {
				Thread.sleep(50);
				target.getColumn(0).setValue(next++);
				return next < 100;
			}

			@Override
			protected Row getRow() {
				return row;
			}

			@Override
			protected void init() {
				// nothing to prepare
			}

			@Override
			protected void cleanUp() {
				// nothing to release
			}
		};
		source.initialize();
		Row columns = new Row();
		columns.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode("a", null));
		IProcessor transform = new ParallelTransformInputProcessor(source, new FunctionManager(), columns);
		transform.initialize();
		assertEquals(0, transform.next().getColumn("a").getValue());
		Thread.currentThread().interrupt();
		try {
			ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class, transform::next);
			assertTrue(e.getMessage().contains("rows are missing"), e.getMessage());
		} finally {
			assertTrue(Thread.interrupted());
		}
	}
}

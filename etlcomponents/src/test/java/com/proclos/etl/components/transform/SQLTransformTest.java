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
package com.proclos.etl.components.transform;

import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The transform SQLTransform: a statement on other sources, named in quotes. */
class SQLTransformTest {

	private static final String ORDERS = table("Orders", "id|cust|amt", "1|C1|10", "2|C2|5", "3|C1|7");
	private static final String CUSTOMERS = table("Customers", "ID|Name|Orders", "C1|Müller|x", "C2|O'Neil|y");
	private static final String JOIN = " from \"Orders\" o join \"Customers\" c on c.\"ID\" = o.\"cust\"";

	private static String sql(String query, String... sources) {
		return "<transform name=\"X\" type=\"SQLTransform\"><sources><source nameref=\"" + String.join("\"/><source nameref=\"", sources) + "\"/></sources><query>" + query + "</query></transform>";
	}

	@Test
	void sourcesAreJoined() throws Exception {
		TestProject p = new TestProject("sql-join", ORDERS, CUSTOMERS,
				sql("select c.\"Name\", count(*) as \"n\", sum(cast(o.\"amt\" as int)) as \"s\"" + JOIN + " group by c.\"Name\" order by 1", "Orders", "Customers"));
		p.assertRows("transforms.X", "Name|n|s", "Müller|2|17", "O'Neil|1|5");
		p.assertRows("transforms.X", "Name|n|s", "Müller|2|17", "O'Neil|1|5"); // read again
		new TestProject("sql-persist", ORDERS, sql("select * from \"Orders\" order by 1", "Orders").replace("<query>", "<query persist=\"true\">")).assertRows("transforms.X", "id|cust|amt", "1|C1|10", "2|C2|5", "3|C1|7");
		new TestProject("sql-empty", table("Orders", "id|cust"), sql("select * from \"Orders\"", "Orders")).assertRows("transforms.X", "id|cust");
	}

	/** Behind a dot the name is a column. */
	@Test
	void aColumnNamedAsASource() throws Exception {
		new TestProject("sql-column", ORDERS, CUSTOMERS, sql("select o.\"id\", c.\"Orders\"" + JOIN + " order by 1", "Orders", "Customers")).assertRows("transforms.X", "id|Orders", "1|x", "2|y", "3|x");
	}

	@Test
	void aTransformAsSource() throws Exception {
		new TestProject("sql-transform", ORDERS, "<transform name=\"F\" type=\"FieldTransform\"><sources><source nameref=\"Orders\"/></sources></transform>",
				sql("select \"id\" from \"F\" where \"id\" &gt; '1' order by 1", "F")).assertRows("transforms.X", "id", "2", "3");
	}

	@Test
	void aWrongStatementFails() throws Exception {
		assertTrue(new TestProject("sql-wrong", ORDERS, sql("select nope from \"Orders\"", "Orders")).fails("transforms.X").contains("NOPE"));
	}
}

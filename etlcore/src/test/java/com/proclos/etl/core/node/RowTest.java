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

package com.proclos.etl.core.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.AliasMapElement;

class RowTest {

	private static Row row(String... aliases) throws Exception {
		Row row = new Row();
		for (String name : List.of("a", "b", "c")) {
			row.addColumn(new Column(name));
		}
		AliasMap map = new AliasMap();
		for (int i = 0; i < aliases.length; i++) {
			map.map(new AliasMapElement(aliases[i], i + 1));
		}
		row.setAliases(map);
		return row;
	}

	@Test
	void namesThatChangePlaces() throws Exception {
		for (String[] aliases : new String[][] { { "b", "a" }, { "b", "c", "a" }, { "c", "a", "b" }, { "x", "a" } }) {
			Row row = row(aliases);
			for (int i = 0; i < aliases.length; i++) {
				assertEquals(aliases[i], row.getColumn(i).getName());
				assertSame(row.getColumn(i), row.getColumn(aliases[i]));
			}
		}
	}

	@Test
	void aNameInUseIsNotTaken() throws Exception {
		Row row = row("c"); // the third column keeps it
		assertEquals(List.of("a", "b", "c"), row.getColumnNames());
		assertSame(row.getColumn(2), row.getColumn("c"));
	}
}

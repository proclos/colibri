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
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.sql.rowset.RowSetMetaDataImpl;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;

/** The columns of a result, as the Ldap extract describes it: all of them or an error. */
class ResultColumnsTest {

	private static RowSetMetaDataImpl columns(String... types) throws Exception {
		RowSetMetaDataImpl meta = new RowSetMetaDataImpl();
		meta.setColumnCount(types.length);
		for (int i = 0; i < types.length; i++) {
			meta.setColumnName(i + 1, "c" + (i + 1));
			meta.setColumnTypeName(i + 1, types[i]);
		}
		return meta;
	}

	@Test
	void allColumnsOrAnError() throws Exception {
		assertEquals(2, PersistenceUtil.getColumnDefinition(columns("java.lang.String", "java.lang.Integer")).size());
		String message = assertThrows(ComponentRuntimeException.class, () -> PersistenceUtil.getColumnDefinition(columns("java.lang.String", "no.Type", "java.lang.String"))).getMessage();
		assertTrue(message.contains("Column 2") && message.contains("no.Type"), message);
	}
}

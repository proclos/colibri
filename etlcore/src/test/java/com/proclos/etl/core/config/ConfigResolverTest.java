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

package com.proclos.etl.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Properties;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.CreationException;

class ConfigResolverTest {

	private static Properties variables(String... pairs) {
		Properties p = new Properties();
		for (int i = 0; i < pairs.length; i += 2) {
			p.setProperty(pairs[i], pairs[i + 1]);
		}
		return p;
	}

	@Test
	void variablesMayHoldVariables() throws Exception {
		Properties p = variables("year", "2026", "file", "sales-${year}.csv");
		assertEquals("2026/sales-2026.csv and sales-2026.csv", new ConfigResolver().resolve("${year}/${file} and ${file}", p));
	}

	@Test
	void aVariableThatHoldsItselfIsAnErrorWithItsName() {
		Properties p = variables("a", "x${b}", "b", "y${a}");
		CreationException e = assertThrows(CreationException.class, () -> new ConfigResolver().resolve("${a}", p));
		assertTrue(e.getMessage().contains("a, b"), e.getMessage());
	}
}

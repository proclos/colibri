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
package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.etl.components.TestProject;

class CountTest {

	private static String count(String name, String options) {
		return "<extract name=\"" + name + "\" type=\"Count\">" + options + "</extract>";
	}

	@Test
	@Timeout(60)
	void numbers() throws Exception {
		TestProject p = new TestProject("count", count("Up", "<start>1</start><end>3</end>"), count("Step", "<start>1</start><end>6</end><step>2</step><alias>N</alias>"),
				count("Down", "<start>5</start><end>0</end><step>-2</step>"), count("None", "<start>5</start><end>1</end>"), count("Largest", "<start>2147483646</start><end>2147483647</end>"),
				count("Zero", "<start>1</start><end>2</end><step>0</step>"));
		p.assertRows("extracts.Up", "Numbers", "1", "2", "3");
		p.assertRows("extracts.Step", "N", "1", "3", "5");
		p.assertRows("extracts.Down", "Numbers", "5", "3", "1");
		p.assertRows("extracts.None", "Numbers");
		p.assertRows("extracts.Largest", "Numbers", "2147483646", "2147483647");
		assertTrue(p.fails("extracts.Zero").contains("Step 0"));
	}
}

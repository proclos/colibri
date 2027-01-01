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

/** A filter that names a column its source doesn't have: before, the condition was left out, and only the log said so. */
class FilterErrorsTest {

	private static String fails(String name, String filter) throws Exception {
		return new TestProject(name, table("In", "id|v", "1|a", "2|", "3|c"),
				"<transform name=\"T\" type=\"TableView\"><sources><source nameref=\"In\"/></sources><filter>" + filter + "</filter></transform>").fails("transforms.T");
	}

	@Test
	void aColumnThatIsNotThere() throws Exception {
		String reason = fails("filter-column", "<input nameref=\"w\"><condition operator=\"equal\" value=\"a\"/></input>");
		assertTrue(reason.contains("column w") && reason.contains("id, v"), reason);
	}
}

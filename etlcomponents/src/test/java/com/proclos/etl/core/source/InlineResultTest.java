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

package com.proclos.etl.core.source;

import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** A result that is returned as text has a limit: beyond it the read fails, it is never cut off silently. */
class InlineResultTest {

	@Test
	void aResultBeyondTheLimitFails() throws Exception {
		TestProject p = new TestProject("inline-result", table("S", "k|v", "1|one", "2|two", "3|three"));
		int saved = TableSource.maxInlineChars;
		try {
			TableSource.maxInlineChars = 60;
			assertEquals(4, p.rows("extracts.S").size());
			TableSource.maxInlineChars = 30;
			String reason = p.fails("extracts.S");
			assertTrue(reason.contains("more than 30 characters") && reason.contains("fewer rows"), reason);
		} finally {
			TableSource.maxInlineChars = saved;
		}
	}
}

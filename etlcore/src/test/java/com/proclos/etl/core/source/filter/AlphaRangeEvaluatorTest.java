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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ConfigurationException;

class AlphaRangeEvaluatorTest {

	private static boolean in(String range, Object value) throws Exception {
		return new AlphaRangeEvaluator(range, true).evaluate(value);
	}

	@Test
	void everythingBetweenStartAndEnd() throws Exception {
		assertTrue(in("[b,d]", "b"));
		assertTrue(in("[b,d]", "c"));
		assertTrue(in("[b,d]", "D"));
		assertFalse(in("[b,d]", "a"));
		assertFalse(in("[b,d]", "da"));
		assertFalse(in("(b,d)", "b"));
		assertFalse(in("(b,d)", "d"));
		assertTrue(in("(b,d)", "bb"));
	}

	@Test
	void withoutStartOrEnd() throws Exception {
		assertTrue(in("[,d]", "a"));
		assertFalse(in("[,d]", "e"));
		assertTrue(in("[b,]", "z"));
		assertFalse(in("[b,]", "a"));
		assertFalse(in("[b,]", null));
	}

	@Test
	void caseCountsOnRequest() throws Exception {
		assertFalse(new AlphaRangeEvaluator("[b,d]", false).evaluate("C"));
		assertThrows(ConfigurationException.class, () -> new AlphaRangeEvaluator("b-d", true));
	}
}

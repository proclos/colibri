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

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

class RowLabelsTest {

	private static String repeats(String before, String row) {
		return Arrays.toString(OlapDataUtil.repeats(before != null ? before.split(",") : null, row.split(",")));
	}

	@Test
	void aLabelIsLeftOutOnlyWithinItsBlock() {
		assertEquals("[false, false]", repeats(null, "Vienna,Books"));
		assertEquals("[true, true]", repeats("Vienna,Books", "Vienna,Books"));
		assertEquals("[true, false]", repeats("Vienna,Books", "Vienna,Games"));
		assertEquals("[false, false]", repeats("Vienna,Books", "Graz,Books")); // a new block: Books is shown again
	}
}

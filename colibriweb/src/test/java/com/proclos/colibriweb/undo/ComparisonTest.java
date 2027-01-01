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

package com.proclos.colibriweb.undo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The difference undo_component shows: what the undo changed, without the file header lines. */
class ComparisonTest {

	@Test
	void showsChangedLinesWithContext() {
		String before = "<extract name=\"x\" type=\"Relational\">\n<connection nameref=\"db\" />\n<query>select a from t</query>\n</extract>";
		String after = "<extract name=\"x\" type=\"Relational\">\n<connection nameref=\"db\" />\n<query>select a, b from t</query>\n</extract>";
		String diff = Comparison.unifiedDiff(before, after, 6000);
		assertTrue(diff.startsWith("@@"), diff);
		assertTrue(diff.contains("-<query>select a from t</query>\n"), diff);
		assertTrue(diff.contains("+<query>select a, b from t</query>\n"), diff);
		assertTrue(diff.contains(" <connection nameref=\"db\" />\n"), diff);
	}

	@Test
	void noDifference() {
		assertEquals("(no difference)\n", Comparison.unifiedDiff("<a/>", "<a/>", 6000));
	}

	@Test
	void cutsLongDiffs() {
		StringBuilder a = new StringBuilder();
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < 500; i++) {
			a.append("<line n=\"").append(i).append("\"/>\n");
			b.append("<row n=\"").append(i).append("\"/>\n");
		}
		String diff = Comparison.unifiedDiff(a.toString(), b.toString(), 1000);
		assertTrue(diff.length() < 1100, diff);
		assertTrue(diff.contains("cut)"), diff);
	}
}

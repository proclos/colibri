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

package com.proclos.etl.core.source.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.joc.IConsolidation;

/** Trees from rows in the formats of the tree transforms. */
class TreeBuildProcessorTest {

	private static Object[] row(Object... values) {
		return values;
	}

	private static String tree(Views format, String columns, Object[]... rows) throws ComponentRuntimeException {
		TreeBuildProcessor builder = new TreeBuildProcessor(new Rows(columns, rows), format);
		builder.initialize();
		builder.run();
		TreeSet<String> links = new TreeSet<>();
		for (IConsolidation c : builder.getManager().getConsolidationSet(null, false)) {
			links.add(c.getParent().getName() + ">" + c.getChild().getName() + (c.getWeight() == 1 ? "" : "*" + c.getWeight()));
		}
		return String.join(" ", links);
	}

	@Test
	void levels() throws Exception {
		assertEquals("A>a1 A>a2 All>A All>B B>b1*-1.0", tree(Views.LEWTA, "level,element,weight,type", row(0, "All", 1, "C"), row(1, "A", 1, "C"), row(2, "a1", 1, "N"),
				row(2, "a2", 1, "N"), row(1, "B", 1, "C"), row(2, "b1", -1, "N")));
	}

	@Test
	void aSkippedLevelBelongsBelowTheLastSmallerOneNotToAnEarlierBranch() throws Exception {
		assertEquals("A>a1 All>A All>B B>deep a1>x", tree(Views.LEWTA, "level,element,weight,type", row(0, "All", 1, "C"), row(1, "A", 1, "C"), row(2, "a1", 1, "C"),
				row(3, "x", 1, "N"), row(1, "B", 1, "C"), row(3, "deep", 1, "N")));
	}

	@Test
	void aLevelAboveTheFirstIsRefused() {
		assertThrows(ComponentRuntimeException.class, () -> tree(Views.LEWTA, "level,element,weight,type", row(1, "A", 1, "C"), row(0, "All", 1, "C")));
	}

	@Test
	void parentAndChild() throws Exception {
		assertEquals("A>a1 A>a2*2.0 All>A", tree(Views.PCWA, "parent,child,weight,type", row("All", "A", 1, "C"), row("A", "a1", "1", "N"), row("A", "a2", "2", "")));
	}

	@Test
	void nodesAndTheirChildren() throws Exception {
		assertEquals("A>a1 A>a2*0.5", tree(Views.NCWA, "type,element,weight", row("N", "a1", 1), row("N", "a2", 1), row("C", "A", 1), row("", "a1", 1), row("", "a2", 0.5)));
	}

	@Test
	void levelsInColumns() throws Exception {
		assertEquals("A>a1 A>a2 All>A All>B B>b1", tree(Views.FH, "l1,l2,l3", row("All", "A", "a1"), row("All", "A", "a2"), row("All", "B", "b1")));
	}

	@Test
	void noRowsNoElements() throws Exception {
		for (Views format : List.of(Views.LEWTA, Views.PCWA, Views.NCWA, Views.FH)) {
			assertEquals("", tree(format, "a,b,c,d"));
		}
	}
}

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

package com.proclos.etl.core.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.core.ElementTree;
import com.proclos.joc.core.TreeConsolidation;
import com.proclos.joc.core.TreeDimension;

/** The base elements a drill-through reads for the selected ones. */
class DrillthroughElementsTest {

	private static Set<String> bases(IElement... elements) {
		return DrillthroughProvider.getBaseElements(Arrays.asList(elements)).stream().map(IElement::getName).collect(Collectors.toSet());
	}

	@Test
	void parallelHierarchies() throws Exception {
		ElementTree tree = new ElementTree("d");
		List<IConsolidation> links = new ArrayList<>();
		for (String link : new String[] { "All>North", "All>South", "North>a", "North>b", "South>c", "Top>a", "Top>South" }) {
			String[] names = link.split(">");
			links.add(new TreeConsolidation(tree.provide(names[0], ElementType.ELEMENT_CONSOLIDATED), tree.provide(names[1], ElementType.ELEMENT_CONSOLIDATED), 1.0));
		}
		tree.link(links);
		tree.provide("alone", ElementType.ELEMENT_NUMERIC);
		assertEquals(Set.of("a", "b", "c"), bases(tree.get("All")));
		assertEquals(Set.of("a", "c"), bases(tree.get("Top")));
		assertEquals(Set.of("a", "b"), bases(tree.get("North"), tree.get("a"), null)); // one the shard doesn't have
		assertEquals(Set.of("alone"), bases(tree.get("alone")));
		assertEquals(Set.of(), bases());
		assertEquals(Set.of("a", "b", "c", "alone"), bases(tree.roots().toArray(new IElement[0])));
	}

	/** Two parents each, 40 levels: about a billion paths over 80 elements. */
	@Test
	@Timeout(20)
	void everyElementIsVisitedOnce() throws Exception {
		ElementTree tree = new ElementTree("d");
		List<IConsolidation> links = new ArrayList<>();
		for (int level = 1; level < 40; level++) {
			for (String link : new String[] { "a>a", "a>b", "b>a", "b>b" }) {
				links.add(new TreeConsolidation(tree.provide(link.charAt(0) + "" + (level - 1), ElementType.ELEMENT_CONSOLIDATED),
						tree.provide(link.charAt(2) + "" + level, ElementType.ELEMENT_CONSOLIDATED), 1.0));
			}
		}
		tree.link(links);
		assertEquals(Set.of("a39", "b39"), bases(tree.get("a0")));
		List<IElement> shards = new DrillthroughProvider(null, null).calculateShardingElements("d", new IDimension[] { new TreeDimension(tree) }, new IElement[1][]);
		assertEquals(Set.of("a39", "b39"), shards.stream().map(IElement::getName).collect(Collectors.toSet()));
	}
}

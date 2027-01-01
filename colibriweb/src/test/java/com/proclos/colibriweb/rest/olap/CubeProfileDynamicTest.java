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

package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.joc.IElement.ElementOperation;

/** describe_cube's line on a dynamic element: what a model needs to read it (an average is a formula, not a sum). */
class CubeProfileDynamicTest {

	@Test
	void aScriptShowsItsFormulaWithoutCommentsAndItsElements() {
		String line = CubeProfile.definition(DynamicType.EXPLICIT, ElementOperation.SCRIPT, "Average pay per employee.",
				"// 0 where there are no employees\nreturn Employees ? Total_Pay / Employees : 0",
				List.of(new String[] { "Total Pay", "1.0" }, new String[] { "Employees", null }));
		assertEquals("Average pay per employee. Formula `return Employees ? Total_Pay / Employees : 0` over Total Pay, Employees "
				+ "(each a variable named as the element, spaces as _; computed from the summed values of every cell)", line);
	}

	@Test
	void aSelectionShowsItsElementsWithTheirWeights() {
		assertEquals("Element Selection of Actual, −Budget", CubeProfile.definition(DynamicType.EXPLICIT, ElementOperation.SUM, null, null,
				List.of(new String[] { "Actual", "1.0" }, new String[] { "Budget", "-1.0" })));
		assertEquals("Last 12 months. Timespan", CubeProfile.definition(DynamicType.TIME, ElementOperation.SUM, "Last 12 months", "<calendar/>", List.of()));
	}
}

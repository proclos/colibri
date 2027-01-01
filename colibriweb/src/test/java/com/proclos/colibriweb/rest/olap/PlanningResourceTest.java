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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.plan.PlanAccess;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/** The API's planning cell: elements by name, single tops by default, and the caller's dimension access (2026-12-13). */
class PlanningResourceTest {

	/** Region: Austria > Vienna (V1, V2), Styria (Graz). */
	private static TreeManager region() {
		TreeManager t = new TreeManager("Region");
		t.setAutoCommit(false);
		IElement austria = t.addBaseElement("Austria", ElementType.ELEMENT_CONSOLIDATED);
		IElement vienna = t.addBaseElement("Vienna", ElementType.ELEMENT_CONSOLIDATED);
		IElement styria = t.addBaseElement("Styria", ElementType.ELEMENT_CONSOLIDATED);
		t.addConsolidation(austria, vienna, 1.0);
		t.addConsolidation(austria, styria, 1.0);
		t.addConsolidation(vienna, t.addBaseElement("V1", ElementType.ELEMENT_NUMERIC), 1.0);
		t.addConsolidation(vienna, t.addBaseElement("V2", ElementType.ELEMENT_NUMERIC), 1.0);
		t.addConsolidation(styria, t.addBaseElement("Graz", ElementType.ELEMENT_NUMERIC), 1.0);
		t.commitConsolidations();
		return t;
	}

	/** Plan version: Actual, Plan, Scenario as tops (several tops: must be given). */
	private static TreeManager versions() {
		TreeManager t = new TreeManager("Plan version");
		t.setAutoCommit(false);
		for (String v : new String[] { "Actual", "Plan", "Scenario" }) {
			t.addBaseElement(v, ElementType.ELEMENT_NUMERIC);
		}
		t.commitConsolidations();
		return t;
	}

	private static ICube cube(IDimension... dims) {
		return (ICube) Proxy.newProxyInstance(ICube.class.getClassLoader(), new Class<?>[] { ICube.class }, (proxy, method, args) -> switch (method.getName()) {
		case "getName" -> "Sales plan";
		case "getDimensions" -> dims;
		case "hashCode" -> 1;
		case "equals" -> proxy == args[0];
		case "toString" -> "Sales plan";
		default -> throw new UnsupportedOperationException(method.getName());
		});
	}

	@Test
	void aDimensionLeftOutTakesItsSingleTop() {
		ICube cube = cube(versions(), region());
		IElement[] path = PlanningResource.path(cube, Map.of("Plan version", "Plan"));
		assertEquals("Plan", path[0].getName());
		assertEquals("Austria", path[1].getName());
	}

	@Test
	void aDimensionWithSeveralTopsMustBeGiven() {
		ICube cube = cube(versions(), region());
		OlapApiException e = assertThrows(OlapApiException.class, () -> PlanningResource.path(cube, Map.of("Region", "Graz")));
		assertTrue(e.getMessage().contains("Plan version"), e.getMessage());
	}

	@Test
	void unknownDimensionsAndElementsAreRefused() {
		ICube cube = cube(versions(), region());
		assertThrows(OlapApiException.class, () -> PlanningResource.path(cube, Map.of("Plan version", "Plan", "Product", "x")));
		OlapApiException e = assertThrows(OlapApiException.class, () -> PlanningResource.path(cube, Map.of("Plan version", "Budget")));
		assertTrue(e.getMessage().contains("Budget"), e.getMessage());
	}

	@Test
	void aTotalIsWrittenOnlyWhenAllItsPartsAreVisible() {
		TreeManager region = region();
		Set<String> all = Set.of("Austria", "Vienna", "Styria", "V1", "V2", "Graz");
		assertNull(PlanAccess.outsideAccess(region.getElementByName("Austria"), "Region", all));
		// restricted to Vienna: Vienna and its towns may be written, Austria (which adds up Graz) and Graz not
		Set<String> vienna = Set.of("Vienna", "V1", "V2");
		assertNull(PlanAccess.outsideAccess(region.getElementByName("Vienna"), "Region", vienna));
		assertNull(PlanAccess.outsideAccess(region.getElementByName("V2"), "Region", vienna));
		assertTrue(PlanAccess.outsideAccess(region.getElementByName("Graz"), "Region", vienna).contains("outside your access"));
		// a tree that shows Austria but hides Styria: the total would spread onto Graz
		Set<String> partly = Set.of("Austria", "Vienna", "V1", "V2");
		String problem = PlanAccess.outsideAccess(region.getElementByName("Austria"), "Region", partly);
		assertTrue(problem != null && problem.contains("adds up elements outside your access"), problem);
	}
}

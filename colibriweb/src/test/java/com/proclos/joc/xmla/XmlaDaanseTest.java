package com.proclos.joc.xmla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import com.proclos.joc.core.CellExportContext;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.xmla.XmlaDriver;

/**
 * The XMLA driver against Eclipse Daanse, the second, independent XMLA server (plan olap-connector-spi.md §10.4), with
 * a test catalog "JocTest" of our own: Town hierarchy Region > Town, member properties Capital (string) and Population
 * (integer), measure Value; catalog and data in src/test/resources/xmla/daanse (how to run: development.md). Runs with
 * XMLA_DAANSE_URL.
 */
class XmlaDaanseTest {

	@Test
	void catalogDimensionAttributesAndCells() {
		String url = System.getenv("XMLA_DAANSE_URL");
		assumeTrue(url != null, "no Daanse server (XMLA_DAANSE_URL)");
		IConnection c = new XmlaDriver().connect(XmlaDriver.url(url), null);
		c.open();
		ICube sales = c.getDatabaseByName("JocTest").getCubeByName("Sales");
		assertNotNull(sales);
		IDimension town = sales.getDimensionByName("Town");
		Map<String, String> tree = new TreeMap<>();
		for (IElement e : town.getElementsSet()) {
			List<String> children = new ArrayList<>();
			for (IElement ch : e.getChildren()) {
				children.add(ch.getName());
			}
			tree.put(e.getName(), String.valueOf(children));
		}
		System.out.println("DAANSE Town: " + tree);
		IElement graz = town.getElementsSet().stream().filter(e -> "Graz".equals(e.getAttributeValue(town.getAttributeByName("Name")))).findFirst()
				.orElseThrow(() -> new AssertionError("no member with caption Graz: " + tree));
		assertEquals("yes", graz.getAttributeValue(town.getAttributeByName("Capital")));
		assertEquals(ElementType.ELEMENT_NUMERIC, town.getAttributeByName("Population").getType());
		assertEquals(300000.0, graz.getAttributeValue(town.getAttributeByName("Population")));
		assertEquals(1, graz.getParentCount());
		IElement south = graz.getParents()[0];
		assertEquals(ElementType.ELEMENT_CONSOLIDATED, south.getType());

		IDimension measures = sales.getDimensionByName("Measures");
		IElement[][] area = new IElement[sales.getDimensions().length][];
		for (int i = 0; i < area.length; i++) {
			IDimension d = sales.getDimensions()[i];
			area[i] = d == town ? town.getBasesElements() : d == measures ? new IElement[] { measures.getElementByName("[Measures].[Value]") } : null;
		}
		ICellsExporter exporter = sales.getCellsExporter(area, new CellExportContext(CellsExportType.BOTH, 1000, true, false, true));
		Map<String, Double> values = new TreeMap<>();
		while (exporter.hasNext()) {
			ICell cell = exporter.next();
			String townName = cell.getPathNames()[List.of(sales.getDimensions()).indexOf(town)];
			values.put(townName, ((Number) cell.getValue()).doubleValue());
		}
		System.out.println("DAANSE cells: " + values);
		assertEquals(4, values.size(), values.toString());
		assertEquals(43.0, values.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
		assertEquals(15.0, values.get(graz.getName()), 1e-9);
	}
}

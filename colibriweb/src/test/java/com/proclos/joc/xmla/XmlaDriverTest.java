package com.proclos.joc.xmla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.joc.core.CellExportContext;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.JocConnectionProperties;
import com.proclos.joc.JocDriverManager;
import com.proclos.joc.JocException;
import com.proclos.joc.xmla.XmlaConnection;
import com.proclos.joc.xmla.XmlaDriver;

/**
 * The XMLA driver against eMondrian's FoodMart (XMLA_TEST_URL, e.g. http://127.0.0.1:18080/emondrian/xmla); skipped
 * without it. Plan olap-connector-spi.md §10.4.
 */
class XmlaDriverTest {

	private static IConnection connect(JocConnectionProperties properties) {
		String url = System.getenv("XMLA_TEST_URL");
		org.junit.jupiter.api.Assumptions.assumeTrue(url != null, "no XMLA server (XMLA_TEST_URL)");
		IConnection connection = new XmlaDriver().connect(XmlaDriver.url(url), properties);
		connection.open();
		return connection;
	}

	/** The area: the given elements where named, every other dimension at its root (the "All" member). */
	static IElement[][] area(ICube cube, java.util.Map<String, IElement[]> given) {
		IDimension[] dims = cube.getDimensions();
		IElement[][] area = new IElement[dims.length][];
		for (int i = 0; i < dims.length; i++) {
			area[i] = given.containsKey(dims[i].getName()) ? given.get(dims[i].getName()) : new IElement[] { dims[i].getRootElements()[0] };
		}
		return area;
	}

	private static double sum(ICellsExporter exporter, List<ICell> cells) {
		double sum = 0;
		while (exporter.hasNext()) {
			ICell c = exporter.next();
			cells.add(c);
			sum += ((Number) c.getValue()).doubleValue();
		}
		return sum;
	}

	@Test
	void discovery() {
		assertInstanceOf(XmlaDriver.class, JocDriverManager.getDriver("joc:xmla:http://x/xmla"));
	}

	@Test
	void metadataDimensionsAndAttributes() {
		XmlaConnection c = (XmlaConnection) connect(null);
		IDatabase db = c.getDatabaseByName("foodmart");
		assertNotNull(db);
		ICube sales = db.getCubeByName("Sales");
		assertNotNull(sales);
		assertTrue(List.of(sales.getDimensions()).stream().anyMatch(d -> d.getName().equals("Measures")));
		long before = c.getRequestCount();
		IDimension store = db.getDimensionByName("Store");
		IElement store14 = store.getElementByName("[Store].[USA].[CA].[San Francisco].[Store 14]");
		assertEquals(before + 1, c.getRequestCount(), "one request loads the dimension with its attributes");
		assertNotNull(store14);
		assertEquals("Store 14", store14.getAttributeValue(store.getAttributeByName("Name")));
		assertEquals("Small Grocery", store14.getAttributeValue(store.getAttributeByName("Store Type")));
		assertEquals(ElementType.ELEMENT_NUMERIC, store.getAttributeByName("Store Sqft").getType());
		assertEquals(22478.0, store14.getAttributeValue(store.getAttributeByName("Store Sqft")));
		assertEquals("[Store].[USA].[CA].[San Francisco]", store14.getParents()[0].getName());
		assertEquals(ElementType.ELEMENT_CONSOLIDATED, store.getElementByName("[store].[usa]").getType(), "names are looked up case-insensitively");
		assertNull(store.getElementByName("[Store].[USA]").getAttributeValue(store.getAttributeByName("Store Type")), "not a property of its level");
		assertEquals(before + 1, c.getRequestCount(), "nothing more to read");
		JocException e = assertThrows(JocException.class, () -> store.addBaseElement("X", ElementType.ELEMENT_NUMERIC));
		assertTrue(e.getMessage().startsWith("XMLA connections are read-only"), e.getMessage());
		assertThrows(JocException.class, () -> c.addDatabase("X"));
	}

	@Test
	void cellsWithAndWithoutSlices() {
		for (long maxCells : new long[] { 100_000, 1 }) {
			IConnection c = connect(JocConnectionProperties.empty().with(XmlaDriver.MAX_CELLS, String.valueOf(maxCells)));
			ICube sales = c.getDatabaseByName("FoodMart").getCubeByName("Sales");
			IDimension time = sales.getDimensionByName("Time");
			IDimension measures = sales.getDimensionByName("Measures");
			IElement[] quarters = time.getElementByName("[Time].[1997]").getChildren();
			List<ICell> cells = new ArrayList<>();
			double total = sum(sales.getCellsExporter(
					area(sales, java.util.Map.of("Time", quarters, "Measures", new IElement[] { measures.getElementByName("[Measures].[Unit Sales]") })),
					new CellExportContext(CellsExportType.BOTH, 1000, true, false, true)), cells);
			assertEquals(4, cells.size(), "max-cells " + maxCells);
			assertEquals(266773.0, total, 0.5, "FoodMart's Unit Sales of 1997, max-cells " + maxCells);
			ICell q1 = cells.get(0);
			assertEquals("[Time].[1997].[Q1]", q1.getPathNames()[List.of(sales.getDimensions()).indexOf(time)]);
			assertEquals(66291.0, ((Number) sales.getCell(sales.getCellPath(q1.getPathNames())).getValue()).doubleValue(), 0.5, "one cell");
		}
	}

	@Test
	void measureNewDriver() {
		XmlaConnection c = (XmlaConnection) connect(null);
		long start = c.getRequestCount();
		for (String name : new String[] { "Store", "Product", "Customers" }) {
			XmlaMeasurement.loadDimension("xmla", XmlaMeasurement.dimension(c, "FoodMart", name));
		}
		System.out.println("MEASURE xmla requests for metadata and three dimensions: " + (c.getRequestCount() - start));
		ICube sales = c.getDatabaseByName("FoodMart").getCubeByName("Sales");
		IDimension customers = sales.getDimensionByName("Customers");
		IDimension time = sales.getDimensionByName("Time");
		List<IElement> months = new ArrayList<>();
		for (IElement e : time.getElementsSet()) {
			if (e.getChildCount() == 0 && e.getName().contains("[1997]")) {
				months.add(e);
			}
		}
		long before = c.getRequestCount();
		XmlaMeasurement.readCells("xmla", sales,
				area(sales, java.util.Map.of("Customers", customers.getBasesElements(), "Time", months.toArray(new IElement[0]), "Measures",
						new IElement[] { sales.getDimensionByName("Measures").getElementByName("[Measures].[Unit Sales]") })));
		System.out.println("MEASURE xmla requests for the cell read: " + (c.getRequestCount() - before));
	}
}

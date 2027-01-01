package com.proclos.joc.xmla;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.util.function.Supplier;

import com.proclos.joc.core.CellExportContext;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * The same measurements for the old olap4j connector and the new XMLA driver (plan olap-connector-spi.md §10.4):
 * loading a dimension the way colibri does (elements, links, every attribute value) and reading cells. Prints its
 * results; the request counts come from the server's access log.
 */
final class XmlaMeasurement {

	private XmlaMeasurement() {
	}

	record Result(String what, long millis, long items, long attributeValues, long heapMb) {
		@Override
		public String toString() {
			return String.format("MEASURE %-45s %7d ms  %8d items  %8d attribute values  heap %5d MB", what, millis, items, attributeValues, heapMb);
		}
	}

	private static long heapMb() {
		MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
		return memory.getHeapMemoryUsage().getUsed() / (1024 * 1024);
	}

	/**
	 * How far the heap rose above its level after a garbage collection while {@code work} ran (sampled every 20 ms),
	 * in MB. An upper bound of what the work held: the heap also holds garbage between collections.
	 */
	static long peakHeapMb(Runnable work) {
		MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
		System.gc();
		long base = memory.getHeapMemoryUsage().getUsed();
		long[] peak = { base };
		Thread sampler = Thread.ofPlatform().daemon().start(() -> {
			while (!Thread.currentThread().isInterrupted()) {
				peak[0] = Math.max(peak[0], memory.getHeapMemoryUsage().getUsed());
				try {
					Thread.sleep(20);
				} catch (InterruptedException e) {
					return;
				}
			}
		});
		try {
			work.run();
		} finally {
			sampler.interrupt();
		}
		return (Math.max(peak[0], memory.getHeapMemoryUsage().getUsed()) - base) / (1024 * 1024);
	}

	static <T> T timed(String what, Supplier<T> work) {
		long start = System.nanoTime();
		T result = work.get();
		System.out.println("MEASURE " + what + ": " + (System.nanoTime() - start) / 1_000_000 + " ms");
		return result;
	}

	/** Everything colibri reads of a dimension: elements, children and parents of each, every attribute value. */
	static Result loadDimension(String label, IDimension dimension) {
		System.gc();
		long start = System.nanoTime();
		IElement[] elements = dimension.getElements();
		long links = 0;
		long values = 0;
		IAttribute[] attributes = dimension.getAttributes();
		for (IElement e : elements) {
			links += e.getChildren().length + e.getParents().length;
			for (IAttribute a : attributes) {
				if (e.getAttributeValue(a) != null) {
					values++;
				}
			}
		}
		long millis = (System.nanoTime() - start) / 1_000_000;
		Result r = new Result(label + " " + dimension.getName() + " (" + links + " link ends, " + attributes.length + " attributes)", millis,
				elements.length, values, heapMb());
		System.out.println(r);
		return r;
	}

	/** Reads the cells of an area, counting them. */
	static Result readCells(String label, ICube cube, IElement[][] area) {
		System.gc();
		long start = System.nanoTime();
		ICellsExporter exporter = cube.getCellsExporter(area, new CellExportContext(CellsExportType.BOTH, 100000, true, false, true));
		long cells = 0;
		while (exporter.hasNext()) {
			exporter.next();
			cells++;
		}
		Result r = new Result(label + " cells of " + cube.getName(), (System.nanoTime() - start) / 1_000_000, cells, 0, heapMb());
		System.out.println(r);
		return r;
	}

	static IDimension dimension(IConnection connection, String database, String dimension) {
		IDatabase db = connection.getDatabaseByName(database);
		return db.getDimensionByName(dimension);
	}
}

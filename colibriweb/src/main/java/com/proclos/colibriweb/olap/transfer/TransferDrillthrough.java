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

package com.proclos.colibriweb.olap.transfer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DistributedDrillthroughDescriptor;
import com.proclos.etl.core.persistence.DrillthroughProvider;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatusCode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import jakarta.persistence.EntityManager;

/**
 * Drill-through on a transferred copy (OLAP transfer): the copy carries no drill-through data, so the target sends the request to
 * the source, which runs it against its own store as a drill-through there would ({@link DrillthroughProvider}, distributed stores
 * included) and answers with the rows. The request names the dimensions and the selected elements, already resolved to real
 * elements by the target (dynamic elements to their children), and the attribute mapping the result columns use.
 */
public final class TransferDrillthrough {

	private TransferDrillthrough() {
	}

	public record Request(String database, String cube, List<String> dimensions, List<List<String>> elements, Map<String, String> mapping,
			Integer sampleSize) {
	}

	public record Column(String name, String type) {
	}

	/** {@code code}: OK, WARN (some shards missing) or ERROR ({@code message}). */
	public record Result(String code, String message, String shardingDimension, List<Column> columns, List<List<String>> rows) {

		static Result error(String message) {
			return new Result(DrillthroughStatusCode.ERROR.name(), message, null, List.of(), List.of());
		}
	}

	/** Whether the source has drill-through data for a cube, and along which dimension it is distributed. */
	public record Availability(boolean available, boolean distributed, String shardingDimension) {
	}

	/** The drill-through store of a cube, as a view finds it ({@code <DATABASE>.<CUBE>}). */
	static StoreInfo store(EntityManager em, String database, String cube) {
		return em.createQuery("from StoreInfo s where upper(s.locator) = :locator", StoreInfo.class).setParameter("locator", (database + "." + cube).toUpperCase())
				.setMaxResults(1).getResultStream().findFirst().orElse(null);
	}

	private static String shardingDimension(StoreInfo store) {
		if (store == null || !Boolean.TRUE.equals(store.getDistributed())) {
			return null;
		}
		try {
			DistributedDrillthroughDescriptor d = new DistributedDrillthroughDescriptor();
			d.fromXMLString(store.getSqlQuery());
			return d.getShardingDimension();
		} catch (Exception e) {
			return null;
		}
	}

	public static Availability availability(EntityManager em, String database, String cube) {
		StoreInfo store = store(em, database, cube);
		return new Availability(store != null, store != null && Boolean.TRUE.equals(store.getDistributed()), shardingDimension(store));
	}

	/** Runs a relayed drill-through on this installation (the source), waiting at most {@code timeout}. */
	public static Result run(EntityManager em, IConnection connection, Request r, Duration timeout) {
		StoreInfo store = store(em, r.database(), r.cube());
		if (store == null) {
			return Result.error("No drill-through data for cube " + r.cube() + " at the source");
		}
		IDatabase db = connection.getDatabaseByName(r.database());
		if (db == null) {
			return Result.error("No database " + r.database() + " at the source");
		}
		if (!db.isLoaded()) {
			db.load();
		}
		int n = r.dimensions().size();
		IDimension[] dimensions = new IDimension[n];
		IElement[][] elements = new IElement[n][];
		for (int i = 0; i < n; i++) {
			dimensions[i] = db.getDimensionByName(r.dimensions().get(i));
			if (dimensions[i] == null) {
				return Result.error("No dimension " + r.dimensions().get(i) + " in " + r.database() + " at the source");
			}
			List<IElement> found = new ArrayList<>();
			for (String name : r.elements().get(i)) {
				IElement e = dimensions[i].getElementByName(name);
				if (e != null) {
					found.add(e);
				}
			}
			elements[i] = found.toArray(new IElement[0]);
		}
		DrillthroughProvider provider = new DrillthroughProvider(connection, r.mapping());
		DrillthroughProvider.DrillthroughStatus status = provider.executeDrillthrough(store, dimensions, elements, r.sampleSize());
		Future<IProcessor> future = status.getProcessor();
		if (future == null) {
			return Result.error(status.getMessage() != null ? status.getMessage() : "The drill-through could not be started at the source");
		}
		IProcessor processor = null;
		try {
			processor = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
			if (processor == null || status.getCode() == DrillthroughStatusCode.ERROR) {
				return Result.error(status.getMessage() != null ? status.getMessage() : "The drill-through failed at the source");
			}
			Row row = processor.current();
			List<Column> columns = new ArrayList<>(row.size());
			for (int i = 0; i < row.size(); i++) {
				Class<?> type = row.getColumn(i).getValueType();
				columns.add(new Column(row.getColumn(i).getName(), type != null ? type.getName() : null));
			}
			List<List<String>> rows = new ArrayList<>();
			int limit = r.sampleSize() != null && r.sampleSize() > 0 ? r.sampleSize() : Integer.MAX_VALUE;
			while (rows.size() < limit && processor.next() != null) {
				row = processor.current();
				List<String> values = new ArrayList<>(row.size());
				for (int i = 0; i < row.size(); i++) {
					Object v = row.getColumn(i).getValue();
					values.add(v != null ? v.toString() : null);
				}
				rows.add(values);
			}
			return new Result(status.getCode().name(), status.getMessage(), shardingDimension(store), columns, rows);
		} catch (java.util.concurrent.TimeoutException e) {
			return Result.error("Timeout for the drill-through at the source exceeded; use a smaller selection");
		} catch (Exception e) {
			return Result.error("The drill-through failed at the source: " + e.getMessage());
		} finally {
			if (processor != null) {
				try {
					processor.close();
				} catch (Exception e) {
					// closed anyway
				}
			}
		}
	}

	/** The target's processor over a result. */
	public static IProcessor processor(Result result) {
		RowsProcessor p = new RowsProcessor(result.columns(), result.rows());
		try {
			p.initialize();
		} catch (com.proclos.etl.core.component.ComponentRuntimeException e) {
			throw new IllegalStateException("The drill-through rows can't be read: " + e.getMessage(), e);
		}
		return p;
	}
}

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatus;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatusCode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/** The time limit of a drill-through holds for the request, however many shards it reads, and no result is left open. */
@Timeout(30)
class DrillthroughTimeoutTest {

	private IDatastoreManager saved;
	private final Map<String, IStore> stores = new HashMap<>();
	private final List<IElement> shards = new ArrayList<>();
	private final Set<String> closed = ConcurrentHashMap.newKeySet();
	private final CountDownLatch slow = new CountDownLatch(1); // what the slow shards wait for

	@BeforeEach
	void installStores() {
		saved = DatastoreManager.getInstance();
		DatastoreManager.setInstance(proxy(IDatastoreManager.class, (name, args) -> "get".equals(name) ? stores.get((String) args[0]) : null));
	}

	@AfterEach
	void restoreStores() {
		slow.countDown();
		DatastoreManager.setInstance(saved);
	}

	@Test
	void slowShardsShareOneLimit() throws Exception {
		for (int i = 0; i < 5; i++) {
			shard("slow" + i, () -> slow.await());
		}
		shard("fast", () -> { }); // the last one asked, ready long before
		long start = System.nanoTime();
		DrillthroughStatus status = run(1);
		IProcessor result = status.getProcessor().get();
		long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		assertTrue(millis >= 900 && millis < 3000, millis + " ms");
		assertEquals(DrillthroughStatusCode.WARN, status.getCode());
		assertNotNull(result);
		assertEquals("fast", result.getName());
		assertTrue(status.getMessage().contains("slow0, slow1"), status.getMessage());
		slow.countDown();
		awaitClosed("slow0", "slow1", "slow2", "slow3", "slow4");
	}

	@Test
	void whereAllShardsAreRequiredASlowOneFailsTheRequest() throws Exception {
		shard("fast", () -> { });
		shard("slow", () -> slow.await());
		DrillthroughStatus status = run(1, true);
		assertNull(status.getProcessor().get());
		assertEquals(DrillthroughStatusCode.ERROR, status.getCode());
		assertTrue(status.getMessage().endsWith("not ready within 1 s: slow"), status.getMessage());
		slow.countDown();
		awaitClosed("fast", "slow");
	}

	@Test
	void whereAllShardsAreRequiredAndReadyTheyAreReturned() throws Exception {
		shard("fast", () -> { });
		DrillthroughStatus status = run(10, true);
		assertEquals("fast", status.getProcessor().get().getName());
		assertEquals(DrillthroughStatusCode.OK, status.getCode());
	}

	@Test
	void afterAFailureTheOtherShardsAreClosed() throws Exception {
		shard("first", () -> { });
		shard("broken", () -> {
			throw new IllegalStateException("no table");
		});
		shard("later", () -> slow.await());
		DrillthroughStatus status = run(10);
		assertNull(status.getProcessor().get());
		assertEquals(DrillthroughStatusCode.ERROR, status.getCode());
		assertTrue(status.getMessage().contains("no table"), status.getMessage());
		slow.countDown();
		awaitClosed("first", "later");
	}

	@Test
	void aStoreWithoutShards() throws Exception {
		shard("slow", () -> slow.await());
		DrillthroughProvider provider = new DrillthroughProvider(null, null);
		provider.setTimeout(1);
		DrillthroughStatus status = provider.executeDrillthrough(stores.get("db.slow"), new IDimension[0], new IElement[0][], 10);
		assertNull(status.getProcessor().get());
		assertEquals(DrillthroughStatusCode.ERROR, status.getCode());
		slow.countDown();
		awaitClosed("slow");
	}

	private void awaitClosed(String... names) throws InterruptedException {
		Set<String> expected = Set.of(names);
		for (int i = 0; i < 100 && !closed.equals(expected); i++) {
			Thread.sleep(50);
		}
		assertEquals(expected, closed);
	}

	private DrillthroughStatus run(int seconds) {
		return run(seconds, false);
	}

	private DrillthroughStatus run(int seconds, boolean allShardsRequired) {
		IElement root = proxy(IElement.class, (name, args) -> "getName".equals(name) ? "All" : "getChildCount".equals(name) ? shards.size() : null);
		List<IElement> all = new ArrayList<>(List.of(root));
		all.addAll(shards);
		IDimension system = proxy(IDimension.class, (name, args) -> switch (name) {
		case "getName" -> "System";
		case "getRootElements" -> new IElement[] { root };
		case "getDescendants" -> all;
		default -> null;
		});
		ICube cube = proxy(ICube.class, (name, args) -> "getDimensions".equals(name) ? new IDimension[0] : null);
		IDatabase database = proxy(IDatabase.class, (name, args) -> "getCubeByName".equals(name) ? cube : null);
		IConnection connection = proxy(IConnection.class, (name, args) -> "getDatabaseByName".equals(name) ? database : null);
		IStore distributed = proxy(IStore.class, (name, args) -> switch (name) {
		case "getDistributed" -> Boolean.TRUE;
		case "getSqlQuery" -> "<Descriptor sourceid=\"ID\" sharding=\"System\"/>";
		default -> null;
		});
		DrillthroughProvider provider = new DrillthroughProvider(connection, null);
		provider.setTimeout(seconds);
		provider.setAllShardsRequired(allShardsRequired);
		return provider.executeDrillthrough(distributed, new IDimension[] { system }, new IElement[1][], 10);
	}

	// --- stand-ins -------------------------------------------------------------------------------------------

	private interface Work {
		void run() throws Exception;
	}

	private interface Body {
		Object call(String method, Object[] args) throws Exception;
	}

	/** A shard whose store does the work before it returns its rows. They are asked in the order they are added. */
	private void shard(String shard, Work work) {
		Row row = new Row();
		Column value = new Column("Value");
		value.setValueType(String.class);
		row.addColumn(value);
		IProcessor[] result = new IProcessor[1];
		IComponent owner = proxy(IComponent.class, (name, args) -> "initProcessor".equals(name) ? result[0] : null);
		IProcessor source = proxy(IProcessor.class, (name, args) -> "getOwner".equals(name) ? owner : null);
		result[0] = proxy(IProcessor.class, (name, args) -> {
			if ("close".equals(name)) {
				closed.add(shard);
			}
			return switch (name) {
			case "getName" -> shard;
			case "current" -> row;
			case "getOwner" -> owner;
			case "getSourceProcessor" -> source;
			default -> null;
			};
		});
		IProcessor columns = proxy(IProcessor.class, (name, args) -> "current".equals(name) ? row : null);
		stores.put("db." + shard, proxy(IStore.class, (name, args) -> {
			if ("getFilteredProcessor".equals(name)) {
				work.run();
				return result[0];
			}
			return "getProcessor".equals(name) ? columns : null;
		}));
		int position = 100 - shards.size();
		shards.add(proxy(IElement.class, (name, args) -> switch (name) {
		case "getName" -> shard;
		case "getAttributeValue" -> "db." + shard;
		case "getPosition" -> position;
		default -> null;
		}));
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Body body) {
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, args) -> switch (m.getName()) {
		case "hashCode" -> System.identityHashCode(p);
		case "equals" -> p == args[0];
		case "toString" -> type.getSimpleName();
		default -> {
			Object r = body.call(m.getName(), args);
			yield r == null && m.getReturnType() == boolean.class ? (Object) false : r == null && m.getReturnType() == int.class ? (Object) 0 : r;
		}
		});
	}
}

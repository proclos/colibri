package com.proclos.etl.core.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * A distributed drill-through whose filter selects no elements returns an empty result with the columns a real result
 * would have: the sharding dimension first, then the columns of the first readable shard store.
 */
class DistributedDrillthroughColumnsTest {

    private IDatastoreManager saved;
    private final Map<String, IStore> stores = new java.util.HashMap<>();

    @BeforeEach
    void installStores() {
        saved = DatastoreManager.getInstance();
        DatastoreManager.setInstance(proxy(IDatastoreManager.class, (name, args) -> "get".equals(name) ? stores.get((String) args[0]) : null));
    }

    @AfterEach
    void restoreStores() {
        DatastoreManager.setInstance(saved);
    }

    @Test
    void theColumnsAreTheShardingDimensionAndAShardsColumns() throws Exception {
        // the newest shard (highest position, tried first) has no store; the next one has
        stores.put("SALES_Y2026.ORDERS", shardStore());
        IDimension system = system(leaf("sales-2027", "SALES_Y2027.ORDERS", 2), leaf("sales-2026", "SALES_Y2026.ORDERS", 1));

        Map<String, Class<?>> columns = new DrillthroughProvider(null, null).getDistributedColumnTypes(distributedStore(), new IDimension[] { system });

        assertEquals(List.of("System", "Event", "Value"), new ArrayList<>(columns.keySet()));
        assertEquals(String.class, columns.get("System"));
        assertEquals(Double.class, columns.get("Value"));
    }

    @Test
    void noReadableShardGivesNoColumns() throws Exception {
        IDimension system = system(leaf("sales-2027", "SALES_Y2027.ORDERS", 1));
        assertTrue(new DrillthroughProvider(null, null).getDistributedColumnTypes(distributedStore(), new IDimension[] { system }).isEmpty());
    }

    // --- stand-ins -------------------------------------------------------------------------------------------

    private interface Body {
        Object call(String method, Object[] args) throws Exception;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Body body) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, args) -> switch (m.getName()) {
        case "hashCode" -> System.identityHashCode(p);
        case "equals" -> p == args[0];
        case "toString" -> type.getSimpleName();
        default -> {
            Object r = body.call(m.getName(), args);
            if (r == null && m.getReturnType() == boolean.class) {
                yield false;
            }
            yield r == null && m.getReturnType() == int.class ? 0 : r;
        }
        });
    }

    private static IStore distributedStore() {
        return proxy(IStore.class, (name, args) -> switch (name) {
        case "getDistributed" -> Boolean.TRUE;
        case "getSqlQuery" -> "<Descriptor sourceid=\"ID\" sharding=\"System\"/>";
        default -> null;
        });
    }

    private static IStore shardStore() {
        Row row = new Row();
        Column event = new Column("Event");
        event.setValueType(String.class);
        Column value = new Column("Value");
        value.setValueType(Double.class);
        row.addColumn(event);
        row.addColumn(value);
        IProcessor processor = proxy(IProcessor.class, (name, args) -> "current".equals(name) ? row : null);
        return proxy(IStore.class, (name, args) -> "getProcessor".equals(name) ? processor : null);
    }

    private static IElement leaf(String name, String id, int position) {
        return proxy(IElement.class, (method, args) -> switch (method) {
        case "getName" -> name;
        case "getAttributeValue" -> id;
        case "getPosition" -> position;
        default -> null;
        });
    }

    private static IDimension system(IElement... leaves) {
        IElement root = proxy(IElement.class, (method, args) -> switch (method) {
        case "getName" -> "Alle Systeme";
        case "getChildCount" -> leaves.length;
        default -> null;
        });
        List<IElement> all = new ArrayList<>(List.of(root));
        all.addAll(List.of(leaves));
        return proxy(IDimension.class, (method, args) -> switch (method) {
        case "getName" -> "System";
        case "getRootElements" -> new IElement[] { root };
        case "getDescendants" -> all;
        default -> null;
        });
    }
}

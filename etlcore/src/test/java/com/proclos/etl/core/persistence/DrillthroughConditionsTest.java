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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatus;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatusCode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/** Which condition a drill-through puts on each column for the selected elements, and how ids become names. */
@Timeout(30)
class DrillthroughConditionsTest {

	private String condition;

	/** A dimension "All" (or no single root) over the elements a, b, c …, with the ids 1, 2, 3 … */
	private static IDimension dimension(String name, boolean oneRoot, int size) {
		List<IElement> leaves = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			leaves.add(element(String.valueOf((char) ('a' + i)), i + 1));
		}
		IElement all = element("All", 0, leaves.toArray(IElement[]::new));
		return proxy(IDimension.class, (method, args) -> switch (method) {
		case "getName" -> name;
		case "getRootElements" -> oneRoot ? new IElement[] { all } : leaves.toArray(IElement[]::new);
		case "getElementByName" -> "All".equals(args[0]) ? all : leaves.stream().filter(e -> e.getName().equals(args[0])).findFirst().orElse(null);
		case "getElementById" -> leaves.stream().filter(e -> ((Number) args[0]).longValue() == e.getId()).findFirst().orElse(null);
		default -> null;
		});
	}

	private static IElement element(String name, int id, IElement... children) {
		return proxy(IElement.class, (method, args) -> switch (method) {
		case "getName" -> name;
		case "getId" -> (long) id;
		case "getChildCount" -> children.length;
		case "getChildren" -> children;
		default -> null;
		});
	}

	/** Runs a drill-through on a store whose columns have this type; what it is asked for, e.g. {@code D 2 [a, b]}. */
	private DrillthroughStatus run(Class<?> type, Map<String, String> mapping, IDimension dimension, String... selected) {
		Row row = new Row();
		Column column = new Column("D");
		column.setValueType(type);
		row.addColumn(column);
		IComponent owner = proxy(IComponent.class, (method, args) -> {
			if ("initProcessor".equals(method)) {
				((IProcessor) args[0]).initialize();
				return args[0];
			}
			return null;
		});
		int[] read = { 0 };
		IProcessor rows = proxy(IProcessor.class, (method, args) -> switch (method) {
		case "getOwner" -> owner;
		case "current" -> row;
		case "next" -> {
			if (read[0]++ == 3) {
				yield null;
			}
			column.setValue(read[0] == 3 ? (Object) 99 : (Object) read[0]); // the last one is in no dimension
			yield row;
		}
		default -> null;
		});
		IStore store = proxy(IStore.class, (method, args) -> {
			if ("getFilteredProcessor".equals(method)) {
				condition = String.join(",", (String[]) args[0]) + " " + Arrays.toString((int[]) args[2]) + " " + new TreeSet<>(List.of((String[]) args[1]));
				return rows;
			}
			return "getProcessor".equals(method) ? rows : null;
		});
		IElement[] elements = selected == null ? null : Arrays.stream(selected).map(n -> element(n, -1)).toArray(IElement[]::new);
		DrillthroughProvider provider = new DrillthroughProvider(null, mapping);
		return provider.executeDrillthrough(store, new IDimension[] { dimension }, new IElement[][] { elements }, 10);
	}

	private void assertCondition(String expected, Class<?> type, IDimension dimension, String... selected) throws Exception {
		condition = null;
		DrillthroughStatus status = run(type, null, dimension, selected);
		assertNotNull(status.getProcessor(), status.getMessage());
		assertNotNull(status.getProcessor().get(), status.getMessage());
		assertEquals(expected, condition);
	}

	@Test
	void theSelectedElementsAsNamesOrIds() throws Exception {
		assertCondition("D [1] [b]", String.class, dimension("D", true, 6), "b");
		assertCondition("D [1] [2]", Integer.class, dimension("D", true, 6), "b");
		assertCondition("D [3] [a, b, d]", String.class, dimension("D", false, 6), "a", "b", "d");
	}

	@Test
	void noConditionWhereEverythingIsSelected() throws Exception {
		assertCondition(" [] []", String.class, dimension("D", true, 6), (String[]) null);
		assertCondition(" [] []", String.class, dimension("D", true, 6), "All");
		assertCondition(" [] []", String.class, dimension("D", false, 3), "a", "b", "c");
		assertCondition(" [] []", String.class, dimension("D", false, 3), "All");
	}

	/** Of more than two thirds, those left out are named: a negative number is "not one of these". */
	@Test
	void thoseLeftOutWhereMostAreSelected() throws Exception {
		assertCondition("D [-1] [e]", String.class, dimension("D", true, 5), "a", "b", "c", "d");
		assertCondition("D [-2] [5, 6]", Integer.class, dimension("D", true, 6), "a", "b", "c", "d");
	}

	/** Without its condition the result would have rows nobody asked for. */
	@Test
	void anUnknownElementIsAnErrorNotAllRows() {
		DrillthroughStatus status = run(String.class, null, dimension("D", true, 3), "x");
		assertNull(status.getProcessor());
		assertEquals(DrillthroughStatusCode.ERROR, status.getCode());
		assertTrue(status.getMessage().contains("not in the dimensions"), status.getMessage());
		assertNull(condition);
	}

	@Test
	void idsBecomeNamesAndUnknownOnesStay() throws Exception {
		IProcessor p = run(Integer.class, Map.of("*", com.proclos.etl.core.util.NamingUtil.getElementnameElement()), dimension("D", true, 3), (String[]) null).getProcessor().get();
		List<String> values = new ArrayList<>();
		for (Row r = p.next(); r != null; r = p.next()) {
			values.add(r.getColumn(0).getValueAsString());
		}
		assertEquals(List.of("a", "b", "99"), values);
	}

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
			yield r == null && m.getReturnType() == boolean.class ? (Object) false : r == null && m.getReturnType() == int.class ? (Object) 0 : r;
		}
		});
	}
}

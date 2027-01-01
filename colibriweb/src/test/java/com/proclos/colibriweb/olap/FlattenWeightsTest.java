package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IElement;

/**
 * How a consolidated child of a dynamic element with Full Compute is flattened to its leaves ({@code OlapUtil.collectLeaves}):
 * the weights along the path multiply, a leaf reached twice counts twice - as a consolidation and fluxolap's expand_to_base.
 */
class FlattenWeightsTest {

	/** A minimal tree element: name, children with their weights. */
	private static final class Node {
		final String name;
		final List<Node> children = new ArrayList<>();
		final Map<Node, Double> weightUnder = new HashMap<>();
		IElement element;

		Node(String name) {
			this.name = name;
			this.element = (IElement) Proxy.newProxyInstance(IElement.class.getClassLoader(), new Class<?>[] { IElement.class }, (proxy, method, args) -> switch (method.getName()) {
				case "getName" -> name;
				case "getChildren" -> children.stream().map(c -> c.element).toArray(IElement[]::new);
				case "getChildCount" -> children.size();
				case "getWeight" -> children.isEmpty() && weightUnder.isEmpty() ? 1.0 : weightOf((IElement) args[0]);
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				case "toString" -> name;
				default -> null;
			});
		}

		private Double weightOf(IElement parent) {
			return weightUnder.entrySet().stream().filter(e -> e.getKey().element == parent).map(Map.Entry::getValue).findFirst().orElse(1.0);
		}

		Node add(Node child, double weight) {
			children.add(child);
			child.weightUnder.put(this, weight);
			return this;
		}
	}

	private static Map<String, Double> leaves(Node consolidated, double weight) {
		Map<IElement, Double> leaves = new LinkedHashMap<>();
		OlapUtil.collectLeaves(consolidated.element, weight, leaves);
		Map<String, Double> byName = new LinkedHashMap<>();
		leaves.forEach((k, v) -> byName.put(k.getName(), v));
		return byName;
	}

	@Test
	void weightsMultiplyAlongThePath() {
		Node a = new Node("a");
		Node b = new Node("b");
		Node storno = new Node("Storno").add(a, 1).add(b, 2);
		Node total = new Node("Total").add(storno, -1);
		// Total under the dynamic element with weight 3: a = 3 * -1 * 1, b = 3 * -1 * 2 (before: 3 for both)
		assertEquals(Map.of("a", -3.0, "b", -6.0), leaves(total, 3));
	}

	@Test
	void aLeafReachedTwiceCountsTwice() {
		Node a = new Node("a");
		Node b = new Node("b");
		Node left = new Node("Left").add(a, 1);
		Node right = new Node("Right").add(a, 1).add(b, 1);
		Node total = new Node("Total").add(left, 1).add(right, 1);
		assertEquals(Map.of("a", 2.0, "b", 1.0), leaves(total, 1));
	}
}

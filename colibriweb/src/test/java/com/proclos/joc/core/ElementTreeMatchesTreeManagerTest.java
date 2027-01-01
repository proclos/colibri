package com.proclos.joc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.IcuCollationUtil;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * {@link TreeDimension} (joc-core, written new) against etlcore's {@link TreeManager}, whose behaviour is the
 * specification (plan olap-connector-spi.md §4 A): the same operations on both, then everything a caller can observe
 * compared by element names.
 */
class ElementTreeMatchesTreeManagerTest {

	private static final ElementType N = ElementType.ELEMENT_NUMERIC;
	private static final ElementType S = ElementType.ELEMENT_STRING;
	private static final ElementType C = ElementType.ELEMENT_CONSOLIDATED;

	private static TreeDimension newTree(String name) {
		return new TreeDimension(name, IcuCollationUtil::sanitize);
	}

	private static List<String> names(Iterable<? extends IElement> elements) {
		List<String> result = new ArrayList<>();
		elements.forEach(e -> result.add(e == null ? null : e.getName()));
		return result;
	}

	private static List<String> names(IElement[] elements) {
		return names(Arrays.asList(elements));
	}

	/** Everything observable about a dimension, as text, so a mismatch shows where. */
	private static Map<String, Object> snapshot(IDimension d) {
		Map<String, Object> s = new TreeMap<>();
		s.put("elements", names(d.getElements()));
		s.put("roots", names(d.getRootElements()));
		s.put("bases", names(d.getBasesElements()));
		s.put("baseCount", d.getBaseElementCount());
		s.put("levels", d.getLevelsCount());
		s.put("hasConsolidated", d.hasConsolidatedElements());
		s.put("keys", new ArrayList<>(d.getKeySet()));
		List<String> attributes = new ArrayList<>();
		for (IAttribute a : d.getAttributes()) {
			attributes.add(a.getName() + ":" + a.getType() + ":" + a.getKey());
		}
		s.put("attributes", attributes);
		for (IElement e : d.getElements()) {
			String p = "e." + e.getName() + ".";
			s.put(p + "type", e.getType());
			s.put(p + "key", e.getKey());
			s.put(p + "position", e.getPosition());
			s.put(p + "children", names(e.getChildren()));
			s.put(p + "parents", names(e.getParents()));
			List<Double> weights = new ArrayList<>();
			for (IElement parent : e.getParents()) {
				weights.add(e.getWeight(parent));
			}
			s.put(p + "weights", weights);
			s.put(p + "ancestors", names(d.getAncestors(e, true)));
			s.put(p + "descendants", names(d.getDescendants(e, false)));
			for (IAttribute a : d.getAttributes()) {
				s.put(p + "attr." + a.getName(), e.getAttributeValue(a));
			}
			s.put(p + "uniqueSet", consolidationNames(d.getConsolidationSet(e, true)));
			s.put(p + "set", consolidationNames(d.getConsolidationSet(e, false)));
		}
		s.put("consolidations", consolidationNames(Arrays.asList(d.getConsolidations())));
		s.put("allSet", consolidationNames(d.getConsolidationSet(null, false)));
		s.put("allUniqueSet", consolidationNames(d.getConsolidationSet(null, true)));
		s.put("descendantsOfRoot", names(d.getDescendants(null, false)));
		s.put("weightsMap", new TreeMap<>(d.getWeightsMap()));
		Map<String, List<String>> children = new TreeMap<>();
		d.getChildrenMap().forEach((k, v) -> children.put(k, names(v)));
		s.put("childrenMap", children);
		if (d.getAttributes().length > 0) {
			IAttribute first = d.getAttributes()[0];
			Map<String, List<String>> search = new TreeMap<>();
			d.getAttributeSearch(first).forEach((k, v) -> search.put(k, names(v)));
			s.put("search", search);
		}
		return s;
	}

	private static List<String> consolidationNames(Iterable<? extends IConsolidation> consolidations) {
		List<String> result = new ArrayList<>();
		for (IConsolidation c : consolidations) {
			result.add(c.getParent().getName() + ">" + c.getChild().getName() + "@" + c.getWeight());
		}
		return result;
	}

	private static void assertMatches(IDimension expected, IDimension actual) {
		Map<String, Object> e = snapshot(expected);
		Map<String, Object> a = snapshot(actual);
		for (String key : e.keySet()) {
			Object ev = e.get(key);
			Object av = a.get(key);
			if (ev instanceof List<?> el && av instanceof List<?> al && !el.equals(al)) {
				int i = 0;
				while (i < Math.min(el.size(), al.size()) && java.util.Objects.equals(el.get(i), al.get(i))) {
					i++;
				}
				assertEquals(el.subList(i, Math.min(el.size(), i + 4)), al.subList(i, Math.min(al.size(), i + 4)),
						key + " differs at " + i + " (sizes " + el.size() + "/" + al.size() + ")");
			}
			assertEquals(ev, av, key);
		}
		assertEquals(e.keySet(), a.keySet());
	}

	/** Applies the same step to both and compares. */
	private static void both(TreeManager m, TreeDimension t, Function<IDimension, Object> step) {
		step.apply(m);
		step.apply(t);
		assertMatches(m, t);
	}

	private static IConsolidation[] links(IDimension d, Object... parentChildWeight) {
		List<IConsolidation> result = new ArrayList<>();
		for (int i = 0; i < parentChildWeight.length; i += 3) {
			result.add(d.newConsolidation(d.getElementByName((String) parentChildWeight[i]), d.getElementByName((String) parentChildWeight[i + 1]),
					(Double) parentChildWeight[i + 2]));
		}
		return result.toArray(new IConsolidation[0]);
	}

	@Test
	void elementsLinksAndAttributes() {
		TreeManager m = new TreeManager("Products");
		TreeDimension t = newTree("Products");
		both(m, t, d -> {
			d.addElements(new String[] { "All", "Food", "Drinks", "Bread", "Milk", "Beer", "Wine", "Note" }, new ElementType[] { C, C, C, N, N, N, N, S });
			return null;
		});
		both(m, t, d -> {
			d.updateConsolidations(links(d, "All", "Food", 1.0, "All", "Drinks", 1.0, "Food", "Bread", 1.0, "Food", "Milk", 1.0, "Drinks", "Milk", 0.5,
					"Drinks", "Beer", 1.0, "Drinks", "Wine", -1.0));
			return null;
		});
		// relinked: cycles, self links and duplicates are left out, elements without a parent are roots again
		both(m, t, d -> {
			d.updateConsolidations(links(d, "All", "Food", 1.0, "Food", "Bread", 1.0, "Bread", "All", 1.0, "Food", "Food", 1.0, "Food", "Bread", 2.0,
					"All", "Drinks", 1.0, "Drinks", "Milk", 0.5, "Food", "Milk", 1.0, "Drinks", "Wine", 3.0));
			return null;
		});
		both(m, t, d -> {
			d.addAttribute("Colour", S);
			d.addAttribute("Price", N);
			d.addAttributeValues(d.getAttributeByName("colour"), new IElement[] { d.getElementByName("Bread"), d.getElementByName("Milk") },
					new Object[] { "  brown ", "white" });
			d.addAttributeValues(d.getAttributeByName("Price"), new IElement[] { d.getElementByName("Bread"), d.getElementByName("Wine") },
					new Object[] { 2.5, null });
			d.addAttributeValues(d.getAttributeByName("Colour"), new IElement[] { d.getElementByName("Wine") }, new Object[] { "   " });
			return null;
		});
		both(m, t, d -> {
			d.removeAttributeValues(d.getAttributeByName("Colour"), new IElement[] { d.getElementByName("Milk") });
			return null;
		});
		both(m, t, d -> d.renameElement("Beer", "Lager"));
		both(m, t, d -> {
			d.removeConsolidations(new IElement[] { d.getElementByName("Drinks") });
			return null;
		});
		both(m, t, d -> {
			d.removeElements(new IElement[] { d.getElementByName("Food"), d.getElementByName("Note") });
			return null;
		});
		both(m, t, d -> {
			d.removeConsolidations(new IElement[] { d.getElementByName("All") });
			return null;
		});
		both(m, t, d -> d.removeAllConsolidations());
		both(m, t, d -> {
			d.removeAttributes(new IAttribute[] { d.getAttributeByName("Price") });
			return null;
		});
		assertEquals(m.getAttributeValue(m.getAttributeByName("Colour"), m.getElementByName("bread"), true),
				t.getAttributeValue(t.getAttributeByName("Colour"), t.getElementByName("bread"), true));
	}

	@Test
	void keysFoldCaseAndForm() {
		TreeManager m = new TreeManager("D");
		TreeDimension t = newTree("D");
		both(m, t, d -> d.addBaseElement("Straße ", N));
		assertNotNull(t.getElementByName("STRASSE"));
		assertNotNull(m.getElementByName("STRASSE"));
		both(m, t, d -> d.addBaseElement("strasse", N)); // the same key: no second element
		assertEquals(1, t.getElements().length);
	}

	@Test
	void moveElementsSortsByPosition() {
		TreeManager m = new TreeManager("D");
		TreeDimension t = newTree("D");
		both(m, t, d -> {
			d.addElements(new String[] { "a", "b", "c", "d" }, new ElementType[] { C, N, N, N });
			d.updateConsolidations(links(d, "a", "b", 1.0, "a", "c", 1.0, "a", "d", 1.0));
			return null;
		});
		both(m, t, d -> {
			d.moveElements(new IElement[] { d.getElementByName("d"), d.getElementByName("a") }, new Integer[] { -5, 10 });
			return null;
		});
	}

	@Test
	void missingElementsFail() {
		TreeDimension t = newTree("D");
		t.addBaseElement("a", N);
		assertThrows(JocException.class, () -> t.renameElement("x", "y"));
		IElement foreign = new TreeDimension("other").addBaseElement("x", N);
		assertThrows(JocException.class, () -> t.addAttributeValues(t.addAttribute("A", S), new IElement[] { foreign }, new Object[] { "v" }));
		assertThrows(JocException.class, () -> t.addBaseElement("", N));
		assertNull(t.getElementByName("x"));
	}

	/** Random trees with multiple parents, compared after building and after removing a few elements. */
	@Test
	void randomTrees() {
		Random random = new Random(20261114);
		for (int round = 0; round < 25; round++) {
			TreeManager m = new TreeManager("R");
			TreeDimension t = newTree("R");
			int size = 5 + random.nextInt(40);
			String[] names = new String[size];
			ElementType[] types = new ElementType[size];
			for (int i = 0; i < size; i++) {
				names[i] = "E" + i;
				types[i] = random.nextInt(5) == 0 ? S : N;
			}
			both(m, t, d -> {
				d.addElements(names, types);
				return null;
			});
			List<Object> spec = new ArrayList<>();
			for (int i = 0; i < size * 2; i++) {
				// acyclic and without self links: which of two competing links closing a cycle is refused is up to each
				// implementation's order (see linksRestoreRoots for a cycle with one answer)
				int parent = random.nextInt(size - 1);
				int child = parent + 1 + random.nextInt(size - parent - 1);
				spec.add(names[parent]);
				spec.add(names[child]);
				spec.add(random.nextBoolean() ? 1.0 : (double) random.nextInt(4));
			}
			both(m, t, d -> {
				d.updateConsolidations(links(d, spec.toArray()));
				return null;
			});
			List<Object> relink = new ArrayList<>();
			for (int i = 0; i < size; i++) {
				int parent = random.nextInt(size - 1);
				relink.add(names[parent]);
				relink.add(names[parent + 1 + random.nextInt(size - parent - 1)]);
				relink.add(random.nextBoolean() ? 1.0 : (double) random.nextInt(4));
			}
			both(m, t, d -> {
				d.updateConsolidations(links(d, relink.toArray()));
				return null;
			});
			String removed = names[random.nextInt(size)];
			both(m, t, d -> {
				d.removeElements(new IElement[] { d.getElementByName(removed) });
				return null;
			});
		}
	}

	/**
	 * Roots after relinking, rejected links (a cycle, a self link, a duplicate) and removing all links: an element
	 * without a parent is always a root, the roots keep their order and the new ones follow in element order. TreeManager
	 * lost such roots until 2026-11-14 (and kept stale weights after relinking); fixed together with ElementTree.
	 */
	@Test
	void linksRestoreRoots() {
		for (IDimension d : List.<IDimension> of(new TreeManager("D"), newTree("D"))) {
			String which = d.getClass().getSimpleName();
			d.addElements(new String[] { "a", "b", "c" }, new ElementType[] { N, N, N });
			d.updateConsolidations(links(d, "a", "b", 1.0, "b", "c", 2.0));
			assertEquals(List.of("a"), names(d.getRootElements()), which);
			d.updateConsolidations(links(d, "b", "c", 1.0, "c", "a", 1.0, "a", "b", 1.0, "c", "c", 1.0, "b", "c", 5.0));
			// c>a closes no cycle yet (b>c, c>a: b is the root); a>b would, c>c is a self link, the second b>c a duplicate
			assertEquals(List.of("b"), names(d.getRootElements()), which);
			assertEquals(List.of("c"), names(d.getElementByName("b").getChildren()), which);
			assertEquals(List.of("a"), names(d.getElementByName("c").getChildren()), which);
			assertEquals(1.0, d.getElementByName("c").getWeight(d.getElementByName("b")), which + ": no stale weight 2.0");
			assertEquals(3, d.getLevelsCount(), which);
			assertEquals(2, d.removeAllConsolidations(), which);
			assertEquals(List.of("b", "a", "c"), names(d.getRootElements()), which + ": the root first, then element order");
			assertEquals(1, d.getLevelsCount(), which);
			d.updateConsolidations(links(d, "a", "b", 1.0));
			d.removeElements(new IElement[] { d.getElementByName("a") });
			assertEquals(List.of("c", "b"), names(d.getRootElements()), which + ": roots in the order they became roots");
			assertEquals(0, d.getElementByName("b").getParentCount(), which);
		}
	}

	@Test
	void nullWeightsAreKept() {
		TreeDimension t = newTree("D");
		t.addElements(new String[] { "a", "b" }, new ElementType[] { N, N });
		t.getTree().link(List.of(new TreeConsolidation(t.getElementByName("a"), t.getElementByName("b"), null)));
		assertNull(t.getElementByName("b").getWeight(t.getElementByName("a")));
		assertEquals(1.0, t.getElementByName("b").getWeight(t.getElementByName("b")));
	}

	@Test
	void lazyAttributeSource() {
		TreeDimension t = newTree("D");
		TreeElement a = t.addBaseElement("a", N);
		TreeAttribute colour = t.addAttribute("Colour", S);
		int[] calls = { 0 };
		t.getTree().setAttributeSource(new AttributeSource() {
			@Override
			public Object resolve(TreeElement element, IAttribute attribute) {
				calls[0]++;
				element.getTree().storeAttributeValue(element, attribute.getKey(), "red");
				return "red";
			}

			@Override
			public void beforeAttributesRead(TreeElement element) {
				element.getTree().storeAttributeValue(element, colour.getKey(), "blue");
			}
		});
		assertEquals("red", a.getAttributeValue(colour));
		assertEquals("red", a.getAttributeValue(colour));
		assertEquals(1, calls[0]);
		assertEquals("blue", a.getAttributes().get(colour.getKey()));
		assertSame(a, t.getElementById(a.getId()));
	}
}

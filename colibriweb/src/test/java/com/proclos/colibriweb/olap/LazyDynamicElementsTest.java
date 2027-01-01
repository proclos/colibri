package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IElement.ElementType;

/**
 * Dynamic elements are built when first asked for (plan dynamic-element-performance.md, B): loading a dimension builds
 * none, asking for one builds that one, a Composition builds what it names.
 */
class LazyDynamicElementsTest {

	private static TreeManager kunde() {
		TreeManager t = new TreeManager("Kunde");
		for (String k : List.of("K1", "K2", "K3")) {
			t.addBaseElement(k, ElementType.ELEMENT_NUMERIC);
		}
		return t;
	}

	private static DynamicElement element(ManagedDimension d, long id, String name, DynamicType type, String... children) {
		DynamicElement e = new DynamicElement();
		e.setId(id);
		e.setDimension(d);
		e.setName(name);
		e.setType(type);
		for (String c : children) {
			ElementAccess ea = new ElementAccess();
			ea.setValue(c);
			ea.setWeight(1.0);
			e.getElementFilters().add(ea);
		}
		return e;
	}

	private static boolean started(CompletableFuture<ITreeManager> f) {
		return ((LazyTreeFuture) f).isStarted();
	}

	@Test
	void onlyWhatIsAskedForIsBuilt() {
		ManagedDimension md = new ManagedDimension();
		md.setName("Kunde");
		DynamicElement one = element(md, 1, "One", DynamicType.EXPLICIT, "K1");
		DynamicElement two = element(md, 2, "Two", DynamicType.EXPLICIT, "K2");
		DynamicElement mix = element(md, 3, "Mix", DynamicType.COMPOSITION, one.getTreeName());
		Map<IDynamicAccess, CompletableFuture<ITreeManager>> trees = new DynamicElementCalculator().calculateDynamicElements(List.of(one, two, mix), kunde(),
				new AtomicLong(Integer.MIN_VALUE / 2));
		assertFalse(trees.values().stream().anyMatch(LazyDynamicElementsTest::started), "loading builds nothing");

		ITreeManager composed = trees.get(mix).join();
		assertNotNull(composed.getElementByName("K1"), "the composition has its element's content");
		assertTrue(started(trees.get(one)), "the named element is built for it");
		assertFalse(started(trees.get(two)), "the other one is not");
	}

	@Test
	void theForestBuildsAnElementWhenItIsAskedFor() {
		ManagedDimension md = new ManagedDimension();
		md.setName("Kunde");
		DynamicElement one = element(md, 11, "One", DynamicType.EXPLICIT, "K1");
		DynamicElement two = element(md, 12, "Two", DynamicType.EXPLICIT, "K2");
		TreeManager dimension = kunde();
		AtomicLong ids = new AtomicLong(Integer.MIN_VALUE / 2);
		Map<IDynamicAccess, CompletableFuture<ITreeManager>> trees = new DynamicElementCalculator().calculateDynamicElements(List.of(one, two), dimension, ids);
		DynamicForrest forest = new DynamicForrest(dimension, ids, new ElementSelectionHandler());
		for (Map.Entry<IDynamicAccess, CompletableFuture<ITreeManager>> t : trees.entrySet()) {
			forest.addTreeManager(t.getKey().getTreeName(), t.getValue(), false, false, t.getKey().getId());
		}
		assertEquals(two.getTreeName(), forest.getTreeNameById(12), "by id without building");
		assertFalse(started(trees.get(two)));
		assertTrue(forest.getBuilt().isEmpty());

		assertNotNull(forest.getTreeManagerInternal(one.getTreeName()));
		assertTrue(started(trees.get(one)));
		assertFalse(started(trees.get(two)), "asking for one builds that one");
		assertEquals(1, forest.getBuilt().size());

		assertEquals(2, forest.getAll().size(), "everything, where everything is asked for (the dimension editor)");
		assertTrue(started(trees.get(two)));
	}
}

package com.proclos.etl.core.node.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IConsolidation;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * Hanging subtrees under a node with one commit of all links gives the tree that a link per {@code addSubtree} gave (plan
 * dynamic-element-performance.md, step 4: TreeJoin, the ranking's tree, Element Selection, Composition), without the
 * quadratic cost: each commit copied the node's children so far.
 */
class BatchedLinksTest {

	/** A source: roots R0..Rn-1, each with two leaves; L shared by R0 and R1 (two parents, weight 2 under R1). */
	private static TreeManager source(int roots) {
		TreeManager t = new TreeManager("Source");
		t.setAutoCommit(false);
		IElement shared = t.addBaseElement("L", ElementType.ELEMENT_NUMERIC);
		for (int i = 0; i < roots; i++) {
			IElement r = t.addBaseElement("R" + i, ElementType.ELEMENT_NUMERIC);
			t.addConsolidation(r, t.addBaseElement("R" + i + "a", ElementType.ELEMENT_NUMERIC), 1.0);
			t.addConsolidation(r, t.addBaseElement("R" + i + "b", ElementType.ELEMENT_NUMERIC), 0.5);
			if (i < 2) {
				t.addConsolidation(r, shared, i == 0 ? 1.0 : 2.0);
			}
		}
		t.commitConsolidations();
		t.setAutoCommit(true);
		return t;
	}

	private static TreeManager joined(TreeManager source, BiConsumer<TreeManager, List<IConsolidation>> add) {
		TreeManager m = new TreeManager("Joined");
		IElement hook = m.provideElement("Hook", ElementType.ELEMENT_NUMERIC);
		List<IConsolidation> links = new ArrayList<>();
		for (IElement r : source.getRootElements()) {
			links.add(new Consolidation(hook, r, 3.0));
		}
		add.accept(m, links);
		return m;
	}

	/** Every element with its parents and its children in order, with the weights. */
	private static String describe(TreeManager m) {
		StringBuilder b = new StringBuilder();
		List<String> roots = new ArrayList<>();
		for (IElement r : m.getRootElements()) {
			roots.add(r.getName());
		}
		b.append("roots ").append(roots).append('\n');
		for (IElement e : m.getElements()) {
			b.append(e.getName()).append(" <-");
			for (IElement p : e.getParents()) {
				b.append(' ').append(p.getName()).append('*').append(e.getWeight(p));
			}
			b.append(" ->");
			for (IElement c : e.getChildren()) {
				b.append(' ').append(c.getName());
			}
			b.append('\n');
		}
		return b.toString();
	}

	@Test
	void theSameTreeAsALinkPerSubtree() {
		TreeManager source = source(50);
		TreeManager perSubtree = joined(source, (m, links) -> {
			IElement[] roots = source.getRootElements();
			for (int i = 0; i < roots.length; i++) {
				m.addSubtree(roots[i], new IConsolidation[] { links.get(i) }); // as before
			}
		});
		TreeManager batched = joined(source, (m, links) -> {
			for (IElement r : source.getRootElements()) {
				m.addSubtree(r, null);
			}
			m.addConsolidations(links.toArray(IConsolidation[]::new)); // as now
		});
		assertEquals(describe(perSubtree), describe(batched));
	}

	@Test
	void manyRootsAreFast() {
		TreeManager source = source(30_000);
		long start = System.nanoTime();
		TreeManager batched = joined(source, (m, links) -> {
			for (IElement r : source.getRootElements()) {
				m.addSubtree(r, null);
			}
			m.addConsolidations(links.toArray(IConsolidation[]::new));
		});
		long ms = (System.nanoTime() - start) / 1_000_000;
		assertEquals(30_000, batched.getElementByName("Hook").getChildCount());
		assertTrue(ms < 5_000, "30,000 subtrees under one node in " + ms + " ms");
	}
}

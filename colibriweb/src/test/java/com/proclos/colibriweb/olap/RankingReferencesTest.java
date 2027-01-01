package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IElement.ElementType;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ManagedDimension;

/** A ranking names a dynamic element as its base (same dimension) or as the element its value is read at (DynamicElementReferences). */
class RankingReferencesTest {

	private static ManagedDimension dimension(long id, String name) {
		ManagedDimension d = new ManagedDimension();
		d.setId(id);
		d.setName(name);
		return d;
	}

	private static DynamicElement element(ManagedDimension d, String name, DynamicType type, String script) {
		DynamicElement e = new DynamicElement();
		e.setDimension(d);
		e.setName(name);
		e.setType(type);
		e.setScript(script);
		return e;
	}

	@Test
	void baseAndValueElementsAreReferences() {
		ManagedDimension kunde = dimension(1, "Kunde");
		ManagedDimension jahr = dimension(2, "Jahr");
		DynamicElement wien = element(kunde, "Wiener Kunden", DynamicType.FILTER, null);
		DynamicElement last12 = element(jahr, "Letzte 12 Monate", DynamicType.TIME, null);
		DynamicElement abc = element(kunde, "ABC", DynamicType.RANKING, "<ranking method=\"abc\" base=\"" + wien.getTreeName() + "\">"
				+ "<value dimension=\"Jahr\" element=\"" + last12.getTreeName() + "\"/></ranking>");
		assertTrue(DynamicElementReferences.namesInRanking(abc, wien), "the base");
		assertTrue(DynamicElementReferences.namesInRanking(abc, last12), "the year the value is read at");
		DynamicElement other = element(jahr, "Wiener Kunden", DynamicType.FILTER, null); // same name, another dimension
		assertFalse(DynamicElementReferences.namesInRanking(abc, other));
		DynamicElement broken = element(kunde, "Broken", DynamicType.RANKING, "<ranking method=\"median\"/>");
		assertFalse(DynamicElementReferences.namesInRanking(broken, wien), "an unreadable configuration names nothing");
	}

	private static ElementAccess row(String value, String attribute) {
		ElementAccess ea = new ElementAccess();
		ea.setValue(value);
		ea.setAttribute(attribute);
		return ea;
	}

	@Test
	void aCompositionOrRestNamingARankingIsRefused() {
		ManagedDimension kunde = dimension(1, "Kunde");
		DynamicElement abc = element(kunde, "ABC", DynamicType.RANKING, "<ranking method=\"abc\"/>");
		abc.setId(77L);
		DynamicElement wien = element(kunde, "Wiener Kunden", DynamicType.FILTER, null);
		DynamicElement composition = element(kunde, "Mix", DynamicType.COMPOSITION, null);
		composition.getElementFilters().add(row(wien.getTreeName(), null));
		List<DynamicElement> all = List.of(abc, wien, composition);
		assertNull(DynamicElementCalculator.namedRanking(composition, all), "no ranking named");
		composition.getElementFilters().add(row(abc.getTreeName(), null));
		assertEquals("ABC", DynamicElementCalculator.namedRanking(composition, all), "by tree name");
		DynamicElement rest = element(kunde, "Rest", DynamicType.ALL_THE_REST, null);
		rest.getElementFilters().add(row("renamed meanwhile", "77"));
		assertEquals("ABC", DynamicElementCalculator.namedRanking(rest, List.of(abc, rest)), "by id, the calculator's fallback");
		DynamicElement explicit = element(kunde, "Hand", DynamicType.EXPLICIT, null);
		explicit.getElementFilters().add(row(abc.getTreeName(), null));
		assertNull(DynamicElementCalculator.namedRanking(explicit, List.of(abc, explicit)), "other types are not concerned");
	}

	@Test
	void aRankingBroughtByAnImportIsLeftOutOfAComposition() {
		ManagedDimension kunde = dimension(1, "Kunde");
		TreeManager dimension = new TreeManager("Kunde");
		dimension.addBaseElement("K1", ElementType.ELEMENT_NUMERIC);
		AtomicLong ids = new AtomicLong(Integer.MIN_VALUE / 2);
		DynamicElement abc = element(kunde, "ABC", DynamicType.RANKING, "<ranking method=\"abc\"/>");
		ITreeManager definition = RankingTrees.definition(abc.getTreeName(), RankingDefinition.parse(abc.getScript()), abc.getScript(), dimension, ids);
		DynamicElement composition = element(kunde, "Mix", DynamicType.COMPOSITION, null);
		composition.getElementFilters().add(row(abc.getTreeName(), null));
		ITreeManager tree = new DynamicElementCalculator().calculateCompositeElement(composition, List.of(CompletableFuture.completedFuture(definition)),
				dimension, ids);
		assertEquals(1, tree.getElementsSet().size(), "the composition's root only, none of the ranking's classes");
	}
}

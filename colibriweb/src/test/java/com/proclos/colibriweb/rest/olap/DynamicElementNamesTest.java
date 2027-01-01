package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.etl.core.util.DimensionMetadataUtil;

/**
 * Dynamic elements in a layout are referenced by tree name (layout version 2, no dynIds); the API checks the names against
 * the view's own and the dimension's global dynamic elements (before 2026-11-19 a name-only layout could be read but not
 * written back: "Element '*Kartenanzahl' not found", Live views).
 */
class DynamicElementNamesTest {

	/** The view-local prefix as the code writes it (U+0387) and as stored layouts also hold it (U+00B7, its NFC form). */
	private static final String LOCAL = DimensionMetadataUtil.SYNPREFIX;
	private static final String LOCAL_NFC = "\u00b7";

	private static DynamicElement dynamic(long id, String name, Long viewId) {
		DynamicElement de = new DynamicElement();
		de.setId(id);
		de.setName(name);
		if (viewId != null) {
			View view = new View();
			view.setId(viewId);
			de.setView(view);
		}
		return de;
	}

	private static Connection connection() {
		ManagedDimension kennzahlen = new ManagedDimension();
		kennzahlen.setName("Kennzahlen");
		kennzahlen.setDynamicElements(new ArrayList<>(List.of(dynamic(11, "Kartenanzahl", null), dynamic(12, "Kartenanzahl", 5L),
				dynamic(13, "Nur Ansicht 6", 6L))));
		Connection connection = new Connection();
		connection.setDimensions(new ArrayList<>(List.of(kennzahlen)));
		return connection;
	}

	private static SelectedElement selected(String... path) {
		SelectedElement se = new SelectedElement();
		se.path = new ArrayList<>(List.of(path));
		return se;
	}

	private static ViewLayout layout(SelectedElement... elements) {
		AxisDimension ad = new AxisDimension();
		ad.dimension = "Kennzahlen";
		ad.selectedElements = new ArrayList<>(List.of(elements));
		ViewLayout layout = new ViewLayout();
		layout.columns = new ArrayList<>(List.of(ad));
		return layout;
	}

	@Test
	void globalAndOwnLocalNamesPass() {
		// layout version 2: the tree name is the reference; both prefix forms, and paths inside a dynamic element's tree
		ViewLayout layout = layout(selected("*Kartenanzahl"), selected(LOCAL + "Kartenanzahl"), selected(LOCAL_NFC + "Kartenanzahl"),
				selected("*Kartenanzahl", "child"), selected("Brutto"));
		ViewLayouts.checkDynamicElementNames(layout, connection(), 5L);
		ViewLayouts.checkDynamicElementNames(layout(selected("*Kartenanzahl")), connection(), null);
	}

	@Test
	void anAdHocQueryRefusesUnknownAndViewLocalNames() {
		assertThrows(OlapApiException.class, () -> ViewLayouts.checkDynamicElementNames(layout(selected("*Gibt es nicht")), connection(), null));
		assertThrows(OlapApiException.class, () -> ViewLayouts.checkDynamicElementNames(layout(selected(LOCAL + "Kartenanzahl")), connection(), null),
				"no view: only the global ones");
	}

	@Test
	void aViewKeepsUnknownNamesForTheLoaderToSkip() {
		// another view's local element, or a removed one: as in the editor's own files
		ViewLayouts.checkDynamicElementNames(layout(selected(LOCAL + "Nur Ansicht 6"), selected("*Gibt es nicht")), connection(), 5L);
	}

	@Test
	void foundNamesBecomeTheTreeNameTheQueryNeeds() {
		// typed with U+00B7 (as models and stored layouts do), the query matched no element and showed the total (2026-12-05)
		SelectedElement typed = selected(LOCAL_NFC + "Kartenanzahl");
		SelectedElement spaced = selected("*Kartenanzahl ");
		ViewLayouts.checkDynamicElementNames(layout(typed, spaced), connection(), 5L);
		assertEquals(LOCAL + "Kartenanzahl", typed.path.get(0));
		assertEquals("*Kartenanzahl", spaced.path.get(0));
	}

	@Test
	void unknownNamesAreReportedAlsoForAView() {
		var unknown = ViewLayouts.unknownDynamicElementNames(layout(selected(LOCAL + "Nur Ansicht 6"), selected("*Kartenanzahl"),
				selected(LOCAL_NFC + "Kartenanzahl"), selected("Brutto")), connection(), 5L);
		assertEquals(1, unknown.size());
		assertEquals("Kennzahlen", unknown.get(0)[0]);
		assertEquals(LOCAL + "Nur Ansicht 6", unknown.get(0)[1]);
	}

	@Test
	void selectedKeysNameDimensionAndElement() {
		var keys = ViewLayouts.selectedKeys(layout(selected("Alle", "63929"), selected("*Kartenanzahl")));
		assertEquals(2, keys.size());
		assertTrue(keys.contains("Kennzahlen\u000063929"));
	}

	@Test
	void prefixes() {
		assertTrue(ViewLayouts.isDynamicName("*Kartenanzahl"));
		assertTrue(ViewLayouts.isDynamicName(LOCAL + "Alle Produkte"));
		assertTrue(ViewLayouts.isDynamicName(LOCAL_NFC + "Alle Produkte"));
		assertFalse(ViewLayouts.isDynamicName("Alle Produkte"));
	}
}

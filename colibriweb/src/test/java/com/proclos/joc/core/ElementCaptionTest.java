package com.proclos.joc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.ElementLabel;
import com.proclos.etl.core.node.tree.Element;
import com.proclos.joc.IElement.ElementType;

/** An element's caption (IElement.getCaption): what KJUB shows where a backend's names are identifiers (XMLA). */
class ElementCaptionTest {

	@Test
	void theCaptionIsShownInPlaceOfAnIdentifierName() {
		ElementTree tree = new ElementTree("Town");
		TreeElement linz = tree.put("[Town].[TownHierarchy].[North].[Linz]", ElementType.ELEMENT_NUMERIC, 1);
		assertEquals("[Town].[TownHierarchy].[North].[Linz]", linz.getCaption(), "without a caption: the name");
		linz.setCaption("Linz");
		assertEquals("Linz", linz.getCaption());
		assertEquals("Linz", ElementLabel.of(linz));
	}

	@Test
	void colibrisTreeCacheKeepsTheCaption() {
		Element e = new Element("[Store].[USA]", ElementType.ELEMENT_CONSOLIDATED, 7L);
		e.setCaption("USA");
		assertEquals("USA", e.copyOf().getCaption());
		Element plain = new Element("Sales", ElementType.ELEMENT_NUMERIC, 8L);
		plain.setCaption("Sales");
		assertEquals("Sales", plain.getCaption(), "a caption equal to the name is no caption");
		assertEquals("Sales", ElementLabel.of(plain));
	}
}

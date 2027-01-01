package com.proclos.colibriweb.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.StringReader;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import com.proclos.etl.core.util.XMLUtil;

/** File names and XML from requests reach no file outside the data directory. */
class UntrustedInputTest {

	private static final Path ROOT = Path.of("/data");

	@ParameterizedTest
	@ValueSource(strings = { "../etc/passwd", "a/../../etc/passwd", "/etc/passwd", "..\\x", ".", " " })
	void pathsStayInTheDataDirectory(String name) {
		assertThrows(IllegalArgumentException.class, () -> DataFiles.resolve(ROOT, name));
	}

	@Test
	void pathsBelowIt() {
		assertEquals(Path.of("/data/a/b.csv"), DataFiles.resolve(ROOT, "a/b.csv"));
	}

	@Test
	void entitiesReadNoFile() throws Exception {
		assertThrows(Exception.class,
				() -> XMLUtil.stringTojdom("<!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/hostname\">]><dashboard><d>&x;</d></dashboard>"));
		assertEquals("a & b", XMLUtil.stringTojdom("<d>a &amp; b</d>").getText());
	}

	/** Data an extract reads may have a DOCTYPE with entities of its own, but none that reads a file. */
	@Test
	void dataReadsNoFile() throws Exception {
		assertThrows(Exception.class, () -> data("<!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/hostname\">]><d>&x;</d>"));
		assertEquals("", data("<!DOCTYPE d SYSTEM \"file:///nowhere/d.dtd\"><d/>").getTextContent());
		assertEquals("ab", data("<!DOCTYPE d [<!ENTITY x \"b\">]><d>a&x;</d>").getTextContent());
	}

	private static Element data(String xml) throws Exception {
		return XMLUtil.dataDocumentFactory().newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
	}

	@Test
	void componentsWithDoctypeAreNotStored() {
		assertThrows(IllegalStateException.class, () -> XmlStorage.requireDocument("<!DOCTYPE d><d/>", "c"));
		XmlStorage.requireDocument("<script><![CDATA[<!DOCTYPE html>]]></script>", "c");
	}
}

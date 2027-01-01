package com.proclos.colibriweb.editors.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.StringReader;

import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import com.sun.xml.xsom.XSComplexType;
import com.sun.xml.xsom.XSSchemaSet;
import com.sun.xml.xsom.parser.XSOMParser;

/** An attribute with an inline simple type (no name) is typed by its base, as a named one is. */
class AnonymousAttributeTypeTest {

	@Test
	void anInlineEnumerationIsAString() throws Exception {
		XSOMParser parser = new XSOMParser(javax.xml.parsers.SAXParserFactory.newInstance());
		parser.parse(new InputSource(new StringReader("""
				<schema xmlns="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:t" xmlns:c="urn:t">
				  <simpleType name="named"><restriction base="boolean" /></simpleType>
				  <complexType name="f">
				    <attribute name="match"><simpleType><restriction base="string"><enumeration value="exact" /></restriction></simpleType></attribute>
				    <attribute name="flag" type="boolean" />
				    <attribute name="byName" type="c:named" />
				    <attribute name="inlineNamed"><simpleType><restriction base="c:named" /></simpleType></attribute>
				  </complexType>
				</schema>""")));
		XSSchemaSet set = parser.getResult();
		XSComplexType f = set.getSchema("urn:t").getComplexType("f");
		assertEquals("string", UIComponentModel.namedType(f.getAttributeUse("", "match").getDecl().getType()));
		assertEquals("boolean", UIComponentModel.namedType(f.getAttributeUse("", "flag").getDecl().getType()));
		assertEquals("named", UIComponentModel.namedType(f.getAttributeUse("", "byName").getDecl().getType()));
		assertEquals("named", UIComponentModel.namedType(f.getAttributeUse("", "inlineNamed").getDecl().getType()));
	}
}

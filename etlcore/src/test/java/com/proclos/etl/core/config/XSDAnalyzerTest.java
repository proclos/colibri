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

package com.proclos.etl.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.XSDAnalyzer.ComplexType;
import com.proclos.etl.core.config.XSDAnalyzer.DOMSearch;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;

class XSDAnalyzerTest {

	private static final String SCHEMA = """
			<xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
			<xs:simpleType name="code"><xs:restriction base="xs:string"><xs:enumeration value="A"/><xs:enumeration value="B"/></xs:restriction></xs:simpleType>
			<xs:complexType name="address"><xs:sequence><xs:element name="city" type="xs:string"/></xs:sequence></xs:complexType>
			<xs:element name="order"><xs:complexType><xs:sequence>
				<xs:element name="buyer"><xs:complexType><xs:sequence>
					<xs:element name="home" type="address"/>
					<xs:element name="info"><xs:complexType><xs:sequence><xs:element name="age"><xs:simpleType><xs:restriction base="xs:decimal"><xs:maxInclusive value="99999999999.5"/></xs:restriction></xs:simpleType></xs:element></xs:sequence></xs:complexType></xs:element>
				</xs:sequence></xs:complexType></xs:element>
				<xs:element name="seller"><xs:complexType><xs:sequence>
					<xs:element name="city" type="xs:string"/>
					<xs:element name="info"><xs:complexType><xs:sequence><xs:element name="rating" type="code"/></xs:sequence></xs:complexType></xs:element>
				</xs:sequence></xs:complexType></xs:element>
				<xs:element ref="part" minOccurs="0"/>
			</xs:sequence></xs:complexType></xs:element>
			<xs:element name="part"><xs:complexType><xs:sequence><xs:element name="no" type="xs:string"/><xs:element ref="part" minOccurs="0" maxOccurs="unbounded"/></xs:sequence></xs:complexType></xs:element>
			</xs:schema>""";

	private static XSDAnalyzer analyzer() throws Exception {
		return new XSDAnalyzer(new InputSource(new StringReader(SCHEMA)));
	}

	/** Two elements of one name with types of their own, a type that contains itself, a limit beyond an int: this failed. */
	@Test
	void typesWithoutANameBelongToTheirElement() throws Exception {
		ComplexType order = analyzer().getRootComplexField().getChildren().get("order");
		ComplexType buyer = order.getChildren().get("buyer");
		assertEquals("[age]", buyer.getChildren().get("info").getChildren().keySet().toString());
		assertEquals("[rating]", order.getChildren().get("seller").getChildren().get("info").getChildren().keySet().toString());
		assertEquals(Integer.MAX_VALUE - 1, buyer.getChildren().get("info").getChildren().get("age").getType().getMaxValue());
		assertEquals("[no, part]", order.getChildren().get("part").getChildren().get("part").getChildren().keySet().toString());
	}

	@Test
	void aColumnGoesToTheElementBelowTheRoot() throws Exception {
		XSDColumnConfiguration city = new XSDColumnConfiguration();
		city.setName("city");
		city.setType("string");
		city.setInput("Vienna");
		city.setConstantInput(true);
		DOMSearch search = analyzer().buildFieldSearch(new Row(), List.of(city), "/order/seller").get(0);
		assertEquals(List.of("order", "seller"), search.path.stream().map(ComplexType::getName).toList());
		assertEquals("city", search.field.getName());
	}

	@Test
	void aValueOutsideTheListIsNotAddedToTheType() throws Exception {
		ComplexType rating = analyzer().getRootComplexField().getChildren().get("order").getChildren().get("seller").getChildren().get("info").getChildren().get("rating");
		var field = rating.asSimpleField();
		field.setValue("Z");
		assertTrue(field.getEnumeration().contains("Z"));
		assertFalse(rating.asSimpleField().getEnumeration().contains("Z"));
		assertTrue(field.isEnum() && !field.isInteger());
	}

	private static final String INVOICES = """
			<xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema"><xs:element name="invoices"><xs:complexType><xs:sequence>
			<xs:element name="invoice" minOccurs="0" maxOccurs="unbounded"><xs:complexType><xs:sequence>
				<xs:element name="customer" type="xs:string"/>
				<xs:element name="line" minOccurs="0" maxOccurs="unbounded"><xs:complexType><xs:simpleContent><xs:extension base="xs:string"><xs:attribute name="amount" type="xs:decimal" use="required"/><xs:attribute name="unit" type="xs:string" default="pc"/></xs:extension></xs:simpleContent></xs:complexType></xs:element>
			</xs:sequence><xs:attribute name="no" type="xs:string" use="required"/></xs:complexType></xs:element>
			</xs:sequence></xs:complexType></xs:element></xs:schema>""";

	private static XSDColumnConfiguration column(String xpath, String input) {
		XSDColumnConfiguration c = new XSDColumnConfiguration();
		c.setXpath(xpath);
		c.setInput(input);
		return c;
	}

	/** Rows of invoice and line: an invoice's own values come once, with a new number a new invoice begins. */
	private static String document(String[]... rows) throws Exception {
		XSDAnalyzer analyzer = new XSDAnalyzer(new InputSource(new StringReader(INVOICES)));
		Row row = new Row();
		for (String name : List.of("No", "Customer", "Text", "Amount")) {
			row.addColumn(new Column(name));
		}
		List<XSDColumnConfiguration> columns = List.of(column("/invoices/invoice/@no", "No"), column("/invoices/invoice/customer", "Customer"), column("/invoices/invoice/line", "Text"),
				column("/invoices/invoice/line/@amount", "Amount"));
		List<DOMSearch> fields = analyzer.buildFieldSearch(row, columns, null);
		for (String[] values : rows) {
			for (int i = 0; i < values.length; i++) {
				row.getColumn(i).setValue(values[i]);
			}
			analyzer.buildFromRow(row, fields);
		}
		java.io.StringWriter out = new java.io.StringWriter();
		var transformer = javax.xml.transform.TransformerFactory.newInstance().newTransformer();
		transformer.setOutputProperty("omit-xml-declaration", "yes");
		transformer.transform(new javax.xml.transform.dom.DOMSource(analyzer.generateDocument()), new javax.xml.transform.stream.StreamResult(out));
		return out.toString();
	}

	@Test
	void rowsBecomeNestedElements() throws Exception {
		assertEquals("<invoices><invoice no=\"1\"><customer>A &amp; B</customer><line amount=\"3\" unit=\"pc\">x</line><line amount=\"4\" unit=\"pc\">y</line></invoice>"
				+ "<invoice no=\"2\"><customer>C</customer><line amount=\"5\" unit=\"pc\">z</line></invoice></invoices>",
				document(new String[] { "1", "A & B", "x", "3" }, new String[] { "1", "A & B", "y", "4" }, new String[] { "2", "C", "z", "5" }));
	}

	@Test
	void whatTheSchemaOrTheSourceDoesNotHaveIsRefused() throws Exception {
		XSDAnalyzer analyzer = new XSDAnalyzer(new InputSource(new StringReader(INVOICES)));
		assertTrue(assertThrows(ComponentRuntimeException.class, () -> analyzer.buildFieldSearch(new Row(), List.of(column("/invoices/order", "No")), null)).getMessage().contains("order"));
		assertTrue(assertThrows(ComponentRuntimeException.class, () -> analyzer.buildFieldSearch(new Row(), List.of(column("/invoices/invoice", "No")), null)).getMessage().contains("Column No"));
	}
}

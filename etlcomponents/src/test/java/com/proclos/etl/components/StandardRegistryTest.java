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

package com.proclos.etl.components;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.transform.dom.DOMSource;
import javax.xml.validation.SchemaFactory;

import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ConfigValidator;

/** The registry of the standard components names classes that are here, without the application, each with a schema that compiles. */
class StandardRegistryTest {

	private static final List<String> WITH_SCHEMA = List.of("connections", "extracts", "transforms", "functions", "loads", "jobs");

	@Test
	void everyComponentIsHere() throws Exception {
		List<String> problems = new ArrayList<>();
		int count = 0;
		Element root = new SAXBuilder().build(getClass().getResource("/META-INF/resources/WEB-INF/config/standard/component.xml")).getRootElement();
		for (Element scope : root.getChildren()) {
			for (Element component : scope.getChildren()) {
				String name = scope.getName() + "." + component.getAttributeValue("name");
				count++;
				try {
					Class<?> c = Class.forName(component.getAttributeValue("class"));
					if (WITH_SCHEMA.contains(scope.getName())) {
						SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(new DOMSource(ConfigValidator.getInstance().getSchemaDocument(c, false)));
					}
				} catch (Exception | LinkageError e) {
					problems.add(name + ": " + e);
				}
			}
		}
		assertTrue(count > 100, "components: " + count);
		assertEquals("", String.join("\n", problems));
	}
}

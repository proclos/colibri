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

package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

/** The tree that the extract JsonTree builds from a document. */
class JsonTreeExtractTest {

	private static class Document extends ByteArrayInputStream {
		private boolean closed = false;

		Document(String json) {
			super(json.getBytes(StandardCharsets.UTF_8));
		}

		@Override
		public void close() {
			closed = true;
		}
	}

	private static ITreeManager tree(String json, String etlElement) throws Exception {
		JsonNormalizer normalizer = new JsonNormalizer();
		normalizer.setElementTarget(JsonNormalizer.defaultElementTarget);
		normalizer.setContentTarget(JsonNormalizer.defaultContentTarget);
		normalizer.setEtlElement(etlElement);
		return normalizer.normalize(JsonTreeExtract.read(new Document(json)));
	}

	private static Object content(ITreeManager tree, String element) throws Exception {
		IAttribute attribute = tree.getAttributeByName(JsonNormalizer.defaultContentTarget);
		IElement e = tree.getElementByName(element);
		return e.getAttributeValue(attribute);
	}

	@Test
	void valuesOfTheTopLevelObjectAreKept() throws Exception {
		ITreeManager tree = tree("{\"base\":\"EUR\",\"rates\":{\"USD\":1.1}}", null);
		assertEquals("EUR", content(tree, "baseL0N1"));
		assertEquals("1.1", content(tree, "USDL1N1"));
		assertNull(content(tree, "ratesL0N2"));
	}

	@Test
	void valuesOfATopLevelArrayAreKept() throws Exception {
		ITreeManager tree = tree("[\"x\",\"y\"]", null);
		assertEquals("x", content(tree, "1L0N1"));
		assertEquals("y", content(tree, "2L0N2"));
	}

	@Test
	void valuesAreNotEscapedAndStayOnOneLine() throws Exception {
		ITreeManager tree = tree("{\"a\":{\"note\":\"A & B <c>\",\"lines\":\"one\\r\\ntwo\"}}", null);
		assertEquals("A & B <c>", content(tree, "noteL1N1"));
		assertEquals("one two", content(tree, "linesL1N2"));
	}

	@Test
	void emptyTextAndNullAreEmptyValues() throws Exception {
		ITreeManager tree = tree("{\"a\":{\"empty\":\"\",\"none\":null},\"top\":null}", null);
		assertEquals(4, tree.getElements().length);
		assertEquals("", content(tree, "emptyL1N1"));
		assertEquals("", content(tree, "noneL1N2"));
		assertEquals("", content(tree, "topL0N2"));
	}

	/** Elements named by their value: a null has none and gets a generated name, not "null". */
	@Test
	void nullIsNotAnElementName() throws Exception {
		ITreeManager tree = tree("{\"a\":\"x\",\"b\":null}", JsonNormalizer.etlNameContentSource);
		assertEquals("x", tree.getElements()[0].getName());
		assertEquals("bL0N1", tree.getElements()[1].getName());
	}

	@Test
	void theDocumentIsClosedAlsoWhenItIsInvalid() throws Exception {
		Document valid = new Document("{}");
		JsonTreeExtract.read(valid);
		assertTrue(valid.closed);
		Document invalid = new Document("{\"a\":");
		assertThrows(ComponentRuntimeException.class, () -> JsonTreeExtract.read((InputStream) invalid));
		assertTrue(invalid.closed);
	}

	@Test
	void theExtractInAProject() throws Exception {
		String file = "<connection name=\"In\" type=\"JsonFile\"><location>FileSystem</location><database>" + TestProject.file("jsontree/rates.json", "{\"base\":\"EUR\",\"rates\":{\"USD\":1.1,\"Größe\":\"A & B\"}}")
				+ "</database><encoding>UTF-8</encoding></connection>";
		String rows = "<transform name=\"Rows\" type=\"FieldTransform\"><sources><source nameref=\"E\" format=\"pcwa\"/></sources></transform>";
		String extract = "<extract name=\"E\" type=\"JsonTree\"><connection nameref=\"In\"/><normalizer><xmlelement>key</xmlelement><xmlcontent>value</xmlcontent><etlelement>:element</etlelement></normalizer></extract>";
		new TestProject("json-tree", file, extract, rows).assertRows("transforms.Rows", ":parent|:child|:weight|key|value", "|base|1.0|base|EUR", "|rates|1.0|rates|", "rates|USD|1.0|USD|1.1", "rates|Größe|1.0|Größe|A & B");
		TestProject broken = new TestProject("json-tree-broken", file.replace("rates.json", TestProject.file("jsontree/broken.json", "{\"a\":").substring(9)), extract);
		assertTrue(broken.fails("extracts.E").contains("could not be parsed"));
	}
}

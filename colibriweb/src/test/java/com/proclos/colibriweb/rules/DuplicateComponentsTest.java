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

package com.proclos.colibriweb.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.etl.core.util.XMLUtil;

/** Component names are unique in a project file: an import matches by name, the second of two would overwrite the first. */
class DuplicateComponentsTest {

	private static List<String> duplicates(String content) throws Exception {
		return NamingRules.duplicateComponents(XMLUtil.stringTojdom("<project name=\"P\">" + content + "</project>"));
	}

	@Test
	void twoConnectionsOfOneNameAreReportedOnce() throws Exception {
		List<String> found = duplicates("<connections><connection name=\"Sales\"/><connection name=\"sales \"/><connection name=\"SALES\"/><connection name=\"Other\"/></connections>");
		assertEquals(1, found.size(), found.toString());
		assertTrue(found.get(0).contains("\"sales\"") && found.get(0).contains("connections"), found.toString());
	}

	@Test
	void extractsAndTransformsShareTheirNamesTheOthersDoNot() throws Exception {
		assertEquals(1, duplicates("<extracts><extract name=\"A\"/></extracts><transforms><transform name=\"A\"/></transforms>").size());
		assertEquals(List.of(), duplicates("<connections><connection name=\"A\"/></connections><extracts><extract name=\"A\"/></extracts>"
				+ "<loads><load name=\"A\"/></loads><jobs><job name=\"A\"/></jobs>"));
	}

	@Test
	void theImportRefusesThemBeforeItChangesAnything() throws Exception {
		Element file = XMLUtil.stringTojdom("<project name=\"P\" active=\"false\"><connections><connection name=\"A\"/><connection name=\"A\"/></connections></project>");
		Project project = new Project();
		project.setActive(true);
		assertThrows(ImportException.class, () -> project.fromXml(file, null));
		assertEquals(true, project.getActive());
		assertEquals(0, project.getConnections().size());
	}

	@Test
	void theExportWritesTheComponentsNameNotTheOneLeftInItsXml() throws Exception {
		Connection clone = new Connection();
		clone.setComponentXML("<connection name=\"Source\" type=\"Olap\"><database>db</database></connection>");
		clone.setName("Clone");
		assertEquals("Clone", clone.toXml().getAttributeValue("name"));
	}
}

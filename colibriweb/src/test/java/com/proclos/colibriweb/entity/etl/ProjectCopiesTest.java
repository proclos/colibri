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

package com.proclos.colibriweb.entity.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.util.XMLUtil;

/** What an ETL project and its jobs hand on: to the XML view, to a copy. */
class ProjectCopiesTest {

	private static Extract extract(String name, boolean active) {
		Extract extract = new Extract();
		extract.setName(name);
		extract.setActive(active);
		extract.setComponentXML("<extract name=\"" + name + "\" type=\"Constant\"/>");
		return extract;
	}

	private static Job scheduled() {
		FetchInterval nightly = new FetchInterval();
		nightly.setName("0 0 3 * * ?");
		Job job = new Job();
		job.setIsManual(false);
		job.setInterval(nightly);
		return job;
	}

	/** An import deletes what its XML lacks: the XML view showed the active components only, and leaving it imported them. */
	@Test
	void theXmlViewHoldsInactiveComponentsAndTheProjectsFlags() throws Exception {
		Project project = new Project();
		project.setName("p");
		project.setActive(false);
		project.setContactPerson("Someone");
		project.setDescription("a[b[0]]>5"); // "]]>" ends a CDATA section: the project could not be exported
		project.getExtracts().add(extract("on", true));
		project.getExtracts().add(extract("off", false));

		Element xml = XMLUtil.stringTojdom(XMLUtil.jdomToString(project.toEditorXML()));

		assertEquals(2, xml.getChild("extracts").getChildren().size());
		assertEquals("false", xml.getChild("extracts").getChildren().get(1).getAttributeValue("active"));
		assertEquals("false", xml.getAttributeValue("active"));
		assertEquals("Someone", xml.getAttributeValue("contactPerson"));
		assertEquals("a[b[0]]>5", xml.getChild("headers").getChild("header").getChildText("comment"));
		assertNull(xml.getChild("olap"), "Views and dashboards are not part of the ETL editor's XML");
	}

	/** A copy of a scheduled job ran by itself beside the original after the next start. */
	@Test
	void aCopiedJobWaitsForClearance() {
		Job copy = scheduled().copyOf();
		assertEquals(false, copy.getIsManual(), "the editor's own copies keep the schedule");
		copy.awaitClearance();
		assertEquals(true, copy.getIsManual());
		assertEquals(true, copy.isPendingClearance());
		assertEquals("0 0 3 * * ?", copy.getInterval().getName());

		Job manual = new Job();
		manual.setIsManual(true);
		manual.awaitClearance();
		assertEquals(false, manual.isPendingClearance());
	}

	@Test
	void anOverwrittenJobKeepsItsOwnSchedule() {
		Job target = new Job();
		target.setIsManual(true);
		target.setIsService(false);
		Job source = scheduled();
		Job own = new Job();
		own.keepScheduleOf(target);
		source.copyOf(target);
		target.keepScheduleOf(own);
		assertEquals(true, target.getIsManual());
		assertNull(target.getInterval());
	}

	@Test
	void messagesAndSizesWithoutTheUsualParts() {
		assertEquals("short", new ExecutionMessage(null, "INFO", 1L, (Locator) null, "short", null).getRawMessage());
		assertEquals("text", new ExecutionMessage(null, "INFO", 1L, (Locator) null, "extract a : text", null).getRawMessage());
		String zero = new UserFile(1L, "f", null, null).getSizeString();
		assertEquals('0', zero.charAt(0), zero);
	}
}

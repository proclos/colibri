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

package com.proclos.colibriweb.entity.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

/** Copies and project files keep what was set. */
class CopyAndTransferTest {

	@Test
	void theConditionsOfACopiedAccessRuleBelongToTheCopy() {
		DimensionAccess rule = new DimensionAccess();
		rule.setName("Tenant A");
		ElementAccess condition = new ElementAccess();
		condition.setValue("A");
		condition.setDimension(rule);
		rule.getElementFilters().add(condition);
		DimensionAccess copy = rule.copyOf();
		assertEquals(1, copy.getElementFilters().size());
		assertSame(copy, copy.getElementFilters().get(0).getDimension()); // the stored link: else the copy restricts nothing
		assertSame(rule, condition.getDimension());
	}

	@Test
	void aSwitchedOffConditionStaysOff() throws Exception {
		ElementAccess condition = new ElementAccess();
		condition.setValue("A");
		assertEquals(null, condition.toXml().getAttributeValue("active"));
		condition.setActive(false);
		ElementAccess read = new ElementAccess();
		read.fromXml(condition.toXml(), null);
		assertEquals(false, read.getActive());
	}

	@Test
	void aWidgetKeepsThePdfNameAttribute() throws Exception {
		ChartViewSetting widget = new ChartViewSetting();
		widget.setPdfNameAttribute("Invoice number");
		Element xml = widget.toXml();
		ChartViewSetting read = new ChartViewSetting();
		read.fromXml(xml, null);
		assertEquals("Invoice number", read.getPdfNameAttribute());
	}

	@Test
	void aDynamicElementKeepsItsSwitches() throws Exception {
		DynamicElement element = new DynamicElement();
		element.setName("Regions");
		element.setShowSingleRoot(true);
		element.setActive(false);
		ManagedDimension region = new ManagedDimension();
		region.setName("Region");
		element.setDimension(region);
		assertEquals(true, element.copyOf().getShowSingleRoot());
		DynamicElement read = new DynamicElement();
		read.fromXml(element.toXml(), null);
		assertEquals(true, read.getShowSingleRoot());
		assertEquals(false, read.getActive());
	}
}

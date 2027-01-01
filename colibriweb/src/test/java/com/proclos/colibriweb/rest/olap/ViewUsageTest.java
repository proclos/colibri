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

package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** How the cube profile reads the saved Views: measure formats as units, the elements Views filter on. */
class ViewUsageTest {

	private static final Locale AT = Locale.forLanguageTag("de-AT");

	@Test
	void formatsDescribeCurrencyDecimalsAndPercent() {
		assertEquals("€, 2 decimals", ViewUsage.describe("¤ #,##0.00", AT));
		assertEquals("€, 2 decimals", ViewUsage.describe("#,##0.00 €", AT));
		assertEquals("whole number", ViewUsage.describe("#,##0", AT));
		assertEquals("number, 2 decimals", ViewUsage.describe("###0.00", AT));
		assertEquals("number, up to 8 decimals", ViewUsage.describe("#,###.########", AT));
		assertEquals("percent", ViewUsage.describe("#0.00 %", AT));
		assertEquals("€, whole amounts", ViewUsage.describe("#,##0 €", AT));
		assertNull(ViewUsage.describe(" ", AT));
	}

	@Test
	void countsFormatsAndSlicesOverViews() throws Exception {
		ViewUsage usage = new ViewUsage();
		for (int i = 0; i < 3; i++) {
			usage.add(view("Rechnungssaldo", "€ #,##0.00"), "#,##0.00", AT, "Kennzahlen");
		}
		usage.add(view("SaldoCorona", ""), "#,##0.00", AT, "Kennzahlen");
		assertEquals(4, usage.views());
		assertEquals("€, 2 decimals (3); number, 2 decimals (1)", usage.formats("Brutto"));
		assertEquals("€", usage.currency("Brutto"));
		assertEquals("whole number (4)", usage.formats("Anzahl"));
		assertNull(usage.currency("Anzahl"));
		assertNull(usage.formats("*Umsatz"), "dynamic elements are KJUB's, not the cube's");
		assertEquals("Rechnungssaldo", usage.dominantSlice("Rechnungen"));
		assertEquals("Rechnungssaldo (3); SaldoCorona (1) of 4 Views", usage.slices("Rechnungen", s -> s));
		assertNull(usage.slices("Event", s -> s), "a dimension on an axis is no slice");
	}

	@Test
	void noDominantSliceWithoutAMajority() throws Exception {
		ViewUsage usage = new ViewUsage();
		usage.add(view("A", ""), null, AT, null);
		usage.add(view("B", ""), null, AT, null);
		usage.add(view("C", ""), null, AT, null);
		assertNull(usage.dominantSlice("Rechnungen"));
	}

	@Test
	void theSliceIsTheActiveElementByItsOwnName() throws Exception {
		ViewUsage usage = new ViewUsage();
		usage.add(XMLUtil.stringTojdom("<view><filters><dimension name=\"Rechnungen\"><e>Rechnungssaldo</e>"
				+ "<e active=\"true\">Rechnungssaldo\\Rechnung</e><expansions/></dimension>"
				+ "<dimension name=\"Producer\"><e active=\"true\">*Alle Producer ohne Unassigned</e><expansions/></dimension></filters></view>"),
				null, AT, null);
		assertEquals("Rechnung (1) of 1 Views", usage.slices("Rechnungen", s -> s));
		assertNull(usage.slices("Producer", s -> s));
	}

	private static org.jdom2.Element view(String rechnungen, String bruttoFormat) throws Exception {
		return XMLUtil.stringTojdom("<view><columns><dimension name=\"Kennzahlen\"><e>Anzahl</e><e>Brutto</e><expansions/>"
				+ "<a name=\"format\" element=\"Anzahl\" value=\"#,##0\"/><a name=\"format\" element=\"Brutto\" value=\"" + bruttoFormat + "\"/>"
				+ "<a name=\"format\" element=\"*Umsatz\" value=\"#,##0 €\"/></dimension></columns>"
				+ "<rows><dimension name=\"Event\"><e>Alle Events</e><expansions/></dimension></rows>"
				+ "<filters><dimension name=\"Rechnungen\"><e active=\"true\">" + rechnungen + "</e><expansions/></dimension></filters>"
				+ "<passive/></view>");
	}
}

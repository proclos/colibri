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

package com.proclos.colibriweb.modules.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.olap.ExcelDashboardHelper.AppliedFilter;

/** The dashboard Excel export's sheet names and its metadata's applied filters. */
class ExcelDashboardHelperTest {

	@Test
	void sheetNameDropsCharactersExcelRefuses() {
		Set<String> taken = new HashSet<>();
		assertEquals("DB22387295C001", ExcelDashboardHelper.sheetName("DB:22387295:C001", "Data 1", taken));
		assertEquals("ab", ExcelDashboardHelper.sheetName("'a[b]*?/\\'", "Data 2", taken));
	}

	@Test
	void sheetNameFallsBackWhenNothingIsLeft() {
		Set<String> taken = new HashSet<>();
		assertEquals("Data 3", ExcelDashboardHelper.sheetName(null, "Data 3", taken));
		assertEquals("Data 4", ExcelDashboardHelper.sheetName(" :: ", "Data 4", taken));
	}

	@Test
	void sheetNameIsUniqueIgnoringCase() {
		Set<String> taken = new HashSet<>(Set.of("metadata"));
		assertEquals("Preise-Ermäßigungen", ExcelDashboardHelper.sheetName("Preise-Ermäßigungen", "Data 1", taken));
		assertEquals("preise-ermäßigungen (2)", ExcelDashboardHelper.sheetName("preise-ermäßigungen", "Data 2", taken));
		assertEquals("MetaData (2)", ExcelDashboardHelper.sheetName("MetaData", "Data 3", taken));
	}

	@Test
	void sheetNameKeepsExcelsLengthAlsoWithSuffix() {
		Set<String> taken = new HashSet<>();
		String longTitle = "Verkäufe pro Bestelldatum und Rechnungsdatum und Region";
		String first = ExcelDashboardHelper.sheetName(longTitle, "Data 1", taken);
		String second = ExcelDashboardHelper.sheetName(longTitle, "Data 2", taken);
		assertEquals(31, first.length());
		assertTrue(second.endsWith(" (2)") && second.length() <= 31, second);
	}

	@Test
	void metaDataEndsWithTheAppliedFiltersPerTable() {
		XSSFWorkbook wb = new XSSFWorkbook();
		Dashboard dash = new Dashboard();
		dash.setName("* Preise-Ermäßigungen");
		ColibriUser user = new ColibriUser();
		user.setFirstname("Test");
		user.setLastname("User");
		Map<String, List<AppliedFilter>> filters = new LinkedHashMap<>();
		filters.put("Preise-Ermäßigungen", List.of(new AppliedFilter("Lieferant", "All Available"),
				new AppliedFilter("Bestelldatum", "Zukünftige Bestellungen")));
		filters.put("Chart", List.of());
		new ExcelDashboardHelper(wb, "MetaData").createDashboardMetaData(dash, 2, null, user, filters);

		XSSFSheet sheet = wb.getSheet("MetaData");
		int header = -1;
		for (int r = 0; r <= sheet.getLastRowNum(); r++) {
			XSSFRow row = sheet.getRow(r);
			if (row != null && row.getCell(1) != null && "Applied Filters".equals(row.getCell(1).getStringCellValue())) {
				header = r;
			}
		}
		assertTrue(header > 0, "no Applied Filters section");
		// two tables: the one with filters gets its sheet name, the one without none
		assertEquals("Preise-Ermäßigungen", sheet.getRow(header + 1).getCell(1).getStringCellValue());
		assertEquals("Lieferant", sheet.getRow(header + 2).getCell(1).getStringCellValue());
		assertEquals("All Available", sheet.getRow(header + 2).getCell(2).getStringCellValue());
		assertEquals("Zukünftige Bestellungen", sheet.getRow(header + 3).getCell(2).getStringCellValue());
		assertNull(sheet.getRow(header + 4));
	}

	@Test
	void metaDataWithoutFiltersHasNoSection() {
		XSSFWorkbook wb = new XSSFWorkbook();
		Dashboard dash = new Dashboard();
		dash.setName("D");
		ColibriUser user = new ColibriUser();
		new ExcelDashboardHelper(wb, "MetaData").createDashboardMetaData(dash, 1, null, user, Map.of("T", List.of()));
		XSSFSheet sheet = wb.getSheet("MetaData");
		for (int r = 0; r <= sheet.getLastRowNum(); r++) {
			XSSFRow row = sheet.getRow(r);
			assertTrue(row == null || row.getCell(1) == null || !"Applied Filters".equals(row.getCell(1).getStringCellValue()));
		}
	}
}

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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.editors.olap.ChartDetail;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.olap.OlapDataRow;

/**
 * A dashboard widget whose query returns nothing for the portal group, not even the column header rows (stage,
 * 2026-11-13, "* Auslastung": "Index 0 out of bounds for length 0" and no download at all).
 */
class ExcelDashboardEmptyWidgetTest {

	/** A widget with one row and one column dimension and no calculated rows. */
	static class EmptyWidget extends ChartDetail {
		@Override
		public List<OlapDataRow> getOlapData() {
			return new ArrayList<>();
		}

		@Override
		public List<OlapDataRow> getOlapDataWithSum() {
			return new ArrayList<>();
		}

		@Override
		public List<DynamicDimension> getColumns() {
			return Collections.singletonList(null);
		}

		@Override
		public List<DynamicDimension> getRows() {
			return Collections.singletonList(null);
		}

		@Override
		public List<HeaderColumn> getDataHeader() {
			return new ArrayList<>();
		}

		@Override
		public List<DynamicDimension> getFilters() {
			return new ArrayList<>();
		}

		@Override
		public List<ChartViewSetting> getSettings() {
			return List.of(new ChartViewSetting());
		}
	}

	@Test
	void widgetWithoutAnyRowsExportsNoResults() {
		XSSFWorkbook wb = new XSSFWorkbook();
		assertDoesNotThrow(() -> new ExcelDashboardHelper(wb, "Auslastung").createDashboardData(new EmptyWidget()));
		assertNotNull(wb.getSheet("Auslastung"));
	}
}

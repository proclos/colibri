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

package com.proclos.colibriweb.modules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.SortMeta;
import org.primefaces.model.SortOrder;

import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;

class StoreHelperTest {

	private final StoreHelper helper = new StoreHelper();

	private void rows(String... values) {
		LinkedHashMap<String, HeaderColumn> header = new LinkedHashMap<>();
		HeaderColumn column = new HeaderColumn();
		column.setId(0);
		column.setName("a");
		header.put("a", column);
		helper.getData().clear();
		helper.getFilteredData().clear();
		for (int i = 0; i < values.length; i++) {
			DataRow row = new DataRow();
			row.setId((long) i);
			row.setData(new String[] { values[i] });
			row.setHeader(header);
			helper.getData().add(row);
			helper.getFilteredData().add(row);
		}
	}

	private static Map<String, FilterMeta> containing(String field, String text) {
		return Map.of(field, FilterMeta.builder().field(field).filterValue(text)
				.constraint((context, value, filter, locale) -> value != null && value.toString().contains(filter.toString())).build());
	}

	private static Map<String, SortMeta> sorted(SortOrder order) {
		return Map.of("a", SortMeta.builder().field("a").order(order).build());
	}

	private static List<String> values(List<DataRow> rows) {
		List<String> result = new ArrayList<>();
		for (DataRow row : rows) {
			result.add(row.getData()[0]);
		}
		return result;
	}

	/** Only the rows of the page were sorted: the smallest value stayed on a later page. */
	@Test
	void sortingCoversAllRowsNotJustThePage() {
		rows("c", "d", "b", "a");
		assertEquals(List.of("a", "b"), values(helper.load(0, 2, sorted(SortOrder.ASCENDING), Map.of())));
		assertEquals(List.of("c", "d"), values(helper.load(2, 2, sorted(SortOrder.ASCENDING), Map.of())));
	}

	@Test
	void withoutSortingTheOriginalOrderComesBack() {
		rows("c", "a", "b");
		helper.load(0, 3, sorted(SortOrder.ASCENDING), Map.of());
		assertEquals(List.of("c", "a", "b"), values(helper.load(0, 3, Map.of(), Map.of())));
	}

	@Test
	void theSameFilterAppliesAgainAfterItWasCleared() {
		rows("ab", "cd");
		assertEquals(1, helper.count(containing("a", "a")));
		assertEquals(2, helper.count(Map.of()));
		assertEquals(1, helper.count(containing("a", "a")));
	}

	@Test
	void removingOneOfTwoFiltersFiltersAgain() {
		rows("ab", "ac");
		Map<String, FilterMeta> two = new LinkedHashMap<>(containing("a", "a"));
		two.putAll(containing("b", "x"));
		assertEquals(0, helper.count(two));
		assertEquals(2, helper.count(containing("a", "a")));
	}

	@Test
	void aPageBeyondTheFilteredRowsIsEmpty() {
		rows("ab", "cd");
		helper.count(containing("a", "a"));
		assertEquals(List.of(), helper.load(100, 10, Map.of(), containing("a", "a")));
	}

	@Test
	void numbersSortByTheirValueAndBeforeText() {
		rows("10", "9", "text", "-1.5", "100");
		assertEquals(List.of("-1.5", "9", "10", "100", "text"), values(helper.load(0, 5, sorted(SortOrder.ASCENDING), Map.of())));
	}
}

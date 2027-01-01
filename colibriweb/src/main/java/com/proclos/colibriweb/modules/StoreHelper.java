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

import static org.omnifaces.util.Messages.addGlobalError;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import org.apache.commons.collections4.ComparatorUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.math.NumberUtils;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.LazyDataModel;
import org.primefaces.model.SortMeta;
import org.primefaces.model.SortOrder;
import org.primefaces.model.StreamedContent;
import org.primefaces.model.filter.FilterConstraint;

import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

import jakarta.faces.context.FacesContext;

public class StoreHelper extends LazyDataModel<DataRow> {

	/** Numbers by their value and before any text, texts as they are. */
	static int compareValues(String value1, String value2) {
		boolean number1 = NumberUtils.isParsable(value1);
		boolean number2 = NumberUtils.isParsable(value2);
		if (number1 && number2) {
			int value = new BigDecimal(value1).compareTo(new BigDecimal(value2));
			return value != 0 ? value : Strings.CS.compare(value1, value2);
		}
		if (number1 != number2 && value1 != null && value2 != null) {
			return number1 ? -1 : 1;
		}
		return Strings.CS.compare(value1, value2);
	}

	public class LazySorter implements Comparator<DataRow> {

		private String sortField;
		private SortOrder sortOrder;

		public LazySorter(String sortField, SortOrder sortOrder) {
			this.sortField = sortField;
			this.sortOrder = sortOrder;
		}

		@Override
		public int compare(DataRow row1, DataRow row2) {
			try {
				String value1 = row1.get(sortField);
				String value2 = row2.get(sortField);

				int value = compareValues(value1, value2);

				return SortOrder.ASCENDING.equals(sortOrder) ? value : -1 * value;
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}

	}

	private List<HeaderColumn> dataHeader = new ArrayList<HeaderColumn>();
	private List<DataRow> data = new ArrayList<DataRow>();
	private List<DataRow> filteredData = new ArrayList<DataRow>();
	private StoreInfo store;
	private boolean exportSelection = false;

	private Locale locale = Locale.getDefault();
	private boolean columnFilters = false;
	private BiFunction<DataRow, HeaderColumn, String> cellValueFunction;
	private Map<String, String> filter = new HashMap<>();

	public void error(String message) {
		addGlobalError(message);
	}

	public boolean isExportSelection() {
		return exportSelection;
	}

	public void setExportSelection(boolean exportSelection) {
		this.exportSelection = exportSelection;
	}

	public String eval(DataRow row, HeaderColumn col) {
		if (cellValueFunction != null) {
			return cellValueFunction.apply(row, col);
		}
		return row.getData()[col.getId()];
	}

	public void setCellValueFunction(BiFunction<DataRow, HeaderColumn, String> cellValueFunction) {
		this.cellValueFunction = cellValueFunction;
	}

	public void executeInternal(IProcessor processor) throws ComponentRuntimeException {
		try {
			data.clear();
			filter.clear(); // new rows: the filter in force has not been applied to them
			Row row = processor.current();
			LinkedHashMap<String, HeaderColumn> sourceHeader = new LinkedHashMap<>();
			for (int i = 0; i < row.size(); i++) {
				HeaderColumn c = new HeaderColumn();
				c.setId(i);
				c.setName(row.getColumn(i).getName());
				c.setType(row.getColumn(i).getValueType());
				sourceHeader.put(c.getName(), c);
			}
			dataHeader = new ArrayList<>(sourceHeader.values());
			long lineNumber = 0;
			while (processor.next() != null) {
				row = processor.current();
				DataRow dataRow = new DataRow();
				dataRow.setId(lineNumber);
				String[] coldata = new String[row.size()];
				for (int i = 0; i < row.size(); i++) {
					Object v = row.getColumn(i).getValue();
					coldata[i] = v != null ? v.toString() : null;
				}
				dataRow.setData(coldata);
				dataRow.setHeader(sourceHeader);
				data.add(dataRow);
				lineNumber++;
			}

			filteredData.clear();
			filteredData.addAll(data);
		} catch (ComponentRuntimeException e) {
			try {
				processor.close();
			} catch (Exception e1) {
				// closing after a failure is best effort
			}
			throw e;
		}
	}

	public StreamedContent getPreviewXLSX() {
		return DataExporter.getPreviewXLSX(getStore() != null ? getStore().getName() : "export", getDataHeader(), getFilteredData(), this::error);
	}

	public StreamedContent getPreviewCSV() {
		return DataExporter.getPreviewCSV(getStore() != null ? getStore().getName() : "export", getDataHeader(), getFilteredData(), this::error);
	}

	public List<HeaderColumn> getDataHeader() {
		return dataHeader;
	}

	public List<DataRow> getData() {
		return data;
	}

	public List<DataRow> getFilteredData() {
		return filteredData;
	}

	public void setFilteredData(List<DataRow> filteredData) {
		this.filteredData = filteredData;
	}

	public StoreInfo getStore() {
		return store;
	}

	public void setStore(StoreInfo store) {
		this.store = store;
		dataHeader.clear();
		data.clear();
		filteredData.clear();
	}

	public Locale getLocale() {
		return locale;
	}

	public void setLocale(Locale locale) {
		this.locale = locale;
	}

	public boolean isColumnFilters() {
		return columnFilters;
	}

	public void setColumnFilters(boolean columnFilters) {
		this.columnFilters = columnFilters;
	}

	@Override
	public int count(Map<String, FilterMeta> filterBy) {
		return calculateFilter(filterBy).size();
	}

	@Override
	public List<DataRow> load(int first, int pageSize, Map<String, SortMeta> sortBy, Map<String, FilterMeta> filterBy) {
		List<DataRow> rows = calculateFilter(filterBy);
		if (!sortBy.isEmpty()) {
			List<Comparator<DataRow>> comparators = sortBy.values().stream().map(o -> new LazySorter(o.getField(), o.getOrder())).collect(Collectors.toList());
			Comparator<DataRow> cp = ComparatorUtils.chainedComparator(comparators); // from apache
			rows = new ArrayList<>(rows); // all rows, not the ones of this page; a copy, so that the original order can come back
			rows.sort(cp);
		}
		int end = Math.min(first + pageSize, rows.size());
		return rows.subList(Math.min(first, end), end);
	}

	private boolean needsFiltering(Map<String, FilterMeta> filterBy) {
		if (filterBy == null || filterBy.isEmpty()) {
			return false;
		}
		if (filterBy.size() != filter.size()) {
			return true;
		}
		for (String key : filterBy.keySet()) {
			if (!Objects.equals(filterBy.get(key).toString(), filter.get(key))) {
				return true;
			}
		}
		return false;
	}

	private List<DataRow> calculateFilter(Map<String, FilterMeta> filterBy) {
		if (needsFiltering(filterBy)) {
			this.filter = new HashMap<>();
			for (String key : filterBy.keySet()) {
				this.filter.put(key, filterBy.get(key).toString());
			}
			filteredData.clear();
			for (DataRow row : data) {
				if (filter(FacesContext.getCurrentInstance(), filterBy.values(), row)) {
					filteredData.add(row);
				}
			}
		}
		if (filterBy == null || filterBy.isEmpty()) {
			// reset filter
			filter.clear();
			if (filteredData.size() != data.size()) {
				filteredData.clear();
				filteredData.addAll(data);
			}
		}
		return filteredData;
	}

	private boolean filter(FacesContext context, Collection<FilterMeta> filterBy, DataRow row) {
		boolean matching = true;

		for (FilterMeta filter : filterBy) {
			FilterConstraint constraint = filter.getConstraint();
			Object filterValue = filter.getFilterValue();

			try {
				if (filter.isGlobalFilter()) {
					matching = false;
					for (String d : row.getData()) {
						if (constraint.isMatching(context, d, filterValue, getLocale())) {
							matching = true;
							break;
						}
					}
				} else {
					Object columnValue = row.get(filter.getField());
					matching = constraint.isMatching(context, columnValue, filterValue, getLocale());
				}
			} catch (Exception e) {
				matching = false;
			}

			if (!matching) {
				break;
			}
		}
		return matching;
	}

	public void toggleColumnByName(String colName) {
		dataHeader.stream()
				.filter(c -> colName.equals(c.getName()))
				.findFirst()
				.ifPresent(c -> c.setVisible(!Boolean.TRUE.equals(c.getVisible())));
	}

}

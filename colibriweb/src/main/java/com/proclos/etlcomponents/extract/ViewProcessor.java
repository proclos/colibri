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

package com.proclos.etlcomponents.extract;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.StringJoiner;
import java.util.stream.Collectors;

import org.jdom2.Element;

import com.proclos.colibriweb.editors.olap.ViewLoadResult;
import com.proclos.colibriweb.editors.olap.ViewLoader;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.CellContent;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.olap.CellsUtil;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.OlapTimeUtil;
import com.proclos.colibriweb.olap.OlapUtil;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;

public class ViewProcessor extends Processor {

	private List<OlapDataRow> dataRows;
	private Row row;
	private int index = 0;
	/** The output lines, one text per output column: the column header lines first, then the data lines. */
	private List<String[]> lines;
	private CubeViewExtractConfig config;
	private ViewLoadResult result;
	private ColibriUser user;

	public ViewProcessor(CubeViewExtractConfig config, ColibriUser user) {
		this.config = config;
		this.user = user;
	}

	public static void applyOverrides(DynamicDimension dw, String elementName) throws ComponentRuntimeException {
		if (elementName.startsWith("*[") && elementName.endsWith("]")) {// special handling time dimension / inline synthetic elements
			if (dw.isTimeDimension()) {
				try {
					String timeSpan = elementName.substring(2, elementName.length() - 1);
					String[] dateElements = timeSpan.split("\\-");
					java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd.MM.yyyy");
					Date startDate = f.parse(dateElements[0]);
					Date endDate = f.parse(dateElements[1]);
					OlapTimeUtil tu = new OlapTimeUtil(dw.getManagedDimension(), dw.getDynamicForrest(), null, ElementOperation.SUM);
					tu.setStartDate(startDate);
					tu.setEndDate(endDate);
					tu.preview(); // sets synthetic element as filter
				} catch (Exception e) {
					throw new ComponentRuntimeException("Unparsable time span: " + elementName, e);
				}
			} else {
				try {
					String elementsInfo = elementName.substring(2, elementName.length() - 1);
					String[] elements = elementsInfo.split("\\|");
					List<INamedValue<Double>> children = Arrays.asList(elements).stream().map(c -> new NamedValue<Double>(c)).collect(Collectors.toList());
					String synName = DimensionMetadataUtil.SYNPREFIX + elementName.substring(1);
					IElement synElement = dw.getDynamicForrest().addSyntheticElement(synName, children, true, false, ElementOperation.SUM, null);
					ElementWrapper w = new ElementWrapper();
					w.setElement(synElement);
					dw.getSelectionHandler().getSelectedElementObjects().add(0, w);
					dw.getSelectionHandler().setSelectedFilterElement(w);
				} catch (Exception e) {
					throw new ComponentRuntimeException("Unparsable inline synthetic element: " + elementName, e);
				}
			}
		} else {
			IElement element = dw.getElementByName(elementName);
			if (element != null) {
				ElementWrapper wrapper = new ElementWrapper();
				wrapper.setElement(element);
				dw.getSelectionHandler().getSelectedElementObjects().clear();
				dw.getSelectionHandler().getSelectedElementObjects().add(wrapper);
				dw.getSelectionHandler().setSelectedFilterElement(wrapper);
			} else {
				throw new ComponentRuntimeException("Element " + elementName + " not found in filter dimension " + dw.getName());
			}
		}
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (index < lines.size()) {
			String[] line = lines.get(index++);
			for (int i = 0; i < line.length; i++) {
				row.getColumn(i).setValue(line[i]);
			}
			return true;
		}
		return false;
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return row;
	}

	/** The extract's language, else the View's; null, the installation's, if neither has one. */
	private String language() {
		String language = config.language != null && !config.language.isBlank() ? config.language : config.colibriView.getLanguage();
		return language != null && !language.isBlank() ? language : null;
	}

	/** The extract's format, else the View's; also one that isn't among the formats offered for Views. */
	private CellFormat numberFormat() {
		String pattern = config.numberFormat != null && !config.numberFormat.isEmpty() ? config.numberFormat : config.colibriView.getNumberFormat();
		CellFormat known = ViewFormats.getInstance().getCellFormat(pattern);
		return pattern == null || pattern.isBlank() || known != ViewFormats.DEFAULTFORMAT ? known : new CellFormat(pattern, CellFormat.DEFAULT_NUMBERFORMAT_LABEL);
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		IOLAPConnection connection = config.colibriView.getConnection().getEtlOlapConnection();
		IDatabase database = connection.getDatabase(false, true);
		ICube cube = database.getCubeByName(config.cubeName);
		if (cube == null) {
			throw new ComponentRuntimeException("Cube " + config.cubeName + " not found.");
		}
		ViewLoader loader = new ViewLoader(config.colibriView.getConnection(), cube.getDimensions(), user, null, config.colibriView.getId(), true); // ETL: no portal group
		result = loader.load(config.viewDefinition, new DynamicElementCache());
		// do filter override
		List<DynamicDimension> allFilters = new ArrayList<>(result.filterDimensions);
		allFilters.addAll(result.passiveDimensions);
		for (String name : config.filterOverride.keySet()) {
			if (allFilters.stream().noneMatch(d -> d.getName().equals(name))) { // ignored, it would deliver the unfiltered figures
				throw new ComponentRuntimeException("Dimension " + name + " is not a filter of view " + config.colibriView.getName());
			}
		}
		for (DynamicDimension dw : allFilters) {
			if (config.filterOverride.containsKey(dw.getName())) {
				String elementName = config.filterOverride.get(dw.getName());
				applyOverrides(dw, elementName);
			}
		}
		OlapUtil util = new OlapUtil(cube, allFilters, result.columnDimensions, result.rowDimensions,
				numberFormat(), LocaleUtil.getInstance().getLocale(language()),
				config.zeroSuppression);
		util.resetLimits(); // allow unlimited data to display...
		prepare(util.getData(), result.rowDimensions, result.columnDimensions);
	}

	/**
	 * The output of the View's rows as computed: one column per row dimension (one per attribute column where its
	 * attribute has several), named after the dimension or the attribute column, then one per data column, named after
	 * its column elements joined by ":". The lines: the column header lines (unless left out), then per data row the
	 * element (or its attribute's values) of each row dimension and the formatted cell values.
	 * <p>
	 * Built from the rows' elements and cells, not from their display texts: those are built on demand
	 * ({@link OlapDataRow#initFromInfo()}, since 2026-03) and in the table's layout, with blanks for repeated
	 * coordinates and a multi-column attribute spread over several cells. Reading them (null without initFromInfo)
	 * made every CubeView extract with data fail with a NullPointerException.
	 */
	void prepare(List<OlapDataRow> data, List<DynamicDimension> rowDimensions, List<DynamicDimension> columnDimensions) {
		dataRows = data;
		index = 0;
		row = new Row();
		lines = new ArrayList<>();
		if (data.isEmpty()) {
			return;
		}
		List<String> names = new ArrayList<>();
		int[] widths = new int[rowDimensions.size()];
		for (int x = 0; x < rowDimensions.size(); x++) {
			DynamicDimension d = rowDimensions.get(x);
			IAttribute a = d.getSelectionHandler().getAttribute();
			List<String> headers = a != null && a.isMultiColumn() ? a.getAttributeDisplayList() : List.of(d.getName());
			for (String header : headers) {
				names.add(header == null || header.isEmpty() ? d.getName() : header);
			}
			widths[x] = headers.size();
		}
		int rowHeaderColumns = names.size();
		int headerLines = Math.min(columnDimensions.size(), data.size());
		int dataColumns = headerLines > 0 ? data.get(0).getDimensionElementInfos().length - rowDimensions.size()
				: data.get(0).getRawValueCount();
		String[][] headers = new String[headerLines][dataColumns];
		for (int y = 0; y < headerLines; y++) {
			ElementInfo[] infos = data.get(y).getDimensionElementInfos();
			IAttribute a = columnDimensions.get(y).getSelectionHandler().getAttribute();
			for (int x = 0; x < dataColumns; x++) {
				headers[y][x] = text(infos[rowDimensions.size() + x].getElement(), a);
			}
		}
		for (int x = 0; x < dataColumns; x++) {
			StringJoiner name = new StringJoiner(":");
			for (int y = 0; y < headerLines; y++) {
				name.add(headers[y][x]);
			}
			names.add(name.toString());
		}
		int first = config.ommitRowHeader ? rowHeaderColumns : 0;
		for (int i = first; i < names.size(); i++) {
			row.addColumn(new Column(names.get(i)));
		}
		if (!config.ommitColumnHeader) {
			for (int y = 0; y < headerLines; y++) {
				String[] line = new String[names.size()];
				Arrays.fill(line, 0, rowHeaderColumns, "");
				System.arraycopy(headers[y], 0, line, rowHeaderColumns, dataColumns);
				lines.add(Arrays.copyOfRange(line, first, line.length));
			}
		}
		for (int y = headerLines; y < data.size(); y++) {
			OlapDataRow r = data.get(y);
			ElementInfo[] infos = r.getDimensionElementInfos();
			String[] line = new String[names.size()];
			int k = 0;
			for (int x = 0; x < rowDimensions.size(); x++) {
				IElement e = infos != null && x < infos.length ? infos[x].getElement() : null;
				IAttribute a = rowDimensions.get(x).getSelectionHandler().getAttribute();
				List<String> values = e == null ? List.of() : a != null ? a.evaluateList(e) : List.of(e.getName());
				for (int c = 0; c < widths[x]; c++) {
					line[k++] = c < values.size() && values.get(c) != null ? values.get(c) : "";
				}
			}
			for (int x = 0; x < dataColumns; x++) {
				CellContent c = r.getCellContent(x);
				line[k++] = c == null ? "" : CellsUtil.getFormattedValue(c.getValue(), c.getFormat());
			}
			lines.add(Arrays.copyOfRange(line, first, line.length));
		}
	}

	/** A column element's text: its attribute's value, or its name. */
	private static String text(IElement element, IAttribute attribute) {
		if (element == null) {
			return "";
		}
		if (attribute != null) {
			try {
				return String.valueOf(attribute.evaluate(element));
			} catch (Exception e) {
				// as the View: the name where the attribute has no value
			}
		}
		return element.getName();
	}

	public List<OlapDataRow> getOlapRows() {
		return dataRows;
	}

	public ViewLoadResult getResult() {
		return result;
	}

	public Element asXML() {
		Element view = new Element("data");
		for (OlapDataRow r : getOlapRows()) {
			r.initFromInfo(); // toXML writes the row's texts
			view.addContent(r.toXML());
		}
		return view;
	}

	@Override
	protected void cleanUp() {
		try {
			dataRows = null;
			lines = null;
			result = null;
		} catch (Exception e) {
			// IGNORE
		}
	}

}
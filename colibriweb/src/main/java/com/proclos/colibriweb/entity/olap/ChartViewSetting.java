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

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.time.Instant;
import java.util.List;

import org.hibernate.Hibernate;
import org.jdom2.Element;

import com.proclos.colibriweb.ISelectionItem;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.olap.ChartPosition;
import com.proclos.colibriweb.editors.olap.LayoutDetail;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferable;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.joc.IElement.ElementOperation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "chartviewsetting_view_id_idx", columnList = "view_id") }) // foreign keys: deletes and lookups without a full scan
public class ChartViewSetting extends BaseEntity implements ITransferable, ICopyable<ChartViewSetting>, ISelectionItem {

	private static final Logger log = LogManager.getLogger(ChartViewSetting.class);

	public static enum ChartViewType {
		NORMAL, SELECTION, PDF
	}

	private static final long serialVersionUID = -8381706020572853357L;
	@ManyToOne(fetch = FetchType.LAZY)
	private DashboardView view;
	@Transient
	private Chart chart;

	private String title;
	private String label;
	private String description;

	private String position;
	private Integer sortOrder;
	private String styleClass;
	private Boolean searchable = false;
	private Boolean sortable = true;
	@Column(columnDefinition = "boolean default true")
	private Boolean drillable = true;
	@Enumerated(EnumType.STRING)
	private ElementOperation aggregateMode = null;
	private Integer minWidthCol = 120;
	private Integer maxWidthCol = 240;
	private Integer height;
	private Integer width;
	private Integer fontSize = 13;
	private Boolean editable = false;
	private Integer chartType = -1;
	private Boolean swapAxes = false;
	private Boolean swapData = false;
	private Boolean multiAxis = false;
	private Boolean fillAccumulatedLineArea = false;
	private Boolean aggregateValues = false;
	private Integer compression = 0;
	private Integer columnLevel = 0;
	private Integer rowLevel = 0;
	private Integer circularColumns = 3;
	private ChartViewType chartViewType = ChartViewType.NORMAL;
	private String pdfFetcherAttribute;
	private String pdfNameAttribute;
	private Integer showLegend = 4;
	private Integer columnCount = 0;
	private Integer rowCount = 0;
	private Integer minRows = 0;
	private Boolean hideNegative = false;
	/** The widget's own no-data text: a title and a line below it; empty = the theme's text (widget.noData). */
	@Column(length = 1000)
	private String noDataTitle;
	@Column(length = 1000)
	private String noDataText;
	/**
	 * The reader may switch between the top and the bottom rows ("Top n / Bottom n"): the bottom ones are the
	 * rows with the lowest values, without empty and 0 ones (Chart). Only with a row count.
	 */
	private Boolean orderSwitch = false;
	/** The title while the bottom rows are shown; empty = the title. */
	@Column(length = 1000)
	private String bottomTitle;
	/** The description while the bottom rows are shown; empty = the description. */
	@Column(length = 2000)
	private String bottomDescription;

	/** The reader shows the bottom rows (see orderSwitch): for the session only, never saved. */
	@Transient
	private boolean bottomShown;
	@Transient
	private ChartPosition chartPosition;
	@Transient
	private Boolean showChartProperties = false;
	@Transient
	private String importId;
	@Transient
	private SelectOneMenuListSelector<ChartViewType> chartViewTypeSelector;
	@Transient
	private SelectOneMenuListSelector<ElementOperation> aggregateModeSelector;

	// ----------------------------------------------------------------
	// Row-Selection
	// ----------------------------------------------------------------
	//
	// olapSelectionMode:
	// 0...no Selection
	// 1...single Selection
	// 2...multiple Selection
	//
	// maxSelectedOlapRows (multiple Selection):
	// 0... no maximum
	// maximum Number of selected Rows
	// adding a row will remove the first one
	//
	// preSelectedOlapRows:
	// number of rows to be selected on startup
	//
	// ----------------------------------------------------------------
	private Integer olapSelectionMode = 1;
	private Integer maxSelectedOlapRows = 0;
	private Integer minSelectedOlapRows = 0;
	private Integer preSelectedOlapRows = 0;

	public ChartViewSetting() {
	}

	public ChartViewSetting(DashboardView view, Chart chart) {
		this.view = view;
		this.chart = chart;
	}

	@PostLoad
	public void postLoad() {
	}

	@Override
	public ChartViewSetting copyOf() {
		return copyOf(new ChartViewSetting());

	}

	@Override
	public <S extends ChartViewSetting> S copyOf(S copy) {
		copy.setTitle(getTitle());
		copy.setLabel(getLabel());
		copy.setDescription(getDescription());
		copy.setPosition(getPosition());
		copy.setStyleClass(getStyleClass());
		copy.setSortOrder(this.getSortOrder());
		copy.setSearchable(getSearchable());
		copy.setSortable(getSortable());
		copy.setDrillable(getDrillable());
		copy.setAggregateMode(getAggregateMode());
		copy.setView(getView());
		copy.setOlapSelectionMode(getOlapSelectionMode());
		copy.setMaxSelectedOlapRows(getMaxSelectedOlapRows());
		copy.setMinSelectedOlapRows(getMinSelectedOlapRows());
		copy.setPreSelectedOlapRows(getPreSelectedOlapRows());
		copy.setMinWidthCol(getMinWidthCol());
		copy.setMaxWidthCol(getMaxWidthCol());
		copy.setChartType(getChartType());
		copy.setChartPosition(new ChartPosition(getChartPosition().toString()));
		copy.setEditable(getEditable());
		copy.setSwapAxes(getSwapAxes());
		copy.setSwapData(getSwapData());
		copy.setMultiAxis(getMultiAxis());
		copy.setFillAccumulatedLineArea(getFillAccumulatedLineArea());
		copy.setAggregateValues(getAggregateValues());
		copy.setCompression(getCompression());
		copy.setColumnLevel(getColumnLevel());
		copy.setRowLevel(getRowLevel());
		copy.setCircularColumns(getCircularColumns());
		copy.setActive(getActive());
		copy.setHeight(getHeight());
		copy.setWidth(getWidth());
		copy.setFontSize(getFontSize());
		copy.setChartViewType(getChartViewType());
		copy.setPdfFetcherAttribute(getPdfFetcherAttribute());
		copy.setPdfNameAttribute(getPdfNameAttribute());
		copy.setShowLegend(getShowLegend());
		copy.setColumnCount(getColumnCount());
		copy.setRowCount(getRowCount());
		copy.setMinRows(getMinRows());
		copy.setHideNegative(isHideNegative());
		copy.setNoDataTitle(getNoDataTitle());
		copy.setNoDataText(getNoDataText());
		copy.setOrderSwitch(isOrderSwitch());
		copy.setBottomTitle(getBottomTitle());
		copy.setBottomDescription(getBottomDescription());
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		Element chart = new Element("chart");
		return toXml(chart);
	}

	protected Element toXml(Element chart) throws ExportException {
		try {
			if (getActive() != null) {
				chart.setAttribute("active", String.valueOf(getActive()));
			}
			if (getTitle() != null) {
				chart.setAttribute("title", getTitle());
			}
			if (getLabel() != null) {
				chart.setAttribute("label", getLabel());
			}
			if (getDescription() != null) {
				chart.setAttribute("description", getDescription());
			}
			if (getPosition() != null) {
				chart.setAttribute("position", getPosition());
			}
			if (getStyleClass() != null) {
				chart.setAttribute("styleClass", getStyleClass());
			}
			chart.setAttribute("sortOrder", String.valueOf(getSortOrder() == null ? 0 : getSortOrder()));
			chart.setAttribute("id", String.valueOf(getId())); // needed for filter resolution
			chart.setAttribute("searchable", String.valueOf(getSearchable()));
			chart.setAttribute("sortable", String.valueOf(getSortable()));
			chart.setAttribute("drillable", String.valueOf(getDrillable()));
			chart.setAttribute("aggregateMode", String.valueOf(getAggregateMode()));
			chart.setAttribute("selectionMode", String.valueOf(getOlapSelectionMode()));
			if (getMaxSelectedOlapRows() != null) {
				chart.setAttribute("selectionMax", String.valueOf(getMaxSelectedOlapRows()));
			}
			if (getMinSelectedOlapRows() != null) {
				chart.setAttribute("selectionMin", String.valueOf(getMinSelectedOlapRows()));
			}
			if (getPreSelectedOlapRows() != null) {
				chart.setAttribute("selectionPre", String.valueOf(getPreSelectedOlapRows()));
			}
			if (getMinWidthCol() != null) {
				chart.setAttribute("minWidthCol", String.valueOf(getMinWidthCol()));
			}

			// --- feature #871 --------------------------------------
			if (getMaxWidthCol() != null) {
				chart.setAttribute("maxWidthCol", String.valueOf(getMaxWidthCol()));
			}

			// -------------------------------------------------------

			if (getChartType() != null) {
				chart.setAttribute("chartType", String.valueOf(getChartType()));
			}
			chart.setAttribute("swapAxes", String.valueOf(getSwapAxes()));
			chart.setAttribute("swapData", String.valueOf(getSwapData()));
			chart.setAttribute("multiAxis", String.valueOf(getMultiAxis()));
			chart.setAttribute("fillAccumulatedLineArea", String.valueOf(getFillAccumulatedLineArea()));
			chart.setAttribute("aggregateValues", String.valueOf(getAggregateValues()));
			chart.setAttribute("compression", String.valueOf(getCompression()));
			chart.setAttribute("columnLevel", String.valueOf(getColumnLevel()));
			chart.setAttribute("rowLevel", String.valueOf(getRowLevel()));
			chart.setAttribute("circularColumns", String.valueOf(getKpiColumns())); // unclamped: a KPI widget's 0
			if (getHeight() != null) {
				chart.setAttribute("height", String.valueOf(getHeight()));
			}
			if (getWidth() != null) {
				chart.setAttribute("width", String.valueOf(getWidth()));
			}
			if (getFontSize() != null) {
				chart.setAttribute("fontSize", String.valueOf(getFontSize()));
			}
			if (getChartViewType() != null) {
				chart.setAttribute("chartViewType", String.valueOf(getChartViewType()));
			}
			if (getPdfFetcherAttribute() != null) {
				chart.setAttribute("pdfFetcherAttribute", getPdfFetcherAttribute());
			}
			if (getPdfNameAttribute() != null) {
				chart.setAttribute("pdfNameAttribute", getPdfNameAttribute());
			}
			chart.setAttribute("showLegend", String.valueOf(getShowLegend()));
			chart.setAttribute("columnCount", String.valueOf(getColumnCount()));
			chart.setAttribute("rowCount", String.valueOf(getRowCount()));
			chart.setAttribute("minRows", String.valueOf(getMinRows()));
			chart.setAttribute("hideNegative", String.valueOf(isHideNegative()));
			if (getNoDataTitle() != null) {
				chart.setAttribute("noDataTitle", getNoDataTitle());
			}
			if (getNoDataText() != null) {
				chart.setAttribute("noDataText", getNoDataText());
			}
			chart.setAttribute("orderSwitch", String.valueOf(isOrderSwitch()));
			if (getBottomTitle() != null) {
				chart.setAttribute("bottomTitle", getBottomTitle());
			}
			if (getBottomDescription() != null) {
				chart.setAttribute("bottomDescription", getBottomDescription());
			}

			return chart;
		} catch (Exception e) {
			log.warn("ChartViewSetting.toXml failed: " + Errors.describe(e), e);
			throw new ExportException(e.getMessage());
		}
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			setModificationDate(Instant.now());
			setActive(Boolean.valueOf(element.getAttributeValue("active", "true")));
			setTitle(element.getAttributeValue("title"));
			setLabel(element.getAttributeValue("label"));
			setDescription(element.getAttributeValue("description"));
			setPosition(element.getAttributeValue("position"));
			setStyleClass(element.getAttributeValue("styleClass"));
			setSortOrder(Integer.parseInt(element.getAttributeValue("sortOrder", "0")));
			setSearchable(Boolean.valueOf(element.getAttributeValue("searchable")));
			setSortable(Boolean.valueOf(element.getAttributeValue("sortable")));
			setDrillable(Boolean.valueOf(element.getAttributeValue("drillable", "true")));
			String aggregateModeString = element.getAttributeValue("aggregateMode");
			try {
				setAggregateMode(ElementOperation.valueOf(aggregateModeString));
			} catch (Exception e) {
				setAggregateMode(null);
			}
			setOlapSelectionMode(Integer.parseInt(element.getAttributeValue("selectionMode", "1")));
			setMaxSelectedOlapRows(Integer.parseInt(element.getAttributeValue("selectionMax", "0")));
			setMinSelectedOlapRows(Integer.parseInt(element.getAttributeValue("selectionMin", "0")));
			setPreSelectedOlapRows(Integer.parseInt(element.getAttributeValue("selectionPre", "0")));
			if (element.getAttribute("minWidthCol") != null) {
				setMinWidthCol(Integer.parseInt(element.getAttributeValue("minWidthCol", "100")));
			} else {
				setMinWidthCol(null);
			}

			// --- feature #871 --------------------------------------
			if (element.getAttribute("maxWidthCol") != null) {
				setMaxWidthCol(Integer.parseInt(element.getAttributeValue("maxWidthCol", "100")));
			} else {
				setMaxWidthCol(null);
			}

			// -------------------------------------------------------

			String chartTypeString = element.getAttributeValue("chartType");
			if (chartTypeString != null) {
				try {
					setChartType(Integer.valueOf(chartTypeString));
				} catch (Exception e) {
					// not a number: the default chart type
				}
				;
			}

			String swapAxesString = element.getAttributeValue("swapAxes");
			if (swapAxesString != null) {
				setSwapAxes(Boolean.valueOf(swapAxesString));
			}

			String swapDataString = element.getAttributeValue("swapData");
			if (swapDataString != null) {
				setSwapData(Boolean.valueOf(swapDataString));
			}
			String multiAxisString = element.getAttributeValue("multiAxis");
			if (multiAxisString != null) {
				setMultiAxis(Boolean.valueOf(multiAxisString));
			}
			String fillAccumulatedLineAreaString = element.getAttributeValue("fillAccumulatedLineArea");
			if (fillAccumulatedLineAreaString != null) {
				setFillAccumulatedLineArea(Boolean.valueOf(fillAccumulatedLineAreaString));
			}
			String aggregateValuesString = element.getAttributeValue("aggregateValues");
			if (aggregateValuesString != null) {
				setAggregateValues(Boolean.valueOf(aggregateValuesString));
			}
			String compressionString = element.getAttributeValue("compression");
			setCompression(Integer.parseInt(compressionString == null ? "0" : compressionString));
			setColumnLevel(Integer.parseInt(element.getAttributeValue("columnLevel", "0")));
			setRowLevel(Integer.parseInt(element.getAttributeValue("rowLevel", "0")));
			setCircularColumns(Integer.parseInt(element.getAttributeValue("circularColumns", "2")));
			setImportId(element.getAttributeValue("id"));
			setHeight(Integer.parseInt(element.getAttributeValue("height", "300")));
			setWidth(Integer.parseInt(element.getAttributeValue("width", "600")));
			setFontSize(Integer.parseInt(element.getAttributeValue("fontSize", "13")));
			String chartViewTypeString = element.getAttributeValue("chartViewType", ChartViewType.NORMAL.toString());
			try {
				setChartViewType(ChartViewType.valueOf(chartViewTypeString));
			} catch (Exception e) {
				setChartViewType(ChartViewType.NORMAL);
			}
			setPdfFetcherAttribute(element.getAttributeValue("pdfFetcherAttribute"));
			setPdfNameAttribute(element.getAttributeValue("pdfNameAttribute"));
			setShowLegend(Integer.parseInt(element.getAttributeValue("showLegend", "4")));
			setColumnCount(Integer.parseInt(element.getAttributeValue("columnCount", "0")));
			setRowCount(Integer.parseInt(element.getAttributeValue("rowCount", "0")));
			setMinRows(Integer.parseInt(element.getAttributeValue("minRows", "0")));
			setHideNegative(Boolean.parseBoolean(element.getAttributeValue("hideNegative", "false")));
			setNoDataTitle(element.getAttributeValue("noDataTitle"));
			setNoDataText(element.getAttributeValue("noDataText"));
			setOrderSwitch(Boolean.parseBoolean(element.getAttributeValue("orderSwitch", "false")));
			setBottomTitle(element.getAttributeValue("bottomTitle"));
			setBottomDescription(element.getAttributeValue("bottomDescription"));
			chart = null; // force reinit
		} catch (Exception e) {
			throw new ImportException(e.getMessage());
		}
	}

	public String getNoDataTitle() {
		return noDataTitle;
	}

	public void setNoDataTitle(String noDataTitle) {
		this.noDataTitle = blankToNull(noDataTitle);
	}

	public String getNoDataText() {
		return noDataText;
	}

	public void setNoDataText(String noDataText) {
		this.noDataText = blankToNull(noDataText);
	}

	public boolean isOrderSwitch() {
		return Boolean.TRUE.equals(orderSwitch);
	}

	public void setOrderSwitch(boolean orderSwitch) {
		this.orderSwitch = orderSwitch;
		if (!orderSwitch) {
			bottomShown = false;
		}
	}

	public String getBottomTitle() {
		return bottomTitle;
	}

	public void setBottomTitle(String bottomTitle) {
		this.bottomTitle = blankToNull(bottomTitle);
	}

	public String getBottomDescription() {
		return bottomDescription;
	}

	public void setBottomDescription(String bottomDescription) {
		this.bottomDescription = blankToNull(bottomDescription);
	}

	/** The switch is offered: switched on, and a row count to take the top or bottom rows from. */
	public boolean isOrderSwitchShown() {
		return isOrderSwitch() && getRowCount() != null && getRowCount() > 0;
	}

	/** The widget shows its bottom rows: the reader chose them on an offered switch. */
	public boolean isBottomShown() {
		return bottomShown && isOrderSwitchShown();
	}

	/** The reader's choice on the switch; the chart is built again from the other rows. */
	public void setBottomShown(boolean bottomShown) {
		if (this.bottomShown != bottomShown) {
			this.bottomShown = bottomShown;
			chart = null;
		}
	}

	/** The title shown: the bottom one while the bottom rows are shown, if there is one. */
	public String getShownTitle() {
		return isBottomShown() && getBottomTitle() != null ? getBottomTitle() : getTitle();
	}

	/** The description shown under the title: the bottom one while the bottom rows are shown, if there is one. */
	public String getShownDescription() {
		return isBottomShown() && getBottomDescription() != null ? getBottomDescription() : getDescription();
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text;
	}

	public Chart getChart(LayoutDetail<?> dataDetail) {
		if (chart == null && getDashboard() != null && getConnection() != null) {
			chart = new Chart(this, dataDetail);
			if (view != null) {
				initializeEntity(2);
			}
		}
		return chart;
	}

	public void setChart(Chart chart) {
		this.chart = chart;
	}

	public String getPosition() {
		return position;
	}

	public void setPosition(String position) {
		this.position = position;
	}

	public Integer getSortOrder() {
		return sortOrder != null ? sortOrder : 0;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	public String getStyleClass() {
		return styleClass;
	}

	public void setStyleClass(String styleClass) {
		this.styleClass = styleClass;
	}

	@Override
	public String getName() {
		return String.valueOf(getSortOrder());
	}

	public Boolean getSearchable() {
		return searchable;
	}

	public void setSearchable(Boolean searchable) {
		this.searchable = searchable;
	}

	public Boolean getSortable() {
		return sortable;
	}

	public void setSortable(Boolean sortable) {
		this.sortable = sortable;
	}

	public Boolean getDrillable() {
		return drillable != null ? drillable : true;
	}

	public void setDrillable(Boolean drillable) {
		this.drillable = drillable;
	}

	public ElementOperation getAggregateMode() {
		return aggregateMode;
	}

	public void setAggregateMode(ElementOperation aggregateMode) {
		this.aggregateMode = aggregateMode;
	}

	public SelectOneMenuListSelector<ElementOperation> getAggregateModeSelector() {
		if (aggregateModeSelector == null) {
			List<ElementOperation> selectionRoot = new ArrayList<ElementOperation>();
			selectionRoot.add(ElementOperation.SUM);
			selectionRoot.add(ElementOperation.AVG);
			selectionRoot.add(ElementOperation.STD);
			selectionRoot.add(ElementOperation.MAX);
			selectionRoot.add(ElementOperation.MIN);
			List<ElementOperation> selectionList = new ArrayList<ElementOperation>();
			selectionList.add(getAggregateMode());
			aggregateModeSelector = new SelectOneMenuListSelector<ElementOperation>(selectionList, selectionRoot);
			aggregateModeSelector.setSelectCallback(() -> onAggregateModeChange());
		}
		return aggregateModeSelector;
	}

	public void setAggregateModeSelector(SelectOneMenuListSelector<ElementOperation> aggregateModeSelector) {
		this.aggregateModeSelector = aggregateModeSelector;
	}

	public void onAggregateModeChange() {
		setAggregateMode(aggregateModeSelector.getSelection());
	}

	public ChartPosition getChartPosition() {
		if (chartPosition == null) {
			chartPosition = new ChartPosition(getPosition());
		}
		return chartPosition;
	}

	public void setChartPosition(ChartPosition chartPosition) {
		this.chartPosition = chartPosition;
	}

	public Integer getOlapSelectionMode() {
		return olapSelectionMode;
	}

	public void setOlapSelectionMode(Integer olapSelectionMode) {
		this.olapSelectionMode = olapSelectionMode;
	}

	public Integer getPreSelectedOlapRows() {
		if (preSelectedOlapRows == null) {
			preSelectedOlapRows = 0;
		}
		return Math.max(0, preSelectedOlapRows);
	}

	public void setPreSelectedOlapRows(Integer preSelectedOlapRows) {
		this.preSelectedOlapRows = preSelectedOlapRows;
	}

	public Integer getMaxSelectedOlapRows() {
		return maxSelectedOlapRows;
	}

	public void setMaxSelectedOlapRows(Integer maxSelectedOlapRows) {
		this.maxSelectedOlapRows = maxSelectedOlapRows;
	}

	public Integer getMinSelectedOlapRows() {
		return minSelectedOlapRows;
	}

	public void setMinSelectedOlapRows(Integer minSelectedOlapRows) {
		this.minSelectedOlapRows = minSelectedOlapRows;
	}

	public Boolean getEditable() {
		return editable == null ? false : editable;
	}

	public void setEditable(Boolean editable) {
		this.editable = editable;
	}

	public String getSelectionMode() {
		if (ChartViewType.SELECTION.equals(getChartViewType())) {
			switch (olapSelectionMode) {
			case 0:
				return "none";
			case 1:
				return "single";
			case 2:
				return "multiple";
			}
		}
		return "none";
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		Hibernate.initialize(this);
		switch (level) {
		case 2: {
			for (ManagedDimension d : getConnection().getDimensions()) {// init dimensions
				for (DimensionAccess da : d.getDimensionAccess()) {
					Hibernate.initialize(da.getElementFilters());
				}
				for (DynamicElement de : d.getDynamicElements()) {
					Hibernate.initialize(de.getElementFilters());
				}
				Hibernate.initialize(d.getSyntheticAttributes());
			}
			break;
		}
		case 1:
		case 0:
		default:
			break;
		}
	}

	public DashboardView getView() {
		return view;
	}

	public void setView(DashboardView view) {
		this.view = view;
	}

	public Integer getChartType() {
		return chartType;
	}

	public void setChartType(Integer chartType) {
		this.chartType = chartType;
	}

	public Boolean getSwapAxes() {
		if (swapAxes == null) {
			swapAxes = false;
		}
		return swapAxes;
	}

	public void setSwapAxes(Boolean swapAxes) {
		this.swapAxes = swapAxes;
	}

	public Boolean getSwapData() {
		if (swapData == null) {
			swapData = false;
		}
		return swapData;
	}

	public void setSwapData(Boolean swapData) {
		this.swapData = swapData;
	}

	public Boolean getMultiAxis() {
		if (multiAxis == null) {
			multiAxis = false;
		}
		return multiAxis;
	}

	public void setMultiAxis(Boolean multiAxis) {
		this.multiAxis = multiAxis;
	}

	public Boolean getFillAccumulatedLineArea() {
		if (fillAccumulatedLineArea == null) {
			fillAccumulatedLineArea = false;
		}
		return fillAccumulatedLineArea;
	}

	public void setFillAccumulatedLineArea(Boolean fillAccumulatedLineArea) {
		this.fillAccumulatedLineArea = fillAccumulatedLineArea;
	}

	public Boolean getAggregateValues() {
		if (aggregateValues == null) {
			aggregateValues = false;
		}
		return aggregateValues;
	}

	public void setAggregateValues(Boolean aggregateValues) {
		this.aggregateValues = aggregateValues;
	}

	public Integer getCompression() {
		if (compression == null) {
			compression = 0;
		}
		return Math.max(0, Math.min(compression, 100));
	}

	public Integer getColumnLevel() {
		if (columnLevel == null) {
			columnLevel = 0;
		}
		return Math.max(0, columnLevel);
	}

	public void setColumnLevel(Integer columnLevel) {
		this.columnLevel = columnLevel;
	}

	public Integer getRowLevel() {
		if (rowLevel == null) {
			rowLevel = 0;
		}
		return Math.max(0, rowLevel);
	}

	public void setRowLevel(Integer rowLevel) {
		this.rowLevel = rowLevel;
	}

	public Integer getCircularColumns() {
		if (circularColumns == null) {
			circularColumns = 3;
		}
		return Math.max(1, Math.min(circularColumns, 99));
	}

	public void setCircularColumns(Integer circularColumns) {
		this.circularColumns = circularColumns;
	}

	/**
	 * KPI widgets: the cards per line, 0 = all cards in one line. The circular columns ("items per line"), which
	 * only here may be 0.
	 */
	@Transient
	public Integer getKpiColumns() {
		return circularColumns == null ? 3 : Math.max(0, Math.min(circularColumns, 99));
	}

	public void setKpiColumns(Integer kpiColumns) {
		setCircularColumns(kpiColumns);
	}

	public void setCompression(Integer compression) {
		this.compression = compression;
	}

	public String getImportId() {
		return importId;
	}

	public void setImportId(String importId) {
		this.importId = importId;
	}

	@Transient
	public Dashboard getDashboard() {
		return getView() != null ? getView().getDashboard() : null;
	}

	@Transient
	public Connection getConnection() {
		return getView() != null ? getView().getConnection() : null;
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	@Override
	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	@Transient
	public Boolean getShowChartProperties() {
		return showChartProperties;
	}

	@Transient
	public void setShowChartProperties(Boolean showChartProperties) {
		this.showChartProperties = showChartProperties;
	}

	public Integer getMinWidthCol() {
		return minWidthCol;
	}

	public void setMinWidthCol(Integer minWidthCol) {
		this.minWidthCol = minWidthCol;
	}

	public Integer getMaxWidthCol() {
		return maxWidthCol;
	}

	public void setMaxWidthCol(Integer maxWidthCol) {
		this.maxWidthCol = maxWidthCol;
	}

	public Integer getHeight() {
		return height != null ? height : getChartPosition().getHeight(); // to be removed
	}

	public void setHeight(Integer height) {
		this.height = height;
	}

	public Integer getWidth() {
		return width != null ? width : getChartPosition().getWidth(); // to be removed
	}

	public void setWidth(Integer width) {
		this.width = width;
	}

	@Override
	public void setName(String name) {
		// Nothing to do
	}

	public Integer getFontSize() {
		return fontSize;
	}

	public void setFontSize(Integer fontSize) {
		this.fontSize = fontSize;
	}

	@Enumerated(EnumType.STRING)
	public ChartViewType getChartViewType() {
		return chartViewType != null ? chartViewType : ChartViewType.NORMAL;
	}

	public void setChartViewType(ChartViewType chartViewType) {
		this.chartViewType = chartViewType;
	}

	public SelectOneMenuListSelector<ChartViewType> getChartViewTypeSelector() {
		if (chartViewTypeSelector == null) {
			List<ChartViewType> selectionRoot = new ArrayList<ChartViewType>();
			selectionRoot.addAll(Arrays.asList(ChartViewType.values()));
			List<ChartViewType> selectionList = new ArrayList<ChartViewType>();
			selectionList.add(getChartViewType());
			chartViewTypeSelector = new SelectOneMenuListSelector<ChartViewType>(selectionList, selectionRoot);
			chartViewTypeSelector.setSelectCallback(() -> onChartViewTypeChange());
		}
		return chartViewTypeSelector;
	}

	public void setChartViewTypeSelector(SelectOneMenuListSelector<ChartViewType> chartViewTypeSelector) {
		this.chartViewTypeSelector = chartViewTypeSelector;
	}

	public void onChartViewTypeChange() {
		setChartViewType(chartViewTypeSelector.getSelection());
	}

	public String getPdfFetcherAttribute() {
		return pdfFetcherAttribute;
	}

	public void setPdfFetcherAttribute(String pdfFetcherAttribute) {
		this.pdfFetcherAttribute = pdfFetcherAttribute;
	}

	public String getPdfNameAttribute() {
		return pdfNameAttribute;
	}

	public void setPdfNameAttribute(String pdfNameAttribute) {
		this.pdfNameAttribute = pdfNameAttribute;
	}

	public Integer getShowLegend() {
		return showLegend != null ? showLegend : 4;
	}

	public void setShowLegend(Integer showLegend) {
		this.showLegend = showLegend;
	}

	public Integer getColumnCount() {
		return columnCount != null ? columnCount : 0;
	}

	public void setColumnCount(Integer columnCount) {
		this.columnCount = columnCount;
	}

	/**
	 * KPI widgets: whether the View's columns come in pairs, a value and its comparison (see {@link KpiCards}).
	 * Stored as column count 2, the column count's meaning for this widget type.
	 */
	@Transient
	public boolean isKpiComparison() {
		return getColumnCount() == 2;
	}

	public void setKpiComparison(boolean comparison) {
		setColumnCount(comparison ? 2 : 0);
	}

	public Integer getRowCount() {
		return rowCount != null ? rowCount : 0;
	}

	public void setRowCount(Integer rowCount) {
		this.rowCount = rowCount;
	}

	/** The widget is shown only if its View has at least this many data rows; 0 = always (see Chart.isBelowMinRows). */
	public Integer getMinRows() {
		return minRows != null ? minRows : 0;
	}

	public void setMinRows(Integer minRows) {
		this.minRows = minRows;
	}

	/** KPI widgets: a card with a value below zero is not shown. */
	public boolean isHideNegative() {
		return Boolean.TRUE.equals(hideNegative);
	}

	public void setHideNegative(boolean hideNegative) {
		this.hideNegative = hideNegative;
	}

	public String getPropertyWidth() {
		return "width:" + (getChartViewType() == ChartViewType.SELECTION ? "var(--viewWidth,100%)" : "auto");
	}

	public String getPanelStyle() {
		Integer effective = getEffectiveHeight();
		String height = effective != null && effective > 0 ? "--viewHeight:" + effective + "px;" : "";
		String width = getWidth() != null && getWidth() > 0 ? "--viewWidth:" + getWidth() + "px;" : "";
		return height + width;
	}

	public boolean isAutoHeight() {
		Integer effective = getEffectiveHeight();
		return effective == null || effective <= 0;
	}

	/**
	 * The first widget of this widget's building block (the widgets of one View, side by side): the leftmost one.
	 * This widget itself if it stands alone.
	 */
	public ChartViewSetting getLeader() {
		List<ChartViewSetting> block = view != null ? view.getCharts() : null;
		return block == null || block.isEmpty() || !block.contains(this) ? this : block.get(0);
	}

	/**
	 * A building block has one height: if its leftmost widget has a height, the widgets right of it take that one
	 * and their own setting rests (it is kept, and counts again when the leftmost widget's height is 0 or this
	 * widget becomes the leftmost). See resource/doc-internal/plans/dashboard-block-height.md.
	 */
	public boolean isHeightInherited() {
		ChartViewSetting leader = getLeader();
		return leader != this && leader.getHeight() != null && leader.getHeight() > 0;
	}

	/** The height the widget is drawn with: the block's (see {@link #isHeightInherited()}) or its own. */
	public Integer getEffectiveHeight() {
		return isHeightInherited() ? getLeader().getHeight() : getHeight();
	}

	/** The widget's block has one height for all its widgets: more than one widget, the leftmost with a height. */
	public boolean isBlockAligned() {
		ChartViewSetting leader = getLeader();
		return view != null && view.getCharts().size() > 1 && leader.getHeight() != null && leader.getHeight() > 0;
	}

	public ElementOperation getEffectiveAggregateMode() {
		return (olapSelectionMode == 2 && getAggregateMode() != null) ? getAggregateMode() : ElementOperation.LEAVES;
	}

}

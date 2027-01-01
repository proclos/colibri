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

package com.proclos.colibriweb.editors.olap;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.io.IOUtils;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.olap.Chart;
import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.RowSumMode;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.etl.AttributeFileFetcher;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.util.FileUtil;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.joc.IElement;

public class ChartDetail extends LayoutDetail<DashboardView> {

	private static final Logger log = LogManager.getLogger(ChartDetail.class);

	private String selectedFileFetcher;
	private byte[] selectedFileData;
	private Runnable dashboardViewerCallback;
	private String selectedFileName;
	private boolean editMode;

	/** A widget calculated for the portal group {@code portalRole} (see {@link LayoutDetail#getPortalRole()}). */
	public ChartDetail(DashboardView chartView, ColibriUser user, IPortalRole portalRole, DynamicElementCache dynCache, ViewLoadResult existingDimensions)
			throws RuntimeException {
		super(chartView, user, portalRole, dynCache, existingDimensions);
	}

	public ChartDetail() {
		super();
		setAutoCalc(true);
	}

	/** A dashboard widget's reads: the portal's when the user is in the portal (it shows dashboards with the same editor). */
	@Override
	protected OlapReadRegistry.Source getReadSource() {
		return getPortalRole() != null ? OlapReadRegistry.Source.PORTAL : OlapReadRegistry.Source.DASHBOARD;
	}

	@Override
	protected String getReadTarget() {
		return getView().getDashboard() != null ? getView().getDashboard().getName() + " / " + getView().getName() : getView().getName();
	}

	@Override
	protected Integer getMinColSize() {
		return getTableSetting() != null && getTableSetting().getMinWidthCol() != null ? getTableSetting().getMinWidthCol() : super.getMinColSize();
	}

	@Override
	protected Integer getMaxColSize() {
		return getTableSetting() != null && getTableSetting().getMaxWidthCol() != null ? getTableSetting().getMaxWidthCol() : super.getMaxColSize();
	}

	@Override
	protected Integer getFontSize() {
		return getTableSetting() != null && getTableSetting().getFontSize() != null ? getTableSetting().getFontSize() : super.getFontSize();
	}

	public List<ChartViewSetting> getSettings() {
		return getView() != null ? getView().getCharts() : new ArrayList<>();
	}

	/** A dashboard table selects one row when it lists PDFs or is a selection table set to single selection. */
	@Override
	public boolean isSingleRowSelection() {
		ChartViewSetting table = getTableSetting();
		return table != null && (ChartViewType.PDF.equals(table.getChartViewType())
				|| ChartViewType.SELECTION.equals(table.getChartViewType()) && Integer.valueOf(1).equals(table.getOlapSelectionMode()));
	}

	/** A dashboard's selection table set to multiple selection: a click toggles a row, without Ctrl (also on touch devices). */
	@Override
	public boolean isToggleRowSelection() {
		ChartViewSetting table = getTableSetting();
		return table != null && ChartViewType.SELECTION.equals(table.getChartViewType()) && Integer.valueOf(2).equals(table.getOlapSelectionMode());
	}

	@Override
	public boolean isSelectionTable() {
		ChartViewSetting table = getTableSetting();
		return table != null && ChartViewType.SELECTION.equals(table.getChartViewType()) && table.getOlapSelectionMode() != null
				&& table.getOlapSelectionMode() > 0;
	}

	/**
	 * A widget that is only a table (a table, a selection table, a PDF list - no chart or KPI cards on the same data) lays out
	 * its own maxRows, else the first {@value ViewDetail#DEFAULT_ROW_LIMIT} rows; all of them with a sum row or as soon as
	 * anything draws from its data. Sort, search, the sum row and the Excel export calculate every row ({@link LayoutDetail}).
	 */
	@Override
	protected int getRowLimit() {
		DashboardView view = getView();
		List<ChartViewSetting> settings = getSettings();
		if (view == null || settings == null || settings.isEmpty()
				|| settings.stream().anyMatch(s -> !Integer.valueOf(ChartType.TABLE.getIndex()).equals(s.getChartType()))
				|| (view.getAppendRowSum() != null && view.getAppendRowSum() != RowSumMode.NONE)) {
			return Integer.MAX_VALUE;
		}
		return view.getMaxRows() != null && view.getMaxRows() > 0 ? view.getMaxRows() : ViewDetail.DEFAULT_ROW_LIMIT;
	}

	/** Dashboards don't say that a table shows its first rows (no hint, no message); sort, search and export still use all rows. */
	@Override
	public boolean isRowsLimited() {
		return false;
	}

	public ChartViewSetting getTableSetting() {
		if (getSettings() != null && !getSettings().isEmpty()) {
			return getSettings().stream().filter(s -> s.getChartType().equals(ChartType.TABLE.getIndex())).findFirst().orElse(null);
		}
		return null;
	}

	public List<Chart> getCharts() {
		return getSettings().stream().map(cvs -> cvs.getChart(this)).toList();
	}

	@Override
	protected void sampleWidth(List<OlapDataRow> data) {
		if (getTableSetting() != null) {
			super.sampleWidth(data);
		}
	}

	public void resampleWidth() {
		if (getData() != null && !getData().isEmpty()) {
			sampleWidth(getData());
		}
	}

	public void saveToEntity() {
		super.saveToEntity();
	}

	protected void onCellClick(OlapDataRow row, int colIndex) {
		// to nothing. Disables drillthrough
	}

	@Override
	public DashboardView getEntity() {
		return getView();
	}

	@Override
	public void applyChanges() {
		saveToEntity();
	}

	@Override
	public void revertChanges() {
		// TODO no shadow implemented yet.
	}

	@Override
	public void saveChanges() {
		applyChanges();
	}

	@Override
	public DashboardView getPersistedEntity() {
		return getEntity();
	}

	public String getSelectedFileFetcher() {
		return selectedFileFetcher;
	}

	public void setSelectedFileFetcher(String selectedFileFetcher) {
		this.selectedFileFetcher = selectedFileFetcher;
		this.selectedFileData = null;
	}

	public List<String> getFirstRowDimensionAttributes() {
		if (getRows() == null || getRows().isEmpty() || getRows().get(0) == null) {
			return new ArrayList<>();
		}
		return new ArrayList<>(getRows().get(0).getAvailableAttributes());
	}

	public void updateSelectedFileFetcherFromRow(OlapDataRow selectedRow) {
		ChartViewSetting tableSetting = getTableSetting();
		if (selectedRow == null || tableSetting == null || !ChartViewType.PDF.equals(tableSetting.getChartViewType())) {
			return;
		}
		Integer rowCol = getFirstRowDimensionColumnIndex();
		if (rowCol == null) {
			setSelectedFileFetcher(null);
			return;
		}
		ElementInfo info = selectedRow.getElementInfo(rowCol);
		if (info == null || info.getElement() == null) {
			setSelectedFileFetcher(null);
			return;
		}
		String value = info.getElement().getName();

		String nameAttributeName = tableSetting.getPdfNameAttribute() != null ? tableSetting.getPdfNameAttribute() : "Name";
		Object nameValue = info.getElement().getAttributeValue(new Attribute(nameAttributeName, IElement.ElementType.ELEMENT_STRING));
		setSelectedFileName(nameValue != null ? String.valueOf(nameValue) : null);
		setSelectedFileFetcher(value);
	}

	private Integer getFirstRowDimensionColumnIndex() {
		if (getDataHeader() == null) {
			return null;
		}
		for (int i = 0; i < getDataHeader().size(); i++) {
			HeaderColumn column = getDataHeader().get(i);
			if (column != null && HeaderColumn.ColumnRole.ROW.equals(column.getRole())) {
				return i;
			}
		}
		return null;
	}

	public byte[] getSelectedPDF() {
		if (selectedFileData != null) {
			return selectedFileData;
		}
		if (selectedFileFetcher != null) {
			try {
				String reportName = getTableSetting().getPdfFetcherAttribute();
				if (reportName == null || reportName.isBlank()) {
					reportName = "ABR"; // fallback to first existing report.
				}
				AttributeFileFetcher fetcher = new AttributeFileFetcher(new Properties(), getUser());
				try (InputStream in = fetcher.fetch(selectedFileFetcher, reportName)) {
					selectedFileData = IOUtils.toByteArray(in);
					return selectedFileData;
				} catch (IOException e) {
					log.warn("ChartDetail.getSelectedPDF failed: " + Errors.describe(e), e);
				} finally {
					selectedFileFetcher = null;
				}
			} catch (ExportException e1) {
				log.warn("ChartDetail.getSelectedPDF failed: " + Errors.describe(e1), e1);
			}
		}
		return null;
	}

	public String getSelectedPDF64() {
		byte[] bytes = getSelectedPDF();
		if (bytes != null) {
			return Base64.encodeBase64String(bytes);
		}
		return null;
	}

	public String getPDFName(String defaultName) {
		return getSelectedFileName() != null ? FileUtil.getProperFileName(getSelectedFileName()) : defaultName;
	}

	public Runnable getDashboardViewerCallback() {
		return dashboardViewerCallback;
	}

	public void setDashboardViewerCallback(Runnable dashboardViewerCallback) {
		this.dashboardViewerCallback = dashboardViewerCallback;
	}

	@Override
	public boolean isSortable() {
		return editMode || (getTableSetting() != null && Boolean.TRUE.equals(getTableSetting().getSortable()));
	}

	@Override
	public boolean isSearchable() {
		return editMode || (getTableSetting() != null && Boolean.TRUE.equals(getTableSetting().getSearchable()));
	}

	@Override
	public boolean isDrillable() {
		return editMode || (getTableSetting() != null && Boolean.TRUE.equals(getTableSetting().getDrillable()));
	}

	public boolean isMaster() {
		return getSettings().stream().anyMatch(s -> ChartViewType.SELECTION.equals(s.getChartViewType()));
	}

	@Override
	public boolean isEmbedded() {
		return true;
	}

	public String getSelectedFileName() {
		return selectedFileName != null ? FileUtil.getProperFileName(selectedFileName) : null;
	}

	public void setSelectedFileName(String selectedFileName) {
		this.selectedFileName = selectedFileName;
	}

	public boolean isEditMode() {
		return editMode;
	}

	public void setEditMode(boolean editMode) {
		this.editMode = editMode;
	}

	public boolean isLeaf(ElementInfo info) {
		return !isDrillable() || super.isLeaf(info);
	}

}

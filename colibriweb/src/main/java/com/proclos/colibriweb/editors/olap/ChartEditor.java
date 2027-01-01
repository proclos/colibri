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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import org.primefaces.PrimeFaces;
import org.primefaces.event.SelectEvent;
import org.primefaces.event.ToggleSelectEvent;
import org.primefaces.event.UnselectEvent;

import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.entity.olap.Chart;
import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.rules.DashboardRules;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.olap.LazyOlapViewModel;
import com.proclos.colibriweb.olap.OlapDataRow;

import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.Dependent;
import jakarta.faces.context.FacesContext;

@Dependent
public class ChartEditor extends LayoutEditor<DashboardView> {

    private ChartDetail chartDetail = null;
    private Consumer<ChartEditor> closeCallback;
    private Function<DashboardView, ChartDetail> detailProvider;

    private boolean embedded = true;
    private Consumer<ChartEditor> selectionChangedCallback;

    private IPortalRole portalRole;

    // ---------------------------------------------------------------
    public ChartEditor() {
    }

    @Override
    public ChartDetail getViewDetail() {
        if (chartDetail == null) {
            try {
                if (detailProvider != null) {
                    chartDetail = detailProvider.apply(getView());
                } else {
                    chartDetail = new ChartDetail(getView(), getCurrentUser(), portalRole, getView().getConnection().getDynamicElementCache(), null);
                }
                chartDetail.setCalcCallback(() -> calcDone());
            } catch (Exception e) {
                log.error("Failed to open Chart: " + e.getMessage(), e);
                // this.addErrorMessage("Failed to open Chart "+getChart().getName()+":
                // "+Errors.describe(e));
                chartDetail = new ChartDetail();
            }
        }
        return chartDetail;
    }

    // ---------------------------------------------------------------
    public void setViewDetail(ChartDetail chartDetail) {
        this.chartDetail = chartDetail;
    }

    public void calcDone() {
        if (dataModel != null) {
            dataModel.afterRecalculation();
        }
        // (re-)calc graphic data
        getView().getCharts().forEach(cvs -> cvs.getChart(chartDetail).setPrimeChartConfig(null));
    }

    @Override
    protected DashboardView provideShallowCopy() {
        return getInstance().shallowCopyOf(new DashboardView());
    }

    @Override
    public Class<DashboardView> getEntityClass() {
        return DashboardView.class;
    }

    public Chart getCurrentChart() {
        if (getView() == null || getView().getCharts() == null || getView().getCharts().isEmpty()) {
            return null;
        }
        ChartViewSetting setting = getView().getCharts().get(0);
        return setting.getChart(getViewDetail());
    }

    public Chart getChart(ChartViewSetting setting) {
        if (setting == null) {
            return null;
        }
        return setting.getChart(getViewDetail());
    }

    public Chart chart(ChartViewSetting setting) {
        return getChart(setting);
    }

    /** A Chart.js chart (not the table, KPI cards or the event list). */
    public boolean isChartMode(ChartViewSetting setting) {
        Chart chart = getChart(setting);
        return chart != null && chart.isChartJs();
    }

    public boolean isEventListMode(ChartViewSetting setting) {
        return setting != null && ChartType.EVENT_LIST.getIndex().equals(setting.getChartType());
    }

    public boolean isRankingMode(ChartViewSetting setting) {
        return setting != null && ChartType.RANKING.getIndex().equals(setting.getChartType());
    }

    /** Widgets rendered from the View's data table (a TABLE widget): not a chart, KPI cards, an event list or a ranking. */
    public boolean isTableMode(ChartViewSetting setting) {
        return !isChartMode(setting) && !isKpiMode(setting) && !isEventListMode(setting) && !isRankingMode(setting);
    }

    public boolean isKpiMode(ChartViewSetting setting) {
        return setting != null && ChartType.KPI.getIndex().equals(setting.getChartType());
    }

    public boolean isPdfMode(ChartViewSetting setting) {
        return setting != null && setting.getChartType() != null && setting.getChartType().equals(ChartType.TABLE.getIndex())
                && ChartViewType.PDF.equals(setting.getChartViewType());
    }

    public boolean isSelectionMode(ChartViewSetting setting) {
        return setting != null && setting.getChartType() != null && setting.getChartType().equals(ChartType.TABLE.getIndex())
                && ChartViewType.SELECTION.equals(setting.getChartViewType());
    }

    public List<ChartViewSetting> getSelectionSettings() {
        List<ChartViewSetting> result = new ArrayList<>();
        if (getView() == null || getView().getCharts() == null) {
            return result;
        }
        for (ChartViewSetting setting : getView().getCharts()) {
            if (isSelectionMode(setting)) {
                result.add(setting);
            }
        }
        return result;
    }

    public boolean hasSelectionSettings() {
        return !getSelectionSettings().isEmpty();
    }

    public String getChartTitle(ChartViewSetting setting, int index) {
        String title = setting.getShownTitle();
        if (title != null) {
            return title;
        }
        return setting.getView().getCharts().size() > 1 ? "Chart " + (index + 1) : "";
    }

    public String chartTitle(ChartViewSetting setting, Integer index) {
        return getChartTitle(setting, index == null ? 0 : index.intValue());
    }

    public boolean canUseTableChart(ChartViewSetting setting) {
        return DashboardRules.canBeTable(setting);
    }

    /** The type menu offers {@code index}: a selectable type ({@link ChartType#isSelectable()}), or the widget's own. */
    public boolean isTypeOffered(ChartViewSetting setting, Integer index) {
        ChartType type = ChartType.ofIndex(index);
        return type != null && (type.isSelectable() || (setting != null && index.equals(setting.getChartType())));
    }

    public void onChartTypeChanged(ChartViewSetting setting) {
        if (setting == null) {
            return;
        }
        DashboardRules.chartTypeChanged(setting);
    }

    public boolean canUsePdfViewType(ChartViewSetting setting) {
        return DashboardRules.canBeSingle(setting);
    }

    public void onChartViewTypeChanged(ChartViewSetting setting) {
        if (setting == null) {
            return;
        }
        setting.onChartViewTypeChange();
        DashboardRules.widgetTypeChanged(setting);
        if (!ChartViewType.PDF.equals(setting.getChartViewType()) && getViewDetail() != null) {
            getViewDetail().setSelectedFileFetcher(null);
        }
        applyPreselectRows();
    }

    public void onPreselectChanged(ChartViewSetting setting) {
        applyPreselectRows();
    }

    public void applyPreselectRows() {
        List<OlapDataRow> current = getDataModel().getSelectedRows();
        if (current != null && !current.isEmpty()) {
            return;
        }
        List<OlapDataRow> selectedRows = defaultSelectionRows();
        if (selectedRows.isEmpty()) {
            return;
        }
        getDataModel().setSelectedRows(selectedRows);
        if (selectionChangedCallback != null) {
            selectionChangedCallback.accept(this);
        }
    }

    /**
     * After a dashboard filter changed this selection table's rows: the selection stays where its rows are still shown (any
     * row, not only the first); selected elements the filter took out go, and with none left the widget's default selection
     * (its first rows) applies. A changed selection goes through the selection callback like a click. Returns whether it changed.
     */
    public boolean reselectAfterFilterChange() {
        if (getViewDetail() == null || !isSelectionMode(getViewDetail().getTableSetting())) {
            return false;
        }
        LazyOlapViewModel model = getDataModel();
        boolean changed = model.dropMissingSelectedElements();
        if (model.getSelectedElementKeys().isEmpty()) {
            List<OlapDataRow> defaults = defaultSelectionRows();
            if (!defaults.isEmpty()) {
                model.setSelectedRows(defaults);
                changed = true;
            }
        }
        if (changed && selectionChangedCallback != null) {
            selectionChangedCallback.accept(this);
        }
        return changed;
    }

    /** The widget's default selection: its first rows, as many as preselected (one for single selection); none without preselection. */
    private List<OlapDataRow> defaultSelectionRows() {
        List<OlapDataRow> selectedRows = new ArrayList<>();
        ChartViewSetting tableSetting = getViewDetail().getTableSetting();
        if (!isSelectionMode(tableSetting)) {
            return selectedRows;
        }
        Integer selectionMode = tableSetting.getOlapSelectionMode();
        Integer preselect = tableSetting.getPreSelectedOlapRows();
        if (selectionMode == null || selectionMode.intValue() == 0 || preselect == null || preselect.intValue() <= 0) {
            return selectedRows;
        }
        List<OlapDataRow> allRows = getViewDetail().getOlapData();
        if (allRows == null || allRows.isEmpty()) {
            return selectedRows;
        }
        int startRow = Math.max(0, getViewDetail().getColumns().size());
        int maxRows = selectionMode.intValue() == 1 ? 1 : preselect.intValue();
        for (int i = startRow; i < allRows.size() && selectedRows.size() < maxRows; i++) {
            OlapDataRow row = allRows.get(i);
            if (row != null) {
                selectedRows.add(row);
            }
        }
        return selectedRows;
    }

    /**
     * A multiple-selection table whose selection isn't its default one: its header offers to reset it
     * ({@link #resetSelection()}), with the number of selected elements ({@link #getSelectedCount()}).
     */
    public boolean isSelectionResettable() {
        if (getViewDetail() == null || !getViewDetail().isToggleRowSelection() || dataModel == null) {
            return false;
        }
        Set<String> selected = dataModel.getSelectedElementKeys();
        Set<String> defaults = new HashSet<>();
        for (OlapDataRow row : defaultSelectionRows()) {
            LazyOlapViewModel.SelectedElement element = dataModel.selectedElement(row);
            if (element != null) {
                defaults.add(element.key());
            }
        }
        return !selected.equals(defaults);
    }

    public int getSelectedCount() {
        return dataModel != null ? dataModel.getSelectedElementKeys().size() : 0;
    }

    /** Back to the widget's default selection (its preselected rows, or none). */
    public void resetSelection() {
        if (dataModel == null) {
            return;
        }
        dataModel.clearSelection();
        applyPreselectRows();
        if (dataModel.getSelectedElementKeys().isEmpty() && selectionChangedCallback != null) {
            selectionChangedCallback.accept(this); // no default selection: the dashboard drops its selection filter
        }
    }

    /** Ctrl/Cmd-click on a row of a multiple-selection table (request parameter {@code rk}, the row key): only that row is selected. */
    public void selectOnlyRow() {
        String rowKey = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("rk");
        OlapDataRow row = dataModel != null && rowKey != null ? dataModel.getRowData(rowKey) : null;
        if (row == null) {
            return;
        }
        dataModel.selectOnly(row);
        if (selectionChangedCallback != null) {
            selectionChangedCallback.accept(this);
        }
    }

    public List<String> getPdfAttributeOptions() {
        if (getViewDetail() == null) {
            return new ArrayList<>();
        }
        return getViewDetail().getFirstRowDimensionAttributes();
    }

    public void onPdfFetcherAttributeChanged(ChartViewSetting setting) {
        if (setting == null || getViewDetail() == null) {
            return;
        }
        getViewDetail().updateSelectedFileFetcherFromRow(dataModel != null ? dataModel.getSelectedRow() : null);
    }

    @Override
    public void onRowSelect(SelectEvent<OlapDataRow> event) {
        if (getViewDetail() != null && getViewDetail().getTableSetting() != null && getViewDetail().getTableSetting().getChartViewType() != null) {
            switch (getViewDetail().getTableSetting().getChartViewType()) {
            case PDF:
                getViewDetail().updateSelectedFileFetcherFromRow(event.getObject());
                PrimeFaces.current().ajax().update("analyticsPanel");
                break;
            case SELECTION:
                limitSelection(event);
                if (selectionChangedCallback != null) {
                    selectionChangedCallback.accept(this);
                }
                break;
            default:
                break;
            }
        }
    }

    /**
     * A multiple-selection widget: the row just selected drops the selected elements above and below it, then the
     * widget's maximum (0 = none) drops the earliest selected, hidden ones included; the table is redrawn to show it.
     */
    private void limitSelection(SelectEvent<OlapDataRow> event) {
        ChartViewSetting setting = getViewDetail().getTableSetting();
        if (dataModel == null || !Integer.valueOf(2).equals(setting.getOlapSelectionMode())) {
            return;
        }
        boolean changed = dataModel.dropRelatives(event.getObject());
        Integer max = setting.getMaxSelectedOlapRows();
        changed |= max != null && dataModel.limitSelectedElements(max);
        if (changed) {
            PrimeFaces.current().ajax().update(event.getComponent().getClientId());
        }
    }

    @Override
    public void onRowUnselect(UnselectEvent<OlapDataRow> event) {
        if (getViewDetail() != null) {
            switch (getViewDetail().getTableSetting().getChartViewType()) {
            case SELECTION:
                if (selectionChangedCallback != null) {
                    selectionChangedCallback.accept(this);
                }
                break;
            default:
                break;
            }
        }
    }

    @Override
    public void onToggleSelect(ToggleSelectEvent event) {
        if (getViewDetail() != null) {
            switch (getViewDetail().getTableSetting().getChartViewType()) {
            case SELECTION:
                if (selectionChangedCallback != null) {
                    selectionChangedCallback.accept(this);
                }
                break;
            default:
                break;
            }
        }
    }

    public void resampleWidth() {
        if (getViewDetail() != null) {
            getViewDetail().resampleWidth();
        }
    }

    public boolean isCurrentChartMode() {
        Chart chart = getCurrentChart();
        return chart != null && chart.getChartType() != null && chart.getChartType() >= 0;
    }

    public String getTreeComponentId() {
        return hasSelectionSettings() ? "selectionChartPanels" : "chartPanels";
    }

    public Consumer<ChartEditor> getCloseCallback() {
        return closeCallback;
    }

    public void setCloseCallback(Consumer<ChartEditor> closeCallback) {
        this.closeCallback = closeCallback;
    }

    @Override
    public void close() {
        if (closeCallback != null) {
            closeCallback.accept(this);
        } else {
            super.close();
        }
    }

    @Override
    public boolean isEmbedded() {
        return embedded;
    }

    public void setEmbedded(boolean embedded) {
        this.embedded = embedded;
        if (!embedded) {
            if (chartDetail != null) {
                chartDetail.getDynamicDimensions().forEach(dd -> dd.removeOverlayForrest());
                chartDetail.checkAutoCalc();
            }
        } else {
            if (detailProvider != null) { // reload from provider with updated common filters.
                chartDetail = detailProvider.apply(getView());
                chartDetail.checkAutoCalc();
            }
        }
        if (chartDetail != null) {
            chartDetail.setEditMode(!embedded);
        }
    }

    /** Its dashboard is checked instead, once for all its Views. */
    @Override
    protected boolean unchangedElsewhere() {
        return true;
    }

    @Override
    public void saveChanges() {
        super.saveChanges();
        getInstance().preparePersist(getEntityManager(), false);
    }

    public Function<DashboardView, ChartDetail> getDetailProvider() {
        return detailProvider;
    }

    public void setDetailProvider(Function<DashboardView, ChartDetail> detailProvider) {
        this.detailProvider = detailProvider;
    }

    public Consumer<ChartEditor> getSelectionChangedCallback() {
        return selectionChangedCallback;
    }

    public void setSelectionChangedCallback(Consumer<ChartEditor> selectionChangedCallback) {
        this.selectionChangedCallback = selectionChangedCallback;
    }

    @Override
    protected void updateUIViewTable() {
        if (!isEmbedded()) {
            super.updateUIViewTable();
        }
    }

    /** The portal group of the dashboard editor this widget belongs to (null outside the portal). */
    public void setPortalRole(IPortalRole portalRole) {
        this.portalRole = portalRole;
    }

    protected void postSelectSecurityCheck(DashboardView instance) throws UnauthorizedException {
        if (portalRole != null) {
            // allow portal management users group impersonation of dashboards
            if (security.hasGroupAccess(portalRole, instance.getDashboard())) {
                return;
            }
        }
        super.postSelectSecurityCheck(instance);
    }

}

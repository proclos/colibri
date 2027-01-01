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

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.PanelManager;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.rules.DashboardRules;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.Dashboard.PortalVisibility;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DashboardView.DashboardViewType;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.StakeholderType;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.ModuleList;
import com.proclos.colibriweb.modules.TableUtil;
import com.proclos.colibriweb.olap.PortalGroupResolver;
import com.proclos.colibriweb.modules.olap.ExcelDashboardHelper;
import com.proclos.colibriweb.modules.olap.ViewModule;
import com.proclos.colibriweb.modules.olap.ViewModule.ViewList;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.LazyOlapViewModel;
import com.proclos.colibriweb.entity.olap.UserSetting;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.OlapSession;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.Downloads;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.OlapException;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.AjaxBehaviorEvent;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class DashboardEditor extends AbstractViewEditor<DashboardView, Dashboard> {

	@Inject
	SyncUtil syncUtil;

	public static final String PAGE_SINGLE = "singlePage";
	public static final String PAGE_DOUBLE = "doublePage";
	public static final String FILTER_NAME = "[Master Selection]";

	private static final Logger log = LogManager.getLogger(DashboardEditor.class);

	@Inject
	protected Instance<ChartEditor> chartEditorProvider;

	@Inject
	protected ViewModule viewModule;

	private CommonFilterDetail commonFilterViewDetail = null;

	private CreateDashboardEditor createDashboardEditor = null;

	private Map<DashboardView, ChartEditor> chartEditorMap = null;

	private SelectOneMenuListSelector<String> portalPageSelector = null;
	private SelectOneMenuListSelector<String> audienceSelector = null;

	private Map<DashboardView, ChartDetail> detailMap = null;
	private Future<Map<DashboardView, Future<ChartDetail>>> precalculatedDetails;

	private DynamicElementCache dynCache;
	private boolean commonFilterEnabled = true;

	private Boolean showMasterSelection = true;

	private boolean showInactive = true;

	private boolean presentationMode = false;

	/** Set by the portal: its dashboards are calculated only for a portal group, see {@link #requirePortalRole()}. */
	private boolean portalMode = false;

	/**
	 * In the portal: the group of the browser tab this editor belongs to, which every calculation of it uses (security audit F4):
	 * a session may have tabs on different groups, and the widgets are calculated on worker threads after the request.
	 */
	private IPortalRole portalRole;

	/** In the portal: the dynamic elements as restricted for {@link #portalRole}, not shared with other tabs of the session. */
	private DynamicElementCache portalDynCache;

	/** Prefix of the user settings that hold remembered filters, see {@link #filterSettingKey}. */
	static final String FILTER_SETTING_PREFIX = "Dashboard-Filter-";
	// the session's user settings, taken on the request thread: the filter view may be loaded on another one
	private Map<String, UserSetting> rememberedSettings;

	// -------------------------------------------------------------------------
	private ModuleConfig config;

	private PanelHelper analyticsPanel;

	private PanelManager panelManager;
	private PanelManager rightPanelManager;

	private List<ChartEditor> chartRoot;
	private List<ChartEditor> selectionChartRoot;
	/** getDetailMap() makes the selection widgets' preselections: no recalculation per preselection. */
	private transient boolean loadingSelections;
	private ChartEditor selectedChartEditor;

	private ViewList viewList;
	private boolean showViewSelector = false;
	private ViewSettingsEditor viewSettingsEditor;

	// ---------------------------------------------------------------
	public DashboardEditor() {
	}
	// ---------------------------------------------------------------

	public void initialize(ModuleConfig config) {
		super.initialize(config);
	}

	@Override
	public void initEditor() {
		super.initEditor();
		setConnection(getInstance().getConnection());
		dynCache = portalMode ? getPortalDynCache() : getConnection().getDynamicElementCache();
		setShadowEntity(getInstance().shallowCopyOf(new Dashboard()));
		getShadowEntity().getViews().sort(Comparator.comparingInt(DashboardView::getSortOrder));
		setCreateDashboardEditor(new CreateDashboardEditor(getInstance()));
		panelManager = new PanelManager();
		panelManager.addPanel(getSettingsEditor());
		panelManager.addPanel(getDimensionPanel());
		getSettingsEditor().setCloseCallback(() -> panelManager.onClosePanel(getSettingsEditor()));
		getSettingsEditor().setOpenCallback(() -> panelManager.onOpenPanel(getSettingsEditor()));
		getDimensionPanel().setCloseCallback(() -> panelManager.onClosePanel(getDimensionPanel()));
		getDimensionPanel().setOpenCallback(() -> panelManager.onOpenPanel(getDimensionPanel()));
		rightPanelManager = new PanelManager();
		rightPanelManager.addPanel(getAttributePanel());
		rightPanelManager.addPanel(getDynamicPanel());
		rightPanelManager.addPanel(getAnalyticsPanel());
		rightPanelManager.setDefaultPanel(getAnalyticsPanel());
		getAttributePanel().setOpenCallback(() -> rightPanelManager.onOpenPanel(getAttributePanel()));
		getAttributePanel().setCloseCallback(() -> {
			rightPanelManager.onClosePanel(getAttributePanel());
			getSelectedSyntheticAttribute().clear();
		});
		getDynamicPanel().setOpenCallback(() -> rightPanelManager.onOpenPanel(getDynamicPanel()));
		getDynamicPanel().setCloseCallback(() -> {
			getSelectedDynamicElement().clear();
			rightPanelManager.onClosePanel(getDynamicPanel());
		});
		selectedDimension.setApplyCallback(() -> setUnsavedChanges(true));
		selectedDimension.setAttributeCallback((ManagedAttribute ma) -> openAttribute(ma));
		selectedDimension.setElementCallback((DynamicElement de) -> editDynamicElement(de));
		selectedDynamicElement.setApplyCallback((DynamicElement e, ITreeManager tree, boolean created) -> dynamicElementChanged(e, tree, created));
		selectedDimension.getDynamicElementList().setDeactivateCallback((DynamicElement de) -> dynamicElementDeleted(de));
		selectedDimension.getDynamicElementList().setActivateCallback((DynamicElement de) -> dynamicElementChanged(de, provideTree(de), de.isNew()));
		selectedDimension.getDynamicElementList().setDeleteCallback((DynamicElement de) -> checkClose(selectedDynamicElement, de));
		selectedDimension.getDynamicElementList().setView(getPersistedView());
		selectedDimension.getAttributeList().setDeactivateCallback((ManagedAttribute a) -> managedAttributeDeleted(a));
		selectedDimension.getAttributeList().setActivateCallback((ManagedAttribute a) -> managedAttributeChanged(a));
		selectedDimension.getAttributeList().setDeleteCallback((ManagedAttribute a) -> checkClose(selectedSyntheticAttribute, a));
		getCommonFilterViewDetail().getView().getComponentXML(); // init filter
		for (DashboardView v : getDashboard().getViews()) { // init editors for existing views
			if (!DashboardViewType.FILTER.equals(v.getViewType())) {
				getChartEditor(v);
			}
		}
		getGroupList().setModuleSelection(getEntity().getViewerGroups());
	}

	@Override
	public String getOlapDatabaseName() {
		return getEntity().getConnection().getDatabaseName();
	}

	@Override
	protected ColumnRole remapFilterRole(DimensionConfig dc, ColumnRole role) {
		return role; // pass as is
	}

	@Override
	protected void ensureDimensionPlaceholders(List<DimensionConfig> dimensionConfig) {
		if (dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.FILTER).findFirst().isEmpty()
				&& dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.UNUSED).count() > 0) {
			dimensionConfig.add(new DimensionConfig(null, ColumnRole.FILTER));
		}
		if (dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.UNUSED).findFirst().isEmpty()
				&& dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.FILTER).count() > 0) {
			dimensionConfig.add(new DimensionConfig(null, ColumnRole.UNUSED));
		}
	}

	/**
	 * Where a dimension stands after a table's row selection has set its filter: in the filter row. Not in presentation
	 * mode (the portal pages) if the dashboard doesn't offer the dimension as a filter: the selection is made in the
	 * table, and a box that only says "[Master Selection]" would appear with the first click.
	 */
	private ColumnRole selectionRole(DynamicDimension dimension) {
		if (!presentationMode) {
			return ColumnRole.FILTER;
		}
		return getDimensionConfig().stream().filter(d -> d.getDimension() != null && d.getDimension().getId().equals(dimension.getId()))
				.map(DimensionConfig::getRole).findFirst().orElse(ColumnRole.FILTER);
	}

	protected void replaceDimensionConfig(DimensionConfig newConfig) {
		List<DimensionConfig> configs = getDimensionConfig();
		Optional<Integer> index = configs.stream().filter(d -> d.getDimension() != null && d.getDimension().getId().equals(newConfig.getDimension().getId()))
				.map(d -> configs.indexOf(d)).findFirst();
		if (index.isPresent()) {
			configs.set(index.get(), newConfig);
		}
	}

	@Override
	public synchronized List<DimensionConfig> getDimensionConfig() {
		if (dimensionConfig == null) {
			dimensionConfig = new ArrayList<>();
			for (DynamicDimension dw : new ArrayList<>(getViewDetail().getFilters())) {
				dimensionConfig.add(new DimensionConfig(dw, ColumnRole.FILTER));
			}
			for (DynamicDimension dw : new ArrayList<>(getViewDetail().getUnused())) {
				dimensionConfig.add(new DimensionConfig(dw, ColumnRole.UNUSED));
			}
			ensureDimensionPlaceholders(dimensionConfig);
		}
		return dimensionConfig;
	}

	protected void updateSortOrder(List<DashboardView> views) {
		DashboardRules.numberViews(getPersistedEntity().getId(), views);
	}
	// -------------------------------------------------------------------------

	public void deleteChartSetting(ChartViewSetting cvs) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		if (cvs == null || cvs.getView() == null) {
			return;
		}
		if (DashboardRules.removalProblem(cvs, getChartViews().stream().map(v -> getChartEditor(v).getView()).toList()) != null) {
			return; // the last selection widget stays while other widgets depend on it
		}
		DashboardView chartView = cvs.getView();
		cvs.getView().getCharts().remove(cvs); // chart editor internal view

		normalizeChartSettingOrder(chartView);
		invalidateChartRoots();
		if (chartView.getCharts().isEmpty()) {
			getDetailMap().remove(chartView);
			updateSortOrder(getChartViews());
			updateUIViewTable();
		}

		info("Chart removed");
		setUnsavedChanges(true);
	}

	public void addChartSetting(DashboardView chartView, ChartViewSetting source) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		if (chartView == null) {
			return;
		}
		if (!canAddChartSetting(chartView)) {
			return;
		}

		ChartViewSetting setting = source != null ? source.copyOf(new ChartViewSetting()) : buildChartViewSetting(idGenerator);
		setting.setId(idGenerator.decrementAndGet());
		setting.setShowChartProperties(true);
		DashboardRules.addWidget(chartView, setting);

		ChartDetail detail = getDetailMap().get(chartView);
		if (detail != null) {
			detail.getSettings().forEach(s -> s.setChart(null));
		}

		invalidateChartRoots();
		updateUIViewTable();
		setUnsavedChanges(true);
	}

	public boolean canAddChartSetting(DashboardView chartView) {
		return DashboardRules.canAddWidget(chartView);
	}

	public void moveChartSettingLeft(DashboardView chartView, ChartViewSetting setting) {
		moveChartSetting(chartView, setting, -1);
	}

	public void moveChartSettingRight(DashboardView chartView, ChartViewSetting setting) {
		moveChartSetting(chartView, setting, 1);
	}

	private void moveChartSetting(DashboardView chartView, ChartViewSetting setting, int direction) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		if (chartView == null || setting == null || chartView.getCharts() == null || chartView.getCharts().size() < 2) {
			return;
		}

		int sourceIndex = chartView.getCharts().indexOf(setting);
		if (sourceIndex < 0) {
			return;
		}

		int targetIndex = sourceIndex + direction;
		if (targetIndex < 0 || targetIndex >= chartView.getCharts().size()) {
			return;
		}

		Collections.swap(chartView.getCharts(), sourceIndex, targetIndex);
		normalizeChartSettingOrder(chartView);

		ChartDetail detail = getDetailMap().get(chartView);
		if (detail != null) {
			detail.getSettings().forEach(s -> s.setChart(null));
		}

		invalidateChartRoots();
		updateUIViewTable();
		setUnsavedChanges(true);
	}

	private void normalizeChartSettingOrder(DashboardView chartView) {
		DashboardRules.numberWidgets(chartView);
	}
	// -------------------------------------------------------------------------

	// -------------------------------------------------------------------------
	// public Boolean isChart(ChartViewSetting cvs)
	// -------------------------------------------------------------------------
	// returns true, if the embedded Chart is not a table,
	// called to determine to render a chart or table
	// -------------------------------------------------------------------------
	public Boolean isChart(ChartViewSetting cvs) {

		// --- skip uninitialized ------
		if (cvs == null) {
			return false;
		}

		if (cvs != null && cvs.getChartType() != null && cvs.getChartType() >= 0) {
			return true;
		}
		return false;
	}

	public void onChartPanelDrop() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		Map<String, String> params = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap();
		String sourceIdRaw = params.get("sourceViewId");
		String targetIdRaw = params.get("targetViewId");
		String dropPosition = params.get("dropPosition");
		if (sourceIdRaw == null || targetIdRaw == null || sourceIdRaw.isBlank() || targetIdRaw.isBlank()) {
			return;
		}

		long sourceId;
		long targetId;
		try {
			sourceId = Long.parseLong(sourceIdRaw.trim());
			targetId = Long.parseLong(targetIdRaw.trim());
		} catch (NumberFormatException e) {
			return;
		}

		if (sourceId == targetId) {
			return;
		}

		int sourceIndex = -1;
		int targetIndex = -1;
		List<DashboardView> currentViews = getChartViews();
		for (int i = 0; i < currentViews.size(); i++) {
			DashboardView view = currentViews.get(i);
			if (view.getId() != null) {
				if (view.getId().longValue() == sourceId) {
					sourceIndex = i;
				}
				if (view.getId().longValue() == targetId) {
					targetIndex = i;
				}
			}
		}

		if (sourceIndex < 0 || targetIndex < 0) {
			return;
		}

		DashboardView sourceView = currentViews.remove(sourceIndex);
		if (sourceIndex < targetIndex) {
			targetIndex--;
		}

		int insertIndex = targetIndex;
		if ("below".equalsIgnoreCase(dropPosition)) {
			insertIndex = targetIndex + 1;
		}
		insertIndex = Math.max(0, Math.min(insertIndex, currentViews.size()));
		currentViews.add(insertIndex, sourceView);

		updateSortOrder(currentViews);
		invalidateChartRoots();
		setUnsavedChanges(true);
		updateUISettingsPanel();
		updateUIViewTable();
	}

	private ChartDetail calculateSingleChart(DashboardView chartView) {
		return calculateSingleChart(chartView, false);
	}

	/** @param detailCalc whether to calculate the widget's data now (again), as after a filter change */
	private ChartDetail calculateSingleChart(DashboardView chartView, boolean detailCalc) {
		requirePortalRole();
		try {
			AsyncDashboardLoader loader = new AsyncDashboardLoader(ignoredSelections());
			DynamicElementCache cache = dynCache != null ? dynCache : OlapSession.instance().getDynamicElementCache();
			ChartDetail vd = loader.prepareDetail(chartView, getDetailMap(), getCurrentUser(), calculationRole(), cache, getCommonFilterViewDetail(), detailCalc);
			if (vd != null) {
				getDetailMap().put(chartView, vd);
			} else {
				getDetailMap().remove(chartView);
			}
			return vd;
		} catch (Exception e) {
			log.error(e);
			error("Failed to clone Chart", e);
			return null;
		}
	}

	// -------------------------------------------------------------------------

	public Dashboard getDashboard() {
		return getShadowEntity();
	}

	@Override
	public PanelHelper getSettingsEditor() {
		PanelHelper settings = super.getSettingsEditor();
		settings.setCloseCallback(() -> setCreateDashboardEditor(null));
		return settings;
	}

	public PanelHelper getAnalyticsPanel() {
		if (analyticsPanel == null) {
			analyticsPanel = new PanelHelper(true, null, "analyticsPanel", "analyticsPanel");
		}
		return analyticsPanel;
	}

	@Override
	public boolean isShowSettingsPanel() {
		return Security.instance().hasManagePermission();
	}

	// -------------------------------------------------------------------------
	// public void applyChanges()
	// -------------------------------------------------------------------------
	// used for saving the edited view
	// -------------------------------------------------------------------------
	@Override
	public void applyChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		super.applyChanges();
		getEntity().getViewerGroups().clear();
		getEntity().getViewerGroups().addAll(HibernateUtil.getManagedReference(getEntityManager(), getGroupList().getModuleSelection()));
		if (getSelectedDimension().isManaged()) { // common filter settings
			applyDimensionEditor();
		}
		getCommonFilterViewDetail().saveToEntity();
		getEntity().copyOf(getPersistedEntity());
		raiseInfoMessage(0);
	}
	// -------------------------------------------------------------------------

	@Override
	public void revertChanges() {

	}
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// public void onConnectionCommand(AjaxBehaviorEvent _event)
	// ---------------------------------------------------------------
	//
	// ---------------------------------------------------------------
	public void onConnectionCommand(AjaxBehaviorEvent _event) {
	}

	// ---------------------------------------------------------------
	@Override
	public LayoutDetail<DashboardView> getViewDetail() {
		return getCommonFilterViewDetail();
	}

	protected DynamicDimension getDynamicDimension() throws ComponentRuntimeException {
		return getViewDetail().getDynamicDimensionByName(getSelectedDimension().getPersistedEntity().getName()).get();
	}

	public List<DashboardView> getChartViews() {
		return getChartEditorMap().keySet().stream().filter(v -> !v.getCharts().isEmpty()).sorted(Comparator.comparing(DashboardView::getSortOrder))
				.collect(Collectors.toList());
	}

	@Override
	protected DynamicElement createDynamicElement(ManagedDimension dimension) {
		DynamicElement de = new DynamicElement();
		de.setId(idGenerator.decrementAndGet());
		de.setType(dimension.isTimeDimension() ? DynamicType.TIME : DynamicType.EXPLICIT);
		de.setLevelOpen(0);
		de.setView(getView());
		de.setDimension(dimension);
		return de;
	}

	@Override
	public DashboardView getView() {
		return getDashboard().getFilterView().get();
	}

	@Override
	public DashboardView getPersistedView() {
		return getDashboard().getFilterView().get();
	}

	@Override
	public Project getProject() {
		return getEntity().getProject();
	}

	@Override
	protected String getNumberFormat() {
		return getView().getNumberFormat();
	}

	@Override
	protected String getLanguage() {
		return getView().getLanguage();
	}

	public CreateDashboardEditor getCreateDashboardEditor() {
		if (createDashboardEditor == null) {
			createDashboardEditor = new CreateDashboardEditor(getDashboard());
		}
		return createDashboardEditor;
	}

	public void setCreateDashboardEditor(CreateDashboardEditor createDashboardEditor) {
		this.createDashboardEditor = createDashboardEditor;
	}

	@Override
	protected String getDynElementPrefix() {
		return DimensionMetadataUtil.SYNPREFIX; // only local
	}

	public Map<DashboardView, ChartEditor> getChartEditorMap() {
		if (chartEditorMap == null) {
			chartEditorMap = new LinkedHashMap<DashboardView, ChartEditor>();
		}
		return chartEditorMap;
	}

	// -------------------------------------------------------------------------
	// public ViewEditor getViewEditor(ChartViewSetting chartSetting)
	// -------------------------------------------------------------------------
	// returns the matching ViewEditor for the given ChartViewSetting
	// modifies updateLogic to work within chartTree
	// -------------------------------------------------------------------------
	public ChartEditor getChartEditor(DashboardView view) {

		// --- init vars ---------------------------------------------
		Map<DashboardView, ChartEditor> map = getChartEditorMap();

		// --- get or create matching ViewEditor ---------------------
		ChartEditor editor = map.get(view);
		if (editor == null) {
			if (!view.getViewType().equals(DashboardViewType.FILTER)) {
				editor = chartEditorProvider.get();
				editor.setPortalRole(calculationRole()); // before it selects its widget: the portal's access check
				editor.initialize(config);
				if (view.isNew()) {
					editor.setInstance(view);
					editor.instanceSelected();
				} else {
					editor.setId(view.getId());
				}
				editor.setDetailProvider((DashboardView v) -> calculateSingleChart(v));
				editor.setCloseCallback((ChartEditor e) -> chartEditDone(e));
				map.put(editor.getEntity(), editor);
				editor.setSelectionChangedCallback((ChartEditor ce) -> rebuildSelectionSyntheticFilter(ce));
				// --- set update logic --------------------------------------
				editor.setIdGenerator(idGenerator); // use dashboard-wide ID-generator, since we can have multiple ViewEditors open.
			}
		}
		// --- return result -----------------------------------------
		return editor;
	}
	// -------------------------------------------------------------------------

	public void setChartEditorMap(Map<DashboardView, ChartEditor> chartEditorMap) {
		this.chartEditorMap = chartEditorMap;
	}

	protected void chartEditDone(ChartEditor e) {
		setUnsavedChanges(true);
		e.getEntity().getCharts().forEach(c -> c.setChart(null));
		e.applyChanges();
		e.setEmbedded(true);
		setDetailEdit(null);
		invalidateChartRoots();
		warnSharedSelectionDimensions();
	}

	// -------------------------------------------------------------------------
	// protected void preparePersist()
	// -------------------------------------------------------------------------
	// routine to prepare all chart-data to be persisted
	// -------------------------------------------------------------------------
	protected void persistInstance(EntityManager manager, Dashboard dashboard) {
		List<DashboardView> toRemove = new ArrayList<>();
		List<DashboardView> toKeep = new ArrayList<>();
		int charts = 0;
		for (DashboardView v : getChartEditorMap().keySet()) {
			// remove empty views (all charts deleted)
			ChartEditor editor = getChartEditor(v);
			if (editor.getEntity().getCharts().isEmpty()) {
				if (!editor.getPersistedEntity().isNew()) {
					toRemove.add(v);
				}
			} else {
				editor.persist();
				toKeep.add(v);
				charts += v.getCharts().size();
			}
		}
		dashboard.getViews().clear();
		DashboardView filter = getCommonFilterViewDetail().getPersistedEntity().preparePersist(manager, false);
		getCommonFilterViewDetail().setView(filter);
		dashboard.getViews().add(filter);
		dashboard.getViews().addAll(toKeep);
		for (DashboardView v : toRemove) {
			ChartEditor editor = getChartEditorMap().remove(v);
			if (editor != null) {
				syncUtil.preRemoveComponent(v);
				manager.createNativeQuery("delete from component where id=:id").setParameter("id", editor.getPersistedEntity().getId()).executeUpdate();
			}
		}
		dashboard.setChartQuantity(charts);
		// -----------------------------------------------------------
	}

	@Override
	public void saveChanges() {
		if (!savable()) {
			return;
		}
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager em = getEntityManager();
		setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
		applyChanges();
		persistInstance(em, getPersistedEntity());
		setUnsavedChanges(false);
	}

	// -------------------------------------------------------------------------
	// public void cloneDashboard()
	// -------------------------------------------------------------------------
	// routine to clone the current dashboard
	// -------------------------------------------------------------------------
	@Transactional
	public void cloneDashboard() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager manager = getEntityManager();
		Dashboard persistentDashboard = manager.find(Dashboard.class, getPersistedEntity().getId());
		manager.refresh(persistentDashboard); // we want fresh copy from db
		Dashboard dashboard = persistentDashboard.copyOf();
		dashboard.setName(getCloneName());
		dashboard.setId(null);
		dashboard.preparePersist(manager);
		manager.flush();
		UndoRecorder.created(dashboard);
		info("Dashboard cloned");
		redirect(open(dashboard.getId()));
	}

	// -------------------------------------------------------------------------
	@Override
	public String getCloneName() {
		if (super.getCloneName() == null) {
			return getDashboard().getName() + "-copy";
		}
		return super.getCloneName();
	}

	public DynamicElementCache getDynCache() {
		return dynCache;
	}

	public void setDynCache(DynamicElementCache dynCache) {
		this.dynCache = dynCache;
	}

	public synchronized CommonFilterDetail getCommonFilterViewDetail() {
		return getCommonFilterViewDetail(true);
	}

	public List<DimensionConfig> getCommonFilters() {
		return getDimensionConfig().stream().filter(dc -> ColumnRole.FILTER.equals(dc.getRole()) && dc.getDimension() != null).collect(Collectors.toList());
	}

	// ---may be called async from portal for precalculated details
	public synchronized CommonFilterDetail getCommonFilterViewDetail(boolean checkEnabled) {
		if (!commonFilterEnabled && checkEnabled) {
			return null;
		}
		if (commonFilterViewDetail == null) {
			Optional<DashboardView> view = getEntity().getFilterView();
			if (view.isPresent()) {
				requirePortalRole();
				try {
					DynamicElementCache cache = dynCache != null ? dynCache : OlapSession.instance().getDynamicElementCache();
					commonFilterViewDetail = new CommonFilterDetail(view.get(), getCurrentUser(), calculationRole(), cache, null);
					applyRememberedFilters(commonFilterViewDetail); // before the callbacks: no recalculation per filter
					for (DynamicDimension d : commonFilterViewDetail.getDynamicDimensions()) {
						d.getSelectionHandler().setChangeCallback((ElementWrapper ew) -> recalcDashboard(d, ew));
					}
				} catch (Exception e) {
					log.error("Failed to open View: " + e.getMessage(), e);
				}
			}
		}
		return commonFilterViewDetail;
	}

	public String getConfig(ChartViewSetting cvs) {
		if (cvs != null) {
			return cvs.getChartPosition().toString();
		}
		warn("trying to get config for ChartViewSetting, which is null.");
		return "";
	}

	public Future<Map<DashboardView, Future<ChartDetail>>> getPrecalculatedDetails() {
		return precalculatedDetails;
	}

	public void setPrecalculatedDetails(Future<Map<DashboardView, Future<ChartDetail>>> precalculatedDetails) {
		this.precalculatedDetails = precalculatedDetails;
	}

	// -------------------------------------------------------------------------
	// private void calculateParallel(..)
	// -------------------------------------------------------------------------
	// starts a parallel calculation of chartDetails
	// -------------------------------------------------------------------------
	protected void calculateParallel(List<DashboardView> charts, Map<DashboardView, ChartDetail> existing, Boolean forceDetailCalc) {
		requirePortalRole();
		DynamicElementCache cache = dynCache != null ? dynCache : OlapSession.instance().getDynamicElementCache();
		Map<DashboardView, Future<ChartDetail>> map = new AsyncDashboardLoader(ignoredSelections()).calculateParallelAysnc(charts, existing, getCurrentUser(), calculationRole(), cache,
				getCommonFilterViewDetail(), forceDetailCalc);
		for (DashboardView cv : map.keySet()) {
			try {
				ChartDetail v = map.get(cv).get(); // wait until view detail is ready and get it.
				if (v != null) {
					log.debug("got view detail " + v.getView().getName());
					existing.put(cv, v);
				}
			} catch (ExecutionException e) {
				error("Error calculation chart data", e);
				log.error(e);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
			}
		}
	}
	// -------------------------------------------------------------------------

	public void setDetailMap(Map<DashboardView, ChartDetail> detailMap) {
		this.detailMap = detailMap;
	}

	// -------------------------------------------------------------------------
	// public Map<Chart,ChartDetail> getDetailMap()
	// -------------------------------------------------------------------------
	// returns a Map to match Charts with their ChartViewSettings
	// all chartDetails are calculated upon creation
	// -------------------------------------------------------------------------
	public Map<DashboardView, ChartDetail> getDetailMap() {

		// --- create if neccessary -----------------------------
		if (detailMap == null) {
			// --- create new Map -------------------------------
			detailMap = new LinkedHashMap<>();

			if (precalculatedDetails == null) {
				List<DashboardView> charts = getChartViews();
				List<DashboardView> masters = charts.stream().filter(DashboardView::isMaster).toList();
				if (masters.stream().anyMatch(m -> m.getMasterChart().getPreSelectedOlapRows() > 0)) {
					// the selection widgets from the top, each with the preselection of those above it; the other widgets
					// once at the end, with all of them (not once per preselection)
					loadingSelections = true;
					try {
						for (DashboardView master : masters) {
							calculateSingleChart(master);
							getChartEditor(master).applyPreselectRows();
						}
					} finally {
						loadingSelections = false;
					}
					calculateParallel(charts.stream().filter(v -> !v.isMaster()).toList(), detailMap, null);
				} else {
					calculateParallel(getChartViews(), detailMap, null);
				}
			} else {
				try {
					for (DashboardView chartView : precalculatedDetails.get().keySet()) {
						ChartDetail vd = precalculatedDetails.get().get(chartView).get();
						if (vd != null) {
							detailMap.put(chartView, vd);
						}
					}
				} catch (ExecutionException e) {
					log.error("Failed to calculate event chart: " + e.getMessage(), e);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
				}
				precalculatedDetails = null;
			}
		}

		// --- return result ------------------------------------
		return detailMap;
	}

	/** Recalculates after a common filter changed to {@code ew}; the filter is the one whose selected element {@code ew} is. */
	public void recalcDashboard(ElementWrapper ew) {
		DynamicDimension changed = null;
		if (ew != null) {
			List<DynamicDimension> dimensions = new ArrayList<>(getCommonFilterViewDetail().getFilters());
			dimensions.addAll(getCommonFilterViewDetail().getUnused());
			changed = dimensions.stream().filter(d -> d.getSelectionHandler().getSelectedFilterElement() == ew).findFirst().orElse(null);
		}
		recalcDashboard(changed, ew);
	}

	/**
	 * Recalculates after the common filter {@code changed} was set to {@code ew}. The dimension is passed, not looked up by the
	 * element's id: ids are unique only within a dimension, so a real element ("Alle Jahre", the root of a date dimension) also
	 * matched an element of another filter, and a master chart whose rows are that other dimension was skipped (kept its old rows).
	 */
	public void recalcDashboard(DynamicDimension changed, ElementWrapper ew) {
		List<DashboardView> calcViews = new ArrayList<>();
		Long dimId = null;
		if (ew != null && ew.getElement() != null) {
			rememberFilter(ew);
			if (changed != null) {
				dimId = changed.getDimension().getId();
				getCommonFilterViewDetail().checkFilterUnused(changed);
			}
		}
		if (loadingSelections) {
			return; // getDetailMap() calculates the widgets once the preselections are made
		}
		Map<DashboardView, Set<String>> ignored = isSelectionFilter(ew) && changed != null ? ignoredSelections() : Map.of();
		for (DashboardView view : getChartViews()) {
			if (view.isMaster() && dimId != null) {
				ChartDetail detail = getDetailMap().get(view);
				if (detail != null && !detail.getRows().isEmpty()) {
					if (detail.getRows().get(0).getDimension().getId().equals(dimId)) {
						continue; // skip master chart, if the changed filter is on the same dimension as the master chart row dimension, since master chart is not affected by this change
					}
				}
				if (ignored.getOrDefault(view, Set.of()).contains(changed.getName())) {
					continue; // the selection of a widget below it: doesn't change it
				}
			}
			calcViews.add(view);
		}
		if (!isSelectionFilter(ew)) {
			calcViews = calculateSelectionsFirst(calcViews);
		}
		calculateParallel(calcViews, getDetailMap(), true);
		updateUIViewTable();
	}

	/**
	 * A filter changed (not a row selection): the selection widgets are calculated first, top down, each keeping its selection
	 * where its rows still show it and else going back to its default selection (its first row); the other widgets are then
	 * calculated with those selections. Before, a selected row the filter took out of the list still filtered the other
	 * widgets: no row selected, empty charts. A widget whose selection changed has the ones below it calculated too, even one
	 * the filter alone doesn't change. Returns the views still to calculate.
	 */
	private List<DashboardView> calculateSelectionsFirst(List<DashboardView> calcViews) {
		List<DashboardView> masters = getChartViews().stream().filter(DashboardView::isMaster).toList();
		if (masters.stream().noneMatch(calcViews::contains)) {
			return calcViews;
		}
		loadingSelections = true; // the selection callback's recalculation waits for the end (recalcDashboard)
		try {
			boolean aboveChanged = false;
			for (DashboardView master : masters) {
				if (calcViews.contains(master) || aboveChanged) {
					calculateSingleChart(master, true);
					aboveChanged |= getChartEditor(master).reselectAfterFilterChange();
				}
			}
		} finally {
			loadingSelections = false;
		}
		return calcViews.stream().filter(v -> !v.isMaster()).toList();
	}

	public void recalcDashboard(boolean clearCache) {
		if (clearCache) {
			getDetailMap().values().forEach(d -> {
				if (d != null && d.getUtil() != null) {
					d.getUtil().resetCellCache();
				}
			});
		}
		calculateParallel(getChartViews(), getDetailMap(), null);
		updateUIViewTable();
	}

	private void rebuildSelectionSyntheticFilter(ChartEditor chartEditor) {
		if (chartEditor == null || chartEditor.getViewDetail() == null) {
			return;
		}
		ChartDetail detail = chartEditor.getViewDetail();
		ChartViewSetting tableSetting = detail.getTableSetting();
		if (tableSetting == null || !ChartViewType.SELECTION.equals(tableSetting.getChartViewType())) {
			return;
		}
		Integer selectionMode = tableSetting.getOlapSelectionMode();
		if (selectionMode == null || selectionMode.intValue() == 0) {
			clearSyntheticSelectionFilter(detail, chartEditor);
			return;
		}

		// by element, not by visible row: a selected element a collapse hid still filters (LazyOlapViewModel.getSelectedElements)
		DynamicDimension selectedRowDimension = null;
		LinkedHashSet<String> selectedElementNames = new LinkedHashSet<>();
		if (chartEditor.getDataModel() != null) {
			for (LazyOlapViewModel.SelectedElement element : chartEditor.getDataModel().getSelectedElements()) {
				if (selectedRowDimension == null) {
					selectedRowDimension = element.dimension();
				}
				selectedElementNames.add(element.name());
			}
		}
		if (selectedRowDimension == null || selectedElementNames.isEmpty()) {
			clearSyntheticSelectionFilter(detail, chartEditor);
			return;
		}

		CommonFilterDetail commonDetail = getCommonFilterViewDetail();
		Optional<DynamicDimension> filterDimensionOpt = commonDetail.getDynamicDimensionByName(selectedRowDimension.getName());
		if (!filterDimensionOpt.isPresent()) {
			return;
		}
		DynamicDimension filterDimension = filterDimensionOpt.get();

		commonDetail.getRows().remove(filterDimension);
		commonDetail.getColumns().remove(filterDimension);
		commonDetail.getUnused().remove(filterDimension);
		if (!commonDetail.getFilters().contains(filterDimension)) {
			commonDetail.addToFilters(filterDimension, 0);
		}

		boolean syntheticFilterExists = false;
		for (String name : selectedElementNames) {
			IElement element = filterDimension.getElementByName(name);
			if (element == null) { // we selected a dynamic element.
				ITreeManager manager = selectedRowDimension.getDynamicForrest().getTreeManager(name);
				if (manager != null) { // copy from rowDImension to commonFilter-dim
					filterDimension.getDynamicForrest().addTreeManager(name, CompletableFuture.completedFuture(manager), false, true);
				}
			}
			// a dynamic element, copied now or by an earlier selection: the synthetic filter element must calculate its
			// consolidation. Set only on the copy, a dynamic element selected a second time gave a filter of zero (a passive
			// dimension of the chart views takes the filter element as it is)
			if (filterDimension.getDynamicForrest().getTreeManagerInternal(name) != null) {
				syntheticFilterExists = true;
			}
		}

		List<INamedValue<Double>> children = selectedElementNames.stream().map(name -> (INamedValue<Double>) new NamedValue<Double>(name, 1.0))
				.collect(Collectors.toList());
		filterDimension.getDynamicForrest().removeSyntheticElement(filterDimension.getElementByName(DimensionMetadataUtil.SYNPREFIX + FILTER_NAME));
		ElementOperation operation = tableSetting.getEffectiveAggregateMode();
		IElement synthetic = filterDimension.getDynamicForrest().addSyntheticElement(FILTER_NAME, children, true, false, operation, null);
		if (syntheticFilterExists) {
			ITreeManager manager = filterDimension.getDynamicForrest().getTreeManager(synthetic.getName());
			manager.setType(DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES);
		}
		ElementWrapper wrapper = new ElementWrapper();
		wrapper.setElement(synthetic);
		wrapper.setFlag(ElementWrapper.FLAG_SELECTED);
		filterDimension.getSelectionHandler().getSelectedElementObjects().add(0, wrapper);
		filterDimension.getSelectionHandler().setSelectedFilterElement(wrapper);
		commonDetail.checkFilterUnused(filterDimension);
		replaceDimensionConfig(new DimensionConfig(filterDimension, selectionRole(filterDimension)));
		// recalulate all charts is done automatically via callback on selection handler, which calls recalcDashboard(true)
		updateUISettingsPanel();
	}

	private void clearSyntheticSelectionFilter(ChartDetail detail, ChartEditor chartEditor) {
		CommonFilterDetail commonDetail = getCommonFilterViewDetail();
		if (commonDetail == null) {
			return;
		}
		Integer rowCol = getFirstRowDimensionColumnIndex(detail);
		if (rowCol == null) {
			return;
		}
		DynamicDimension selectedRowDimension = resolveRowDimensionFromData(detail, rowCol, chartEditor);
		if (selectedRowDimension == null) {
			return;
		}
		Optional<DynamicDimension> filterDimensionOpt = commonDetail.getDynamicDimensionByName(selectedRowDimension.getName());
		if (!filterDimensionOpt.isPresent()) {
			return;
		}
		DynamicDimension filterDimension = filterDimensionOpt.get();
		ElementWrapper selectedFilter = filterDimension.getSelectionHandler().getSelectedFilterElement();
		if (selectedFilter != null && selectedFilter.getElement() != null) {
			String elementName = selectedFilter.getElement().getName();
			if (isSelectionFilter(selectedFilter)) {
				filterDimension.getDynamicForrest().removeSyntheticElement(selectedFilter.getElement());
			}
		}
		filterDimension.getSelectionHandler().getSelectedElementObjects().remove(selectedFilter);
		if (filterDimension.getSelectionHandler().getSelectedElementObjects().isEmpty()) {
			filterDimension.addRootElements(filterDimension.getSelectionHandler()); // never leave a dimension without elements
		}
		filterDimension.getSelectionHandler().setSelectedFilterElement(filterDimension.getSelectionHandler().getSelectedElementObject(0));
		replaceDimensionConfig(new DimensionConfig(filterDimension, selectionRole(filterDimension)));
		// recalulate all charts is done automatically via callback on selection handler, which calls recalcDashboard(true)
		updateUISettingsPanel();
	}

	private DynamicDimension resolveRowDimensionFromData(ChartDetail detail, Integer rowCol, ChartEditor chartEditor) {
		if (detail != null && detail.getOlapData() != null) {
			for (OlapDataRow row : detail.getOlapData()) {
				if (row == null) {
					continue;
				}
				ElementInfo info = row.getElementInfo(rowCol);
				if (info != null && info.getDimWrapper() != null) {
					return info.getDimWrapper();
				}
			}
		}
		if (chartEditor != null && chartEditor.getDataModel() != null && chartEditor.getDataModel().getSelectedRow() != null) {
			ElementInfo info = chartEditor.getDataModel().getSelectedRow().getElementInfo(rowCol);
			if (info != null) {
				return info.getDimWrapper();
			}
		}
		return null;
	}

	private Integer getFirstRowDimensionColumnIndex(ChartDetail detail) {
		if (detail == null || detail.getDataHeader() == null) {
			return null;
		}
		for (int i = 0; i < detail.getDataHeader().size(); i++) {
			if (ColumnRole.ROW.equals(detail.getDataHeader().get(i).getRole())) {
				return i;
			}
		}
		return null;
	}

	// -------------------------------------------------------------------------

	public void validateClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		getCreateDashboardEditor().validateName(context, component, obj, null);
	}

	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		getCreateDashboardEditor().validateName(context, component, obj, getInstance().getId());
	}

	public void filterChanged(DynamicDimension filter) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
	}

	public void cloneEntity() {
		cloneDashboard();
	}

	@Override
	protected void updateUIViewTable() {
		PrimeFaces.current().ajax().update("analyticsPanel");
	}

	@Override
	public void updateUISettingsPanel() {
		if (!presentationMode) {
			super.updateUISettingsPanel();
		}
	}

	protected void updateUIDependentCharts() {
		PrimeFaces.current().ajax().update("analyticsPanel"); // TODO
	}

	/*
	 * private List<DashboardView> getNonFilterViews() { return getViews().stream().filter(v->!DashboardViewType.FILTER.equals(v.getViewType( ))).collect(Collectors.toList()); }
	 */
	public SelectOneMenuListSelector<String> getPortalPageSelector() {
		if (portalPageSelector == null) {
			List<String> selectionRoot = new ArrayList<String>();
			for (PortalVisibility v : PortalVisibility.values()) {
				selectionRoot.add(v.toString());
			}
			List<String> selectionList = new ArrayList<String>();
			selectionList.add(getDashboard().getGroupPage().toString());
			portalPageSelector = new SelectOneMenuListSelector<String>(selectionList, selectionRoot);
			portalPageSelector.setSelectCallback(() -> getDashboard().setGroupPage(PortalVisibility.valueOf(portalPageSelector.getSelection())));
		}
		return portalPageSelector;
	}

	public void setPortalPageSelector(SelectOneMenuListSelector<String> portalPageSelector) {
		this.portalPageSelector = portalPageSelector;
	}

	public SelectOneMenuListSelector<String> getAudienceSelector() {
		if (audienceSelector == null) {
			List<String> selectionRoot = new ArrayList<String>();
			selectionRoot.add(StakeholderType.NONE.toString());
			selectionRoot.add(StakeholderType.VA.toString());
			selectionRoot.add(StakeholderType.VVK.toString());
			List<String> selectionList = new ArrayList<String>();
			selectionList.add(getDashboard().getAudience().toString());
			audienceSelector = new SelectOneMenuListSelector<String>(selectionList, selectionRoot);
			audienceSelector.setSelectCallback(() -> getDashboard().setAudience(StakeholderType.valueOf(audienceSelector.getSelection())));

		}
		return audienceSelector;
	}

	public void setAudienceSelector(SelectOneMenuListSelector<String> audienceSelector) {
		this.audienceSelector = audienceSelector;
	}

	private String cleanFilename(String filename) {
		return filename.replaceAll("\\s+", "").replace(",", "_");
	}

	/**
	 * A widget's sheet name in the Excel export: the title Analytics shows above its table (the table's chart setting, else
	 * its first active chart with a title), else the widget's own title or name (before, the name, such as
	 * "DB:22387295:C001", came first).
	 */
	static String exportTitle(DashboardView ch, ChartDetail vd) {
		List<ChartViewSetting> candidates = new ArrayList<>();
		if (vd.getTableSetting() != null) {
			candidates.add(vd.getTableSetting());
		}
		vd.getSettings().stream().filter(s -> s != null && !Boolean.FALSE.equals(s.getActive())).forEach(candidates::add);
		for (ChartViewSetting setting : candidates) {
			if (setting.getTitle() != null && !setting.getTitle().isBlank()) {
				return setting.getTitle();
			}
		}
		if (ch.getTitle() != null && !ch.getTitle().isBlank()) {
			return ch.getTitle();
		}
		return ch.getLabel();
	}

	public void downloadXLSX() {
		Security.instance().checkRestriction(Security.VIEW);
		try {
			Set<DashboardView> charts = getDetailMap().keySet();
			XSSFWorkbook wb = null;
			String resultFileName = getEntity().getName();

			// --- preload template if available -------------------------
			wb = new XSSFWorkbook();
			// -----------------------------------------------------------

			// --- tables first, from A1, the metadata last ----
			String metaDataName = "MetaData";
			Set<String> sheetNames = new HashSet<>(Set.of(metaDataName.toLowerCase(Locale.ROOT)));
			Map<String, List<ExcelDashboardHelper.AppliedFilter>> appliedFilters = new LinkedHashMap<>();
			int i = 1;
			Comparator<DashboardView> orderComparator = (c1, c2) -> c1.getSortOrder().compareTo(c2.getSortOrder());
			List<DashboardView> orderedCharts = new ArrayList<>(charts);
			Collections.sort(orderedCharts, orderComparator);
			for (DashboardView ch : orderedCharts) {
				if (!ch.hasActiveCharts()) {
					continue; // not shown on the dashboard
				}
				ChartDetail vd = getDetailMap().get(ch);

				String sheetName = ExcelDashboardHelper.sheetName(exportTitle(ch, vd), "Data " + i, sheetNames);
				i++;
				ExcelDashboardHelper excel = new ExcelDashboardHelper(wb, sheetName);
				Locale locale = LocaleUtil.getInstance().getLocale(ch.getLanguage());
				excel.setCountry(locale.getCountry());
				excel.setLanguage(locale.getLanguage());
				excel.setPattern(ch.getNumberFormat());
				appliedFilters.put(sheetName, excel.createDashboardData(vd));
			}

			ExcelDashboardHelper metaData = new ExcelDashboardHelper(wb, metaDataName);
			metaData.createDashboardMetaData(getEntity(), (int) charts.stream().filter(DashboardView::hasActiveCharts).count(),
					calculationRole() != null ? calculationRole().getName() : null, getCurrentUser(), appliedFilters);
			wb.setActiveSheet(0); // opens on the first table (selects it, deselects the others)
			// -----------------------------------------------------------

			// --- build up file-response --------------------------------
			FacesContext context = FacesContext.getCurrentInstance();
			ExternalContext externalContext = context.getExternalContext();
			externalContext.responseReset();
			externalContext.setResponseContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
			externalContext.setResponseHeader("Expires", "0");
			externalContext.setResponseHeader("Cache-Control", "must-revalidate, post-check=0, pre-check=0");
			externalContext.setResponseHeader("Pragma", "public");
			externalContext.setResponseHeader("Content-disposition", Downloads.attachment(cleanFilename(resultFileName) + ".xlsx"));
			OutputStream out = externalContext.getResponseOutputStream();
			wb.write(out);
			out.flush();
			out.close();
			context.responseComplete();
		} catch (Exception e) {
			error("Download failed", e);
			PrimeFaces.current().ajax().update("messages");
		}
	}

	public boolean isCommonFilterEnabled() {
		return commonFilterEnabled;
	}

	public boolean hasActiveCommonFilters() {
		return isCommonFilterEnabled() && getCommonFilterViewDetail() != null && !getCommonFilterViewDetail().getFilters().isEmpty();
	}

	public Boolean getShowMasterSelection() {
		return showMasterSelection;
	}

	public void setShowMasterSelection(Boolean showMasterSelection) {
		this.showMasterSelection = showMasterSelection;
	}

	public boolean isShowInactive() {
		return showInactive;
	}

	public void setShowInactive(boolean showInactive) {
		this.showInactive = showInactive;
	}

	@Override
	public boolean isEmbedded() {
		return false;
	}

	public boolean isPresentationMode() {
		return presentationMode;
	}

	public void setPresentationMode(boolean presentationMode) {
		this.presentationMode = presentationMode;
		rememberedSettings = null;
		if (presentationMode) {
			try {
				rememberedSettings = userSession.getSettings();
			} catch (RuntimeException e) {
				log.warn("No user settings, filters are not remembered: " + Errors.describe(e), Errors.internal(e));
			}
		}
	}

	// -------------------------------------------------------------------------
	// Remembered filters
	// -------------------------------------------------------------------------
	// In presentation mode (the portal pages) the common filters of a dashboard come back as the user left them,
	// also in another session or on another device: per user, dashboard, company and filter dimension the name of
	// the selected element is kept as a user setting. A name, so a relative time element ("this year until
	// yesterday") stays relative. An element that is no longer among the filter's values (gone, or not permitted
	// any more) is ignored: the filter then has the dashboard's own selection. forgetFilters() drops them all.
	// -------------------------------------------------------------------------
	private String filterSettingPrefix() {
		IPortalRole company = calculationRole();
		return FILTER_SETTING_PREFIX + getInstance().getId() + "-" + (company != null ? company.getName() : "") + "-";
	}

	private String filterSettingKey(DynamicDimension dimension) {
		return filterSettingPrefix() + dimension.getDimension().getName();
	}

	private void applyRememberedFilters(CommonFilterDetail detail) {
		if (!presentationMode || rememberedSettings == null) {
			return;
		}
		for (DynamicDimension dimension : detail.getFilters()) {
			UserSetting setting = rememberedSettings.get(filterSettingKey(dimension));
			String name = setting != null ? setting.getSetValue() : null;
			if (name == null) {
				continue;
			}
			for (ElementWrapper wrapper : dimension.getSelectionHandler().getSelectedElementObjects()) {
				if (wrapper.getElement() != null && name.equals(wrapper.getElement().getName())) {
					dimension.getSelectionHandler().setSelectedFilterElement(wrapper);
					break;
				}
			}
		}
	}

	private void rememberFilter(ElementWrapper selected) {
		if (!presentationMode || rememberedSettings == null) {
			return;
		}
		try {
			CommonFilterDetail detail = getCommonFilterViewDetail();
			List<DynamicDimension> dimensions = new ArrayList<>(detail.getFilters());
			dimensions.addAll(detail.getUnused()); // a filter set to all elements is passive
			for (DynamicDimension dimension : dimensions) {
				if (dimension.getSelectionHandler().getSelectedFilterElement() != selected) {
					continue;
				}
				String key = filterSettingKey(dimension);
				String name = selected.getElement().getName();
				// not a table's row selection (it belongs to this visit), and nothing the setting can't hold
				boolean keep = !ElementWrapper.FLAG_SELECTED.equals(selected.getFlag()) && name != null && name.length() <= 255 && key.length() <= 255;
				if (keep) {
					userSession.changeSetting(key, name);
				} else {
					userSession.removeFromSettings(key);
				}
				return;
			}
		} catch (RuntimeException e) {
			log.warn("Filter not remembered: " + Errors.describe(e), Errors.internal(e));
		}
	}

	/** The user has filters of this dashboard remembered (presentation mode only). */
	public boolean isFiltersRemembered() {
		if (!presentationMode || rememberedSettings == null || getInstance() == null) {
			return false;
		}
		String prefix = filterSettingPrefix();
		return rememberedSettings.keySet().stream().anyMatch(key -> key.startsWith(prefix));
	}

	/** Drops the remembered filters of this dashboard and loads it again, with its own selections. */
	public void forgetFilters() {
		if (!presentationMode || rememberedSettings == null || getInstance() == null) {
			return;
		}
		String prefix = filterSettingPrefix();
		for (String key : new ArrayList<>(rememberedSettings.keySet())) {
			if (key.startsWith(prefix)) {
				userSession.removeFromSettings(key);
			}
		}
		Long id = getInstance().getId();
		clear();
		select(id);
	}

	public String getTableStyle(ChartViewSetting cvs) {
		if (cvs != null) {
			if (cvs.getStyleClass() == null) {
				if (ChartViewType.SELECTION.equals(cvs.getChartViewType())) {
					return "tableStyle-selection";
				}
				return "tableStyle-presentation";
			}
			return cvs.getStyleClass();
		}
		return "tableStyle-presentation";
	}

	// -------------------------------------------------------------------------
	// The group resolver (settings panel, "Restriction"): which portal groups it offers the dashboard to, and whether it may be
	// saved (security audit F5: a trailing '|' offered a dashboard to every group, "HOLDING" also to a group named "...Holding@...").
	// -------------------------------------------------------------------------
	private static final int RESOLVER_PREVIEW_NAMES = 30;

	/** The names of the active groups, for the resolver preview; read once per editor. */
	private List<String> activeGroupNames;

	private List<String> getActiveGroupNames() {
		if (activeGroupNames == null) {
			activeGroupNames = getEntityManager().createQuery("select g.name from ColibriGroup g where g.active = true and g.name is not null order by lower(g.name)",
					String.class).getResultList();
		}
		return activeGroupNames;
	}

	/** Why the edited group resolver can't be saved, or null. */
	public String getGroupResolverProblem() {
		return getEntity() != null ? PortalGroupResolver.problem(getEntity().getStakeholderFilter()) : null;
	}

	/** The active groups the edited group resolver matches (none for a blank or invalid one). */
	public List<String> getGroupResolverMatches() {
		if (getEntity() == null || getGroupResolverProblem() != null) {
			return List.of();
		}
		return PortalGroupResolver.matches(getEntity().getStakeholderFilter(), getActiveGroupNames());
	}

	/**
	 * The tooltip of the settings panel's "Restriction" tag: why the resolver is refused, or how many active groups it matches and
	 * which, one per line.
	 */
	public String getGroupResolverTooltip() {
		String resolver = getEntity() != null ? getEntity().getStakeholderFilter() : null;
		if (resolver == null || resolver.isBlank()) {
			return "No pattern: only the groups under Access see this dashboard in the portal.";
		}
		String problem = getGroupResolverProblem();
		if (problem != null) {
			return "Refused, the dashboard is not saved: " + problem;
		}
		List<String> matches = getGroupResolverMatches();
		if (matches.isEmpty()) {
			return "Matches no group.";
		}
		if (PortalGroupResolver.ALL.equals(resolver.trim())) {
			return "Matches all groups (" + matches.size() + ").";
		}
		StringBuilder text = new StringBuilder(matches.size() == 1 ? "Matches 1 group:" : "Matches " + matches.size() + " groups:");
		matches.stream().limit(RESOLVER_PREVIEW_NAMES).forEach(name -> text.append('\n').append(name));
		if (matches.size() > RESOLVER_PREVIEW_NAMES) {
			text.append("\n\u2026 and ").append(matches.size() - RESOLVER_PREVIEW_NAMES).append(" more");
		}
		return text.toString();
	}

	/** Whether a save may go ahead: the group resolver is fine and nobody changed the dashboard since this editor read it. */
	private boolean savable() {
		return groupResolverSavable() && unchangedElsewhere();
	}

	private boolean groupResolverSavable() {
		String problem = getGroupResolverProblem();
		if (problem != null) {
			inputError("Not saved: the group resolver (Restriction) is refused. " + problem);
			return false;
		}
		return true;
	}

	@Override
	public Class<Dashboard> getEntityClass() {
		return Dashboard.class;
	}

	@Override
	@Transactional
	public String persist() {
		if (!savable()) {
			return null; // stay, with the message
		}
		saveChanges();
		if (persistCallback != null) {
			persistCallback.accept(getInstance());
		}
		return super.persist();
	}

	// -------------------------------------------------------------------------
	// -------------------------------------------------------------------------
	// public boolean isReadOnly()
	// -------------------------------------------------------------------------
	// returns dashboards readOnlyFlag
	// -------------------------------------------------------------------------
	public boolean isReadOnly() {
		return isReadOnly(getInstance());
	}

	// -------------------------------------------------------------------------
	public boolean isReadOnly(Dashboard dash) {
		if (getConfig() == null) {
			return true; // the portal shows dashboards through this editor without a module configuration: read only
		}
		return !(getCurrentUser().hasRole(getConfig().getScope().getAdminRole()) || (getCurrentUser().hasRole(getConfig().getScope().getCustomerAdminRole())));
	}

	public ModuleConfig getConfig() {
		return config;
	}

	public void setConfig(ModuleConfig config) {
		this.config = config;
	}

	@Override
	public void clear() {
		super.clear();
		setChartEditorMap(null);
		setDetailMap(null);
		setPrecalculatedDetails(null);
		commonFilterViewDetail = null;
		chartRoot = null;
		selectionChartRoot = null;
		selectedChartEditor = null;
		viewList = null;
		showViewSelector = false;
		viewSettingsEditor = null;
		loadedDimensionState = null;
	}

	@Override
	public void instanceSelected() {
		clear();

		if (getInstance().getConnection() != null && !getInstance().getViews().isEmpty()) {
			getInstance().getConnection().initOlapDimensions();
		} else {
			setNewInstanceProperties();
		}
		if (getInstance().getProject() != null) {
			globalProject.setProject(getInstance().getProject());
		}
		super.instanceSelected();
	}

	@Override
	public void close() {
		userSession.redirectToLandingPage();
	}

	/** A dashboard of the Live page: its cubes are written all day, not by the nightly run. */
	public boolean isLiveData() {
		return getDashboard() != null && PortalVisibility.LIVE.equals(getDashboard().getGroupPage());
	}

	/**
	 * The state of the dashboard's data: when the cubes of its widgets last changed ({@link ICube#getLastModified()}),
	 * and of several cubes the one that changed longest ago, so the time holds for everything shown. Null if no cube
	 * tells a time (legacy Palo, or a cube not written since fluxolap records it).
	 */
	public Instant getDataState() {
		Instant state = null;
		for (ChartEditor chartEditor : getChartEditorMap().values()) {
			ICube cube = chartEditor.getViewDetail() == null ? null : chartEditor.getViewDetail().getSelectedCube();
			if (cube == null) {
				continue;
			}
			try {
				Instant modified = cube.getLastModified();
				if (modified != null && (state == null || modified.isBefore(state))) {
					state = modified;
				}
			} catch (OlapException e) {
				log.debug("No data state for cube " + cube.getName() + ": " + e.getMessage());
			}
		}
		return state;
	}

	/**
	 * Per dimension of the views' cubes when its structure last changed ({@link IDimension#getLastModified()}), taken by
	 * {@link #rememberDimensionState()} when the dashboard is loaded. An open dashboard keeps the elements its views were
	 * loaded with; a dimension load (the nightly run's Live dimensions) deletes and adds elements, and the widgets would show
	 * neither the new ones nor (until 2026-11-27, see OlapUtil.getElementArray) anything at all.
	 */
	private Map<String, Instant> loadedDimensionState;

	/** Takes the state of the views' dimensions as the dashboard is loaded now, for {@link #getDimensionChangedSinceLoad()}. */
	public void rememberDimensionState() {
		loadedDimensionState = dimensionState();
	}

	/**
	 * A dimension of the views' cubes whose structure changed since {@link #rememberDimensionState()} ("database/dimension"),
	 * or null: none, nothing remembered, or a backend that tells no time (legacy Palo). The Live page loads the dashboard
	 * again then (its common filters come back as remembered settings, {@link #applyRememberedFilters}).
	 */
	public String getDimensionChangedSinceLoad() {
		if (loadedDimensionState == null) {
			return null;
		}
		for (Map.Entry<String, Instant> e : dimensionState().entrySet()) {
			if (e.getValue() != null && !e.getValue().equals(loadedDimensionState.get(e.getKey()))) {
				return e.getKey();
			}
		}
		return null;
	}

	private Map<String, Instant> dimensionState() {
		Map<String, Instant> state = new HashMap<>();
		if (getInstance() == null) {
			return state;
		}
		for (DashboardView view : getInstance().getViews()) {
			if (view.getConnection() == null || view.getType() == null) {
				continue;
			}
			try {
				IOLAPConnection connection = view.getConnection().getEtlOlapConnection();
				IDatabase database = connection.open().getDatabaseByName(connection.getDatabase());
				ICube cube = database != null ? database.getCubeByName(view.getType()) : null;
				if (cube == null) {
					continue;
				}
				for (IDimension dimension : cube.getDimensions()) {
					String key = connection.getDatabase() + "/" + dimension.getName();
					if (!state.containsKey(key)) {
						state.put(key, dimension.getLastModified());
					}
				}
			} catch (Exception e) {
				log.debug("No dimension state for view " + view.getName() + ": " + e.getMessage());
			}
		}
		return state;
	}

	/** Renders the dashboard's widgets again; a dashboard loaded anew calculates them as they render. */
	public void updateDashboardPanel() {
		updateUIViewTable();
	}

	/** The element a selection widget's rows put into the common filter of their dimension ({@link #FILTER_NAME}). */
	public static boolean isSelectionFilter(ElementWrapper wrapper) {
		String name = wrapper != null && wrapper.getElement() != null ? wrapper.getElement().getName() : null;
		return name != null && name.startsWith(DimensionMetadataUtil.SYNPREFIX) && name.contains(FILTER_NAME);
	}

	/** The dimension of a selection widget's rows, null before it is calculated. */
	private String selectionDimensionName(DashboardView view) {
		ChartDetail detail = detailMap != null ? detailMap.get(view) : null;
		return detail != null && !detail.getRows().isEmpty() ? detail.getRows().get(0).getName() : null;
	}

	/**
	 * Per selection widget the row dimensions of the selection widgets below it, whose selections it ignores: a selection
	 * filters the widgets below it, never one above (2026-11-09). Order is the widgets' order (left column, top down).
	 */
	private Map<DashboardView, Set<String>> ignoredSelections() {
		List<DashboardView> masters = getChartViews().stream().filter(DashboardView::isMaster).toList();
		Map<DashboardView, Set<String>> result = new HashMap<>();
		for (int i = 0; i < masters.size(); i++) {
			Set<String> below = new HashSet<>();
			for (int j = i + 1; j < masters.size(); j++) {
				String name = selectionDimensionName(masters.get(j));
				if (name != null) {
					below.add(name);
				}
			}
			result.put(masters.get(i), below);
		}
		return result;
	}

	/** Selection widgets whose rows are the same dimension: they would set the same filter, the last click wins. */
	private void warnSharedSelectionDimensions() {
		Set<String> seen = new HashSet<>();
		for (DashboardView view : getChartViews()) {
			String name = view.isMaster() ? selectionDimensionName(view) : null;
			if (name != null && !seen.add(name)) {
				warn("Two selection tables select on " + name + ": use one selection table per dimension.");
				return;
			}
		}
	}

	private List<ChartEditor> calculateChartRootEditors() {
		List<ChartEditor> result = new ArrayList<>();
		for (DashboardView v : getChartViews()) {
			ChartEditor editor = getChartEditor(v);
			if (!editor.hasSelectionSettings()) {
				result.add(editor);
			}
		}
		return result;
	}

	public List<ChartEditor> getChartRoot() {
		if (chartRoot == null) {
			chartRoot = calculateChartRootEditors();
		}
		return chartRoot;
	}

	public List<ChartEditor> getSelectionChartRoot() {
		if (selectionChartRoot == null) {
			selectionChartRoot = new ArrayList<>();
			for (DashboardView v : getChartViews()) {
				ChartEditor editor = getChartEditor(v);
				if (editor.hasSelectionSettings()) {
					selectionChartRoot.add(editor);
				}
			}
		}
		return selectionChartRoot;
	}

	public void setChartRoot(List<ChartEditor> chartRoot) {
		this.chartRoot = chartRoot;
	}

	private void invalidateChartRoots() {
		chartRoot = null;
		selectionChartRoot = null;
	}

	public ChartEditor getSelectedChartEditor() {
		return selectedChartEditor;
	}

	public void setSelectedChartEditor(ChartEditor selectedChartEditor) {
		this.selectedChartEditor = selectedChartEditor;
	}

	public boolean isDetailEdit() {
		return selectedChartEditor != null;
	}

	public AbstractViewEditor<?, ?> getActiveEditor() {
		return selectedChartEditor != null ? selectedChartEditor : this;
	}

	public void setDetailEdit(ChartEditor selectedChartEditor) {
		if (this.selectedChartEditor != null) {
			this.selectedChartEditor.setEmbedded(true);
		}
		if (selectedChartEditor != null) {
			selectedChartEditor.setEmbedded(false);
		}
		this.selectedChartEditor = selectedChartEditor;
		PrimeFaces.current().ajax().update("bodyContent");
	}

	public ChartViewSetting buildChartViewSetting(AtomicLong idGenerator) {
		// --- create ChartViewSetting ---------------------
		ChartViewSetting cvs = new ChartViewSetting();
		cvs.setChartType(ChartType.TABLE.getIndex());
		cvs.setId(idGenerator.decrementAndGet());
		return cvs;
	}

	public void createChartView(View view) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		DashboardView chartView = view.copyOf(new DashboardView()); // deliver fresh view
		chartView.setDashboard(getPersistedEntity());
		ChartViewSetting cvs = buildChartViewSetting(idGenerator);
		cvs.setView(chartView);
		chartView.getCharts().add(cvs);
		QuarkusTransaction.requiringNew().run(() -> {
			UndoRecorder.draft(getPersistedEntity()); // part of the save that follows
			chartView.preparePersist(entityManager, true);
			chartView.initialize(2);
			// temporary add local dynamic elements to dimension for ChartEditor to work
			for (DynamicElement de : chartView.getDynamicElements()) {
				if (!de.getDimension().getDynamicElements().contains(de)) {
					de.getDimension().getDynamicElements().add(de);
				}
			}
			getChartEditor(chartView); // create editor
			updateSortOrder(getChartViews());
			invalidateChartRoots(); // reset trees to be sure to load new chart editor
			updateUIViewTable();
			setUnsavedChanges(true);
			viewSettingsEditor = null; // reset editor to be sure to load new view settings
			entityManager.flush();
		});
	}

	public ViewSettingsEditor getViewSettingsEditor() {
		if (viewSettingsEditor == null) {
			viewSettingsEditor = new ViewSettingsEditor(getEntity().getProject(), getConnection());
		}
		return viewSettingsEditor;
	}

	public ModuleList<View> getViewList() {
		if (viewList == null) {
			viewList = viewModule.provideList();
			TransferableContext context = new TransferableContext();
			// the page builds this list even while it is hidden, also when the editor holds no dashboard (a portal
			// request after the editor was cleared): then no project, the list is narrowed by the connection
			Dashboard dashboard = getEntity() != null ? getEntity() : getPersistedEntity();
			context.setProject(dashboard != null ? dashboard.getProject() : null);
			context.setConnection(getConnection());
			viewList.setContext(context);
			viewList.getDisplayDescriptors().forEach(d -> d.setVisible(d.getName().equalsIgnoreCase("name")));
			viewList.setMyDisplay(new TableUtil(viewList.getDisplayDescriptors()));
			viewList.setFavoriteFeature(false);
			viewList.setSelectCallback((View v) -> createChartView(v));
		}
		return viewList;
	}

	public boolean isShowViewSelector() {
		return showViewSelector;
	}

	public void setShowViewSelector(boolean showViewSelector) {
		this.showViewSelector = showViewSelector;
	}

	public void onChartViewTypeChanged(ChartViewSetting setting) {
		getChartEditor(setting.getView()).onChartViewTypeChanged(setting);
		invalidateChartRoots();
	}

	public void onAggregateModeChanged(ChartViewSetting setting) {
		ChartEditor editor = getChartEditor(setting.getView());
		if (editor != null && editor.getViewDetail().getRows().size() > 0) {
			Long dimID = editor.getViewDetail().getRows().get(0).getDimension().getId();
			DynamicDimension dd = getCommonFilterViewDetail().getFilters().stream().filter(d -> d.getDimension().getId().equals(dimID)).findFirst()
					.orElse(null);
			if (dd != null) {
				ElementWrapper w = dd.getSelectionHandler().getSelectedFilterElement();
				if (ElementWrapper.FLAG_SELECTED.equals(w.getFlag())) {
					ITreeElement te = (ITreeElement) w.getElement();
					te.setOperation(setting.getEffectiveAggregateMode());
					recalcDashboard(dd, w);
				}
			}
		}
	}

	public boolean isPortalMode() {
		return portalMode;
	}

	public void setPortalMode(boolean portalMode) {
		this.portalMode = portalMode;
	}

	/** The portal group of this editor's tab (portal mode only). */
	public void setPortalRole(IPortalRole portalRole) {
		if (portalDynCache != null && !java.util.Objects.equals(portalRole, this.portalRole)) {
			portalDynCache = null; // restricted for the previous group
		}
		this.portalRole = portalRole;
	}

	public IPortalRole getPortalRole() {
		return portalRole;
	}

	private DynamicElementCache getPortalDynCache() {
		if (portalDynCache == null) {
			portalDynCache = new DynamicElementCache();
		}
		return portalDynCache;
	}

	/** The portal group a calculation of this editor runs for: the tab's in the portal, none in KJUB (its access rules only). */
	private IPortalRole calculationRole() {
		return portalMode ? portalRole : null;
	}

	/**
	 * A portal dashboard without the user's portal role would be calculated without the group's restriction (ManagedDimension restricts
	 * only for a portal role): all data, as for an unrestricted group. Refused instead; the portal sets the role from the tab's group
	 * before it reaches a dashboard (PortalDashboardViewer hands this editor its tab's group), so this only fires if that was missed.
	 */
	private void requirePortalRole() throws UnauthorizedException {
		if (portalMode && portalRole == null) {
			log.warn("Portal dashboard " + (getInstance() != null ? getInstance().getName() : "") + " refused for " + getCurrentUser().getUsername()
					+ ": no portal group set");
			throw new UnauthorizedException("No portal group: portal dashboards are not calculated unrestricted");
		}
	}

	protected void postSelectSecurityCheck(Dashboard instance) throws UnauthorizedException {
		requirePortalRole();
		IPortalRole role = calculationRole();
		if (role != null) {
			// allow portal management users group impersonation of dashboards
			if (security.hasGroupAccess(role, instance)) {
				return;
			}
		}
		super.postSelectSecurityCheck(instance);
	}

	/**
	 * In the portal a filter change needs the same access as opening the dashboard: a portal manager viewing it as another group
	 * (impersonation) is not among its allowed users, so the edit check refused every filter pick there.
	 */
	@Override
	protected void checkFilterChange() throws UnauthorizedException {
		if (portalMode) {
			requirePortalRole();
			if (security.hasGroupAccess(portalRole, getPersistedEntity())) {
				return;
			}
		}
		super.checkFilterChange();
	}

}

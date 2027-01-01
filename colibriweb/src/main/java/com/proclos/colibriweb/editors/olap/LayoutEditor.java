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
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.primefaces.PrimeFaces;
import org.primefaces.event.ColumnResizeEvent;
import org.primefaces.event.SelectEvent;
import org.primefaces.event.ToggleSelectEvent;
import org.primefaces.event.TransferEvent;
import org.primefaces.event.UnselectEvent;
import org.primefaces.model.StreamedContent;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.PanelManager;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.olap.RowSumMode;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.olap.DrillthroughUtil;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.LazyOlapViewModel;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IElement;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

public abstract class LayoutEditor<T extends View> extends AbstractViewEditor<T, T> {

    protected static final Logger log = LogManager.getLogger(LayoutEditor.class);

    private PanelHelper drillPanel = null;
    private PanelHelper viewPanel = null;

    private Tuple<Integer, Integer> activeCell;

    private Boolean drillthroughAvailable = null;
    private Boolean drillthroughEnabled = null;
    private int drillthroughSampleSize = 50000;
    private Map<String, Boolean> drillthroughVisibility = new HashMap<>();
    private DrillthroughUtil drillthroughUtil;

    private StreamedContent cubeFile;

    private SelectOneMenuListSelector<UserFile> exportTemplateSelector = null;

    protected LazyOlapViewModel dataModel;
    private PanelManager panelManager;
    private PanelManager rightPanelManager;

    public void initialize(ModuleConfig config) {
        super.initialize(config);
    }

    protected abstract T provideShallowCopy();

    @Override
    public void initEditor() {
        super.initEditor();
        getInstance().initialize(2);
        setConnection(getInstance().getConnection());
        setShadowEntity(provideShallowCopy());
        getShadowEntity().setId(getPersistedEntity().getId());
        panelManager = new PanelManager();
        panelManager.addPanel(getSettingsEditor());
        panelManager.addPanel(getDrillPanel());
        panelManager.addPanel(getDimensionPanel());
        getSettingsEditor().setCloseCallback(() -> panelManager.onClosePanel(getSettingsEditor()));
        getSettingsEditor().setOpenCallback(() -> panelManager.onOpenPanel(getSettingsEditor()));
        getDrillPanel().setCloseCallback(() -> panelManager.onClosePanel(getDrillPanel()));
        getDrillPanel().setOpenCallback(() -> panelManager.onOpenPanel(getDrillPanel()));
        getDimensionPanel().setCloseCallback(() -> panelManager.onClosePanel(getDimensionPanel()));
        getDimensionPanel().setOpenCallback(() -> panelManager.onOpenPanel(getDimensionPanel()));
        rightPanelManager = new PanelManager();
        rightPanelManager.addPanel(getAttributePanel());
        rightPanelManager.addPanel(getDynamicPanel());
        rightPanelManager.addPanel(getViewPanel());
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
        getViewPanel().setCloseCallback(() -> rightPanelManager.onClosePanel(getViewPanel()));
        getViewPanel().setOpenCallback(() -> rightPanelManager.onOpenPanel(getViewPanel()));
        rightPanelManager.setDefaultPanel(getViewPanel());
        selectedDimension.setApplyCallback(() -> setUnsavedChanges(true));
        selectedDimension.setAttributeCallback((ManagedAttribute ma) -> openAttribute(ma));
        selectedDimension.setElementCallback((DynamicElement de) -> editDynamicElement(de));
        selectedSyntheticAttribute.setApplyCallback((ManagedAttribute a) -> managedAttributeChanged(a));
        selectedDynamicElement.setApplyCallback((DynamicElement e, ITreeManager tree, boolean created) -> dynamicElementChanged(e, tree, created));
        selectedDimension.getDynamicElementList().setDeactivateCallback((DynamicElement de) -> dynamicElementDeleted(de));
        selectedDimension.getDynamicElementList().setActivateCallback((DynamicElement de) -> dynamicElementChanged(de, provideTree(de), de.isNew()));
        selectedDimension.getDynamicElementList().setDeleteCallback((DynamicElement de) -> checkClose(selectedDynamicElement, de));
        selectedDimension.getDynamicElementList().setView(getPersistedView());
        selectedDimension.getAttributeList().setDeactivateCallback((ManagedAttribute a) -> managedAttributeDeleted(a));
        selectedDimension.getAttributeList().setActivateCallback((ManagedAttribute a) -> managedAttributeChanged(a));
        selectedDimension.getAttributeList().setDeleteCallback((ManagedAttribute a) -> checkClose(selectedSyntheticAttribute, a));
        getGroupList().setModuleSelection(getEntity().getViewerGroups());
    }

    // -------------------------------------------------------------------------
    // -------------------------------------------------------------------------
    // -------------------------------------------------------------------------
    // -------------------------------------------------------------------------
    public SelectOneMenuListSelector<UserFile> getExportTemplateSelector() {
        if (exportTemplateSelector == null) {

            List<UserFile> selectionRoot = new ArrayList<>();

            List<Long> groupIds = getCurrentUser().getGroups().stream().map(g -> g.getId()).collect(Collectors.toList());
            groupIds.add(-1l); // ensure list is not empty, which causes error
            @SuppressWarnings("unchecked")
            List<Object[]> filesData = getEntityManager().createQuery(
                    "select f.id, f.fileName, f.size, f.modificationDate, f.group.id from UserFile f where f.creator.id = :id or f.group.id in :groupIds")
                    .setParameter("id", getCurrentUser().getId()).setParameter("groupIds", groupIds).getResultList();
            for (Object[] f : filesData) {
                UserFile fp = new UserFile((Long) f[0], (String) f[1], (Long) f[2], (Instant) f[3]);
                Long groupId = (Long) f[4];
                if (groupId != null) {
                    fp.setGroup(getEntityManager().find(ColibriGroup.class, groupId));
                }
                if (fp.getFileName().endsWith("xlsx") || fp.getFileName().endsWith("xlsm")) {
                    selectionRoot.add(fp);
                }
            }
            List<UserFile> selectionList = new ArrayList<>();
            Long fid = getEntity().getExportTemplateId();

            for (UserFile uf : selectionRoot) {
                if (uf.getId().equals(fid)) {
                    selectionList.add(uf);
                    break;
                }
            }
            exportTemplateSelector = new SelectOneMenuListSelector<UserFile>(selectionList, selectionRoot);
            exportTemplateSelector.setSelectCallback(() -> onExportTemplateSelect());
        }
        return exportTemplateSelector;
    }

    // -------------------------------------------------------------------------
    public void setExportTemplateSelector(SelectOneMenuListSelector<UserFile> exportTemplateSelector) {
        this.exportTemplateSelector = exportTemplateSelector;
    }

    // -------------------------------------------------------------------------
    public void onExportTemplateSelect() {
        UserFile cf = getExportTemplateSelector().getSelection();
        if (cf == null) {
            getEntity().setExportTemplateId(null);
        } else {
            getEntity().setExportTemplateId(cf.getId());
        }
    }

    // ---------------------------------------------------------------

    @Override
    public Project getProject() {
        return getView() != null ? getView().getProject() : null;
    }

    // ---------------------------------------------------------------
    @Override
    public T getView() {
        return getShadowEntity();
    }

    @Override
    public T getPersistedView() {
        return getPersistedEntity();
    }

    @Override
    protected DynamicElement createDynamicElement(ManagedDimension dimension) {
        DynamicElement de = getSelectedDynamicElement().createNewInstance((DynamicElement e) -> {
            e.setId(idGenerator.decrementAndGet());
            e.setType(dimension.isTimeDimension() ? DynamicType.TIME : DynamicType.EXPLICIT);
            e.setLevelOpen(0);
            e.setView(getPersistedEntity());
            e.setDimension(dimension);
        });
        return de;
    }

    @Override
    public PanelHelper getSettingsEditor() {
        PanelHelper ret = super.getSettingsEditor();
        if (!isEmbedded()) {
            if (getPersistedEntity() != null && getPersistedEntity().isNew()) {
                ret.setExpanded(true);
            }
        }
        return ret;
    }

    // -------------------------------------------------------------------------
    // public void saveChanges()
    // -------------------------------------------------------------------------
    // used for saving the edited view
    // -------------------------------------------------------------------------
    @Override
    public void applyChanges() {
        applyChanges(true);
    }
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // public void saveChanges()
    // -------------------------------------------------------------------------
    // used for saving the edited view
    // -------------------------------------------------------------------------
    public void applyChanges(boolean invalidate) {
        Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
        super.applyChanges();
        getEntity().getViewerGroups().clear();
        getEntity().getViewerGroups().addAll(HibernateUtil.getManagedReference(getEntityManager(), getGroupList().getModuleSelection()));

        if (getSelectedDimension().isManaged() && getDimensionPanel().getExpanded()) {
            applyDimensionEditor();
        }
        // --- save viewDetail -----------------------------
        getViewDetail().saveToEntity();

        if (invalidate) {
            // --- update view --------------------------------
            getViewDetail().clearOlapData();
            getStoreHelper().setLocale(getView().getLocale());
            updateUIViewTable();
            updateUISettingsPanel();
        }
        // --- update persisted entity ---------------------
        getView().setDrillthroughEnabled(getDrillthroughEnabled());
        getView().shallowCopyOf(getPersistedEntity());
    }
    // -------------------------------------------------------------------------

    @Override
    public void revertChanges() {

        getPersistedEntity().copyOf(getView());
    }
    // ---------------------------------------------------------------

    // ---------------------------------------------------------------

    @Override
    protected String getNumberFormat() {
        return getView().getNumberFormat();
    }

    @Override
    public String getLanguage() {
        return getView().getLanguage();
    }

    @Override
    protected String getDynElementPrefix() {
        return DimensionMetadataUtil.SYNPREFIX; // only local
    }

    public PanelHelper getViewPanel() {
        if (viewPanel == null) {
            viewPanel = new PanelHelper(true, null, "viewForm", "viewForm");
        }
        return viewPanel;
    }

    public PanelHelper getDrillPanel() {
        if (drillPanel == null) {
            drillPanel = new PanelHelper(false, null, "drillThrough", "drillThrough");
        }
        return drillPanel;
    }

    // -------------------------------------------------------------------------

    @Override
    public void saveChanges() {
        Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
        EntityManager em = getEntityManager();
        setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
        applyChanges();
        setUnsavedChanges(false);
    }

    @Override
    public String getCloneName() {
        if (cloneName == null) {
            cloneName = getView().getName() + "-copy";
        }
        return cloneName;
    }

    public String getActiveDrillCellRowInfo(Integer rowIndex) {
        if (activeCell != null) {
            OlapDataRow row = getViewDetail().getOlapData().get(activeCell.getFirst());
            String ret = "";
            ElementInfo ie = row.getDimensionElementInfos()[rowIndex];
            String attStr = (String) ie.getElement().getAttributeValue(new Attribute("Name", IElement.ElementType.ELEMENT_STRING));
            if (attStr != null) {
                ret += attStr;
            } else {
                String[] split = ie.getPath().split("\\\\");
                ret += split[split.length - 1];
            }
            return ret;
        }
        return null;
    }

    public String getActiveDrillCellColInfo(Integer colIndex) {
        if (activeCell != null) {
            String ret = "";
            ElementInfo ie = getViewDetail().getOlapData().get(colIndex).getElementInfo(activeCell.getSecond());
            String attStr = (String) ie.getElement().getAttributeValue(new Attribute("Name", IElement.ElementType.ELEMENT_STRING));
            if (attStr != null) {
                ret += attStr;
            } else {
                String[] split = ie.getPath().split("\\\\");
                ret += split[split.length - 1];
            }
            return ret;
        }
        return null;
    }

    public String getActiveDrillCellFilterInfo(Integer filterIndex) {

        DynamicDimension dw = getViewDetail().getFilters().get(filterIndex);
        return dw.getSelectedFilterElementName(); // ew.toString();
    }

    public String getActiveDrillCellPath(Integer rowCol) {
        if (activeCell != null) {
            OlapDataRow row = getViewDetail().getOlapData().get(activeCell.getFirst());
            String ret = "";
            if (rowCol == 0) {
                for (int i = 0; i < getViewDetail().getRows().size(); i++) {
                    ret += getViewDetail().getRows().get(i).getFriendlyName() + " > ";

                    ElementInfo ie = row.getDimensionElementInfos()[i];

                    String attStr = (String) ie.getElement().getAttributeValue(new Attribute("Name", IElement.ElementType.ELEMENT_STRING));
                    if (attStr != null) {
                        ret += attStr;
                    } else {
                        String[] split = ie.getPath().split("\\\\");
                        ret += split[split.length - 1];
                    }
                    if (i < getViewDetail().getRows().size() - 1) {
                        ret += " | ";
                    }
                }
            } else {
                for (int i = 0; i < getViewDetail().getColumns().size(); i++) {
                    ret += getViewDetail().getColumns().get(i).getFriendlyName() + " > ";

                    ElementInfo ie = getViewDetail().getOlapData().get(i).getElementInfo(activeCell.getSecond());

                    String attStr = (String) ie.getElement().getAttributeValue(new Attribute("Name", IElement.ElementType.ELEMENT_STRING));
                    if (attStr != null) {
                        ret += attStr;
                    } else {
                        String[] split = ie.getPath().split("\\\\");
                        ret += split[split.length - 1];
                    }
                    if (i < getViewDetail().getColumns().size() - 1) {
                        ret += " | ";
                    }
                }
            }

            return ret;
        }
        return null;
    }

    public String getActiveDrillCellValue() {
        if (activeCell != null) {
            OlapDataRow row = getViewDetail().getOlapData().get(activeCell.getFirst());
            return row.getData()[activeCell.getSecond()];
        }
        return null;
    }

    public Tuple<Integer, Integer> getActiveCell() {
        return activeCell;
    }

    public void setActiveCell(Tuple<Integer, Integer> activeCell) {
        this.activeCell = activeCell;
    }

    public int getDrillthroughSampleSize() {
        return drillthroughSampleSize;
    }

    public void setDrillthroughSampleSize(int drillthroughSampleSize) {
        this.drillthroughSampleSize = drillthroughSampleSize;
    }

    public boolean getDrillthroughAvailable() {
        if (drillthroughAvailable == null) {
            drillthroughAvailable = checkDrillthroughStore();
        }
        return drillthroughAvailable;
    }

    public void onCellClick() {
        try {
            String col = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("col");
            String row = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("row");
            onCellClick(getViewDetail().getOlapData().get(Integer.parseInt(row)), Integer.parseInt(col));
        } catch (Exception e) {
            log.error("Error in onCellClick: " + e.getMessage(), e);
        }
    }

    protected void onCellClick(OlapDataRow row, int colIndex) {
        if (getPlanning().onCellClick(row, colIndex)) {
            return;
        }
        if (getDrillthroughAvailable() && row != null && !row.isSum()) {
            if (activeCell != null && activeCell.getFirst().equals(row.getId().intValue()) && activeCell.getSecond().equals(colIndex)) {
                hideDrillthrough();
            } else {
                activeCell = new Tuple<Integer, Integer>(row.getId().intValue(), colIndex);
                executeDrillthrough();
            }
        }
    }

    public void waitForDrillthrough() {
        // TODO
        if (drillthroughUtil != null) {
            while (drillthroughUtil.getStatus().getProcessor() != null && !drillthroughUtil.getStatus().getProcessor().isDone()) {
                try {
                    drillthroughUtil.getStatus().getProcessor().get(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (TimeoutException e) {
                    PrimeFaces.current().executeScript("waitForDrillthrough()");
                    return;
                } catch (Exception e) {
                    // status should already hold exception reason.
                }
            }
            if (drillthroughUtil.getStatus().getProcessor() != null && drillthroughUtil.getStatus().getProcessor().isDone()) { // finalize if done
                drillthroughUtil.finalizeDrillthrough(getViewDetail().getRows(), getViewDetail().getColumns(), getViewDetail().getFilters(),
                        getViewDetail().getUnused(), drillthroughVisibility);
                switch (drillthroughUtil.getStatus().getCode()) {
                case WARN: {
                    error(drillthroughUtil.getStatus().getMessage()); // fallthrough
                }
                case OK: {
                    getDrillPanel().setPanelExpanded(true);
                    PrimeFaces.current().ajax().update("drillThrough");
                    break;
                }
                case ERROR: {
                    hideDrillthrough();
                    error(drillthroughUtil.getStatus().getMessage());
                    break;
                }
                default:
                    break;
                }
                ;
            }
        }
    }

    public void executeDrillthrough() {
        if (getStoreHelper().getStore() != null && activeCell != null) {
            try {
                PrimeFaces.current().executeScript("PF('globalFilter').jq.val('')"); // reset global filter on new drillthrough
                drillthroughUtil = new DrillthroughUtil(getStoreHelper(), getViewDetail().getOlapConnection());
                if (isRelayedDrillthrough()) {
                    drillthroughUtil.relayTo(getDatabase(), getViewDetail().getSelectedCube().getName());
                }
                List<DynamicDimension> filterDims = new ArrayList<>();
                filterDims.addAll(getViewDetail().getFilters()); // getDimensionWrappers(filterRoot);
                filterDims.addAll(getViewDetail().getUnused());
                drillthroughUtil.executeDrillthrough(activeCell, getViewDetail().getOlapData(), getViewDetail().getRows(), getViewDetail().getColumns(),
                        filterDims, getDrillthroughSampleSize());
                waitForDrillthrough(); // repeats waiting via UI polling until finished
            } catch (Exception e) {
                log.warn("LayoutEditor.executeDrillthrough failed: " + Errors.describe(e), e);
                drillPanel.setPanelExpanded(false);
                error("Drillthrough failed", e);
            }
        }
    }

    private String getDatastoreName(String databaseName, ICube cube) {
        return (databaseName + "." + cube.getName()).toUpperCase();
    }

    /** The view's database is a copy transferred from another installation: drill-through is relayed there (null: not checked yet). */
    private Boolean relayDrillthrough;

    private boolean isRelayedDrillthrough() {
        if (relayDrillthrough == null) {
            relayDrillthrough = getDatabase() != null && io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.transfer.OlapTransferService.class).get()
                    .isTransferred(getDatabase());
        }
        return relayDrillthrough;
    }

    private boolean checkDrillthroughStore() {
        // a transferred copy has no drill-through data of its own: available when the source has it (a placeholder store, never saved)
        if (isRelayedDrillthrough()) {
            getStoreHelper().setStore(null);
            try {
                var client = io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.transfer.OlapTransferTarget.class).get().client();
                if (client != null && client.drillthroughAvailability(getDatabase(), getViewDetail().getSelectedCube().getName()).available()) {
                    StoreInfo placeholder = new StoreInfo();
                    placeholder.setLocator(getDatastoreName(getDatabase(), getViewDetail().getSelectedCube()));
                    getStoreHelper().setStore(placeholder);
                }
            } catch (Exception e) {
                // the source can't be asked: no drill-through
            }
            return getStoreHelper().getStore() != null;
        }
        // check for drillthrough availability
        EntityManager manager = getEntityManager();
        if (manager != null) {
            getStoreHelper().setStore(null);
            try {
                List<StoreInfo> storeList = manager.createQuery("from StoreInfo s where upper(s.locator) = :locator", StoreInfo.class)
                        .setParameter("locator", getDatastoreName(getDatabase(), getViewDetail().getSelectedCube())).getResultList();
                if (!storeList.isEmpty()) {
                    getStoreHelper().setStore(storeList.get(0));
                }
            } catch (Exception e) {
                // no store found: no drill-through
            }
        }
        return getStoreHelper().getStore() != null;
    }

    public Boolean getDrillthroughEnabled() {
        if (drillthroughEnabled == null) {
            drillthroughEnabled = Boolean.TRUE.equals(getView().getDrillthroughEnabled());
        }
        return drillthroughEnabled && getDrillthroughAvailable();
    }

    public void setDrillthroughEnabled(Boolean drillthroughEnabled) {
        this.drillthroughEnabled = drillthroughEnabled;
    }

    public void hideDrillthrough() {
        setActiveCell(null);
        getDrillPanel().setPanelExpanded(false);
    }

    // -------------------- planning (OLAP planning, colibriweb-architecture §3.15: ViewPlanning) ------------------------

    private ViewPlanning planning;

    /** The View's planning: plan bar, cell, copy and take-over dialogs. */
    public ViewPlanning getPlanning() {
        if (planning == null) {
            planning = new ViewPlanning(this);
        }
        return planning;
    }

    boolean mayPlan() {
        return security.hasPermission(getInstance(), Security.PLAN);
    }

    /** The planner, for planning's access check ({@code PlanAccess}). */
    com.proclos.colibriweb.entity.user.ColibriUser planUser() {
        return getCurrentUser();
    }

    /** The View's connection, for planning's access check ({@code PlanAccess}). */
    com.proclos.colibriweb.entity.etl.Connection planConnection() {
        return getInstance().getConnection();
    }

    // -------------------- config tree ------------------------

    protected List<DynamicDimension> getLocalDimensions(List<DynamicDimension> dimensions) {
        return dimensions.stream().filter(d -> !d.isOverlay()).collect(Collectors.toList());
    }

    public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
        new ViewSettingsEditor(getEntity()).validateName(context, component, obj, getPersistedEntity().getName());
    }

    public void validateClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
        new ViewSettingsEditor(getEntity()).validateName(context, component, obj, null);
    }

    public StreamedContent getCubeFile() {
        return cubeFile;
    }

    @Override
    protected void updateUIViewTable() {
        PrimeFaces.current().ajax().update("viewForm:viewTable");
    }

    @Override
    public boolean isEmbedded() {
        return false;
    }

    private boolean hasOlapConnection() throws ComponentRuntimeException {
        return (getInstance() != null && getInstance().getConnection() != null && getInstance().getConnection().isOlap());
    }

    public IConnection getOlapConnection() throws ConfigurationException, ComponentRuntimeException {
        return hasOlapConnection() ? getInstance().getConnection().getEtlOlapConnection().open() : null;
    }

    public String getAccessString() {
        return getInstance().getProject().getViewerGroups().isEmpty() ? "PRIVATE" : "USER";
    }

    @Override
    @Transactional
    public String persist() {
        security.checkRestriction(getInstance(), Security.MANAGE);
        if (!unchangedElsewhere()) {
            return null; // stay, with the message
        }
        saveChanges();
        if (getInstance().getComponentXML() != null) {
            String result = super.persist();
            return result;
        } else {
            addErrorMessage("View cannot be saved, because no view defintion XML can be generated");
            return "error";
        }
    }

    @Override
    protected void instanceSelected() {
        if (getInstance().getConnection() != null && getInstance().getType() != null && getInstance().getComponentXML() != null) {
            // do nothing
        } else {
            setNewInstanceProperties();
        }
        if (getInstance().getProject() != null) {
            globalProject.setProject(getInstance().getProject());
        }
        super.instanceSelected();
        getInstance().getComponentXML();
    }

    @Override
    public void setNewInstanceProperties() {
        super.setNewInstanceProperties();
        getInstance().setdType(ComponentTypes.VIEW);
        // createNewInstance(null) (e.g. setId(null), no project-aware "new under X"
        // caller supplying an entityInitializer) leaves the instance's project entirely
        // unset -- fall back to whatever project the user was last browsing so
        // instanceSelected()'s subsequent initialize(2) doesn't NPE in
        // Component.initializeEntity() on a null getProject(). Mirrors the existing
        // reverse direction a few lines below (instance -> globalProject) for the case
        // where the instance already has one.
        if (getInstance().getProject() == null) {
            getInstance().setProject(globalProject.getProject());
        }
    }

    /**
     * The view as an Excel file, built anew on every download. Within one request it is built once, should the value
     * expression be evaluated twice; a field on the editor kept it beyond the request, so every second download
     * returned the previous file.
     */
    @Transactional
    public StreamedContent getXLSX() {
        Map<Object, Object> request = FacesContext.getCurrentInstance().getAttributes();
        return (StreamedContent) request.computeIfAbsent(xlsxRequestKey(), k -> getViewDetail().getXLSX());
    }

    private String xlsxRequestKey() {
        return LayoutEditor.class.getName() + ".xlsx@" + System.identityHashCode(this);
    }

    public String getOlapDatabaseName() {
        return getEntity().getConnection().getDatabaseName();
    }

    public LazyOlapViewModel getDataModel() {
        if (dataModel == null) {
            dataModel = new LazyOlapViewModel(getViewDetail());
        }
        return dataModel;
    }

    public void setDataModel(LazyOlapViewModel dataModel) {
        this.dataModel = dataModel;
    }

    public void onColumnResize(ColumnResizeEvent event) {
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (event == null || ctx == null) {
            return;
        }

        String resizedColumnClientId = null;
        String shownWidths = null;
        for (Map.Entry<String, String> entry : ctx.getExternalContext().getRequestParameterMap().entrySet()) {
            String key = entry.getKey();
            if (key != null && key.endsWith("_columnId")) {
                resizedColumnClientId = entry.getValue();
            } else if (key != null && key.endsWith("_columnWidths")) {
                shownWidths = entry.getValue();
            }
        }
        if (shownWidths != null && applyShownColumnWidths(shownWidths)) {
            getDataModel().syncFooterSumRow();
            return;
        }
        if (resizedColumnClientId == null || resizedColumnClientId.isBlank()) {
            return;
        }

        List<List<LazyOlapViewModel.PivotHeaderCell>> headerCellRows = getDataModel().getPivotHeaderCellRows();
        if (headerCellRows.isEmpty()) {
            return;
        }

        // The pivot header clientId contains nested ui:repeat indices where the final numeric
        // pair is the header row index and cell index for the resized p:column.
        List<Integer> numerics = new ArrayList<>();
        for (String segment : resizedColumnClientId.split(":")) {
            try {
                numerics.add(Integer.parseInt(segment));
            } catch (NumberFormatException ignore) {
                // non-numeric segment – skip
            }
        }

        if (numerics.size() < 2) {
            return;
        }

        int rowIdx = numerics.get(numerics.size() - 2);
        int cellIdx = numerics.get(numerics.size() - 1);
        if (rowIdx < 0 || rowIdx >= headerCellRows.size()) {
            return;
        }
        List<LazyOlapViewModel.PivotHeaderCell> row = headerCellRows.get(rowIdx);
        if (cellIdx < 0 || cellIdx >= row.size()) {
            return;
        }
        LazyOlapViewModel.PivotHeaderCell match = row.get(cellIdx);

        List<HeaderColumn> header = getViewDetail().getDataHeader();
        int columnIndex = match.getColumnIndex();
        if (columnIndex < 0 || columnIndex >= header.size()) {
            return;
        }

        getViewDetail().setColumnWidth(header.get(columnIndex).getId(), event.getWidth());
        getDataModel().syncFooterSumRow();

    }

    /**
     * A resize of a fitted table (fitWidth, resizeMode "fit": the dragged column and its neighbour change, the table
     * keeps its width) sends every column's shown width ("id:px,id:px", {@code colibriColumnWidths} in component.js).
     * The fitted table renders the configured widths as shares of their sum, so all of them are taken over, scaled to
     * the previous sum: the proportions are the ones the user dropped, and the sum, which is also the table's minimum
     * width, stays. Storing only the dragged column's pixels let the re-render stretch every column again.
     * False if the value names no visible column.
     */
    boolean applyShownColumnWidths(String shownWidths) {
        Map<Integer, Double> shown = new LinkedHashMap<>();
        for (String pair : shownWidths.split(",")) {
            String[] parts = pair.split(":");
            if (parts.length != 2) {
                continue;
            }
            try {
                double width = Double.parseDouble(parts[1].trim());
                if (width > 0) {
                    shown.put(Integer.valueOf(parts[0].trim()), width);
                }
            } catch (NumberFormatException ignore) {
                // not a column of ours
            }
        }
        int configuredSum = 0;
        double shownSum = 0;
        for (HeaderColumn column : getViewDetail().getDataHeader()) {
            Double width = shown.get(column.getId());
            if (width != null && column.getWidth() != null && !Boolean.FALSE.equals(column.getVisible())) {
                configuredSum += column.getWidth();
                shownSum += width;
            } else {
                shown.remove(column.getId());
            }
        }
        if (shown.isEmpty() || shownSum <= 0 || configuredSum <= 0) {
            return false;
        }
        double scale = configuredSum / shownSum;
        shown.forEach((id, width) -> getViewDetail().setColumnWidth(id, (int) Math.round(width * scale)));
        return true;
    }

    public void refresh() {
        getViewDetail().clearOlapData();
        updateUIViewTable();
    }

    public void swapAxes() {
        getViewDetail().swapAxes();
        updateUIViewTable();
        updateUISettingsPanel();
        dimensionConfig = null;
        setUnsavedChanges(true);
    }

    public void toggleDrillthrough() {
        setDrillthroughEnabled(!getDrillthroughEnabled());
        updateUIViewTable();
    }

    public void expandAllRows(Integer rowIndex) {
        getViewDetail().checkRows(true, rowIndex);
        updateUIViewTable();
    }

    public void collapseAllRows(Integer rowIndex) {
        getViewDetail().checkRows(false, rowIndex);
        updateUIViewTable();
    }

    public void toggleRowSum() {
        getEntity().toggleRowSum();
        if (getEntity().getAppendRowSum() != RowSumMode.NONE && getViewDetail().isRowsCut()) {
            getViewDetail().calculateAllRows(); // the sum is over every row, not only those shown
        }
        updateUISettingsPanel();
        updateUIViewTable();
    }

    public void onRowSelect(SelectEvent<OlapDataRow> event) {
        // to be overridden by subclasses if needed
    }

    public void onRowUnselect(UnselectEvent<OlapDataRow> event) {
        // to be overridden by subclasses if needed
    }

    public void onToggleSelect(ToggleSelectEvent event) {
        // to be overridden by subclasses if needed
    }

    @Override
    public void close() {
        userSession.redirectToLandingPage();
    }

    @Override
    public List<DimensionConfig> getDimensionConfig() {
        List<DimensionConfig> ret = super.getDimensionConfig();
        // remap filter / usused role after dimension edit.
        for (DimensionConfig dc : ret) {
            if (dc.getDimension() != null && dc.getDimension().getSelectionHandler() != null) {
                dc.getDimension().getSelectionHandler().setChangeCallback((ElementWrapper w) -> {
                    switch (dc.getRole()) {
                    case FILTER, UNUSED -> dc.setRole(remapFilterRole(dc, dc.getRole()));
                    default -> {
                    }
                    }
                });
            }
        }
        return ret;
    }

}

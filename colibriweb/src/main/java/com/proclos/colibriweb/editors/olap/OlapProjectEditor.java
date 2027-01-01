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

import static org.omnifaces.util.Messages.addGlobalError;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.omnifaces.cdi.Param;
import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.PanelManager;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.rules.NamingRules.NameProblem;
import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.ModuleList;
import com.proclos.colibriweb.modules.TableUtil;
import com.proclos.colibriweb.modules.olap.DashboardModule;
import com.proclos.colibriweb.modules.olap.DashboardModule.DashboardList;
import com.proclos.colibriweb.modules.olap.DimensionList;
import com.proclos.colibriweb.modules.olap.OlapConnectionList;
import com.proclos.colibriweb.modules.olap.ViewModule;
import com.proclos.colibriweb.modules.olap.ViewModule.ViewList;
import com.proclos.colibriweb.modules.user.AccountModule;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.CurrentProject;
import com.proclos.colibriweb.system.config.FilterProvider;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Tuple;

import com.proclos.etl.core.util.XMLUtil;
import jakarta.enterprise.context.Dependent;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class OlapProjectEditor extends ConnectionEditor<Project> {

	@Inject
	protected AccountModule accountModule;

	@Inject
	protected ViewModule viewModule;

	@Inject
	protected DashboardModule dashboardModule;

	@Inject
	protected CurrentProject globalProject;

	@Inject
	protected DimensionList dimensionList;

	@Inject
	protected OlapConnectionList connectionList;

	private static final Logger log = LogManager.getLogger(OlapProjectEditor.class);
	private Project shadowProject;
	private CreateDashboardEditor createDashboardEditor = null;
	private ViewList viewList = null;
	private DashboardList dashboardList = null;

	private SelectOneMenuListSelector<ColibriUser> ownerDescriptor = null;
	private PanelManager panelManager;
	private ViewSettingsEditor createViewEditor = null;
	private Map<ManagedDimension, DynamicDimension> wrapperMap = new HashMap<>();

	@Param
	protected Long cid;

	// ---------------------------------------------------------------
	public OlapProjectEditor() {
	}

	public void initialize(ModuleConfig config) {
		super.initialize(config);
		panelManager = new PanelManager();
		panelManager.addPanel(getSettingsEditor());
		panelManager.addPanel(getConnectionPanel());
		panelManager.addPanel(getAttributePanel());
		panelManager.addPanel(getDynamicPanel());
		panelManager.addPanel(getAccessPanel());
		panelManager.setDefaultPanel(getConnectionPanel());

		getSettingsEditor().setCloseCallback(() -> panelManager.onClosePanel(getSettingsEditor()));
		getSettingsEditor().setOpenCallback(() -> panelManager.onOpenPanel(getSettingsEditor()));

		getConnectionPanel().setOpenCallback(() -> panelManager.onOpenPanel(getConnectionPanel()));
		getAttributePanel().setOpenCallback(() -> panelManager.onOpenPanel(getAttributePanel()));
		getAttributePanel().setCloseCallback(() -> {
			panelManager.onClosePanel(getAttributePanel());
			getSelectedSyntheticAttribute().clear();
		});
		getDynamicPanel().setOpenCallback(() -> panelManager.onOpenPanel(getDynamicPanel()));
		getDynamicPanel().setCloseCallback(() -> {
			getSelectedDynamicElement().clear();
			panelManager.onClosePanel(getDynamicPanel());
		});
		getDimensionPanel().setCloseCallback(() -> {
			getSelectedDimension().clear();
		});
		getAccessPanel().setOpenCallback(() -> panelManager.onOpenPanel(getAccessPanel()));
		getAccessPanel().setCloseCallback(() -> {
			getSelectedDimensionAccess().clear();
			panelManager.onClosePanel(getAccessPanel());
		});

		ModuleConfig dimensionConfig = new ModuleConfig();
		dimensionConfig.setName("managedDimensions");
		dimensionConfig.setLabel("Dimensions");
		dimensionConfig.setScope(config.getScope());
		dimensionConfig.getFilters().add(FilterProvider.getActiveFilter());
		dimensionList.initialize(dimensionConfig);
		dimensionList.setSortValue("name");
		dimensionList.setSelectCallback((ManagedDimension d) -> {
			ManagedDimensionUI ui = getSelectedDimension();
			ui.setId(d.getId());
			getDimensionPanel().setPanelExpanded(true);
		});

		ModuleConfig connectionConfig = new ModuleConfig();
		connectionConfig.setName("olapConnections");
		connectionConfig.setLabel("Connections");
		connectionConfig.setScope(config.getScope());
		connectionConfig.getFilters().add(FilterProvider.getActiveFilter());
		connectionList.initialize(connectionConfig);
		connectionList.setSelectCallback((Connection c) -> {
			initConnection(c);
			// a connection made in the ETL scope has no managed dimensions yet: create them on its first selection here, as for the
			// connection selected when the project opens (until 2026-11-17 only that one got them; stage: the second of two
			// connections added in ETL never did)
			if (getDatabase() != null) {
				io.quarkus.narayana.jta.QuarkusTransaction.joiningExisting().run(() -> checkDimensions(c));
				initDimensionList();
			}
		});
		connectionList.setDeleteCallback((Connection connection) -> checkRemoveConnection(connection));
		connectionList.setReorderCallback(this::connectionsReordered);
		selectedDimension.setApplyCallback(() -> setUnsavedChanges(true));
		selectedDimension.setAttributeCallback((ManagedAttribute ma) -> openAttribute(ma));
		selectedDimension.setElementCallback((DynamicElement de) -> editDynamicElement(de));
		selectedDimension.setAccessCallback((DimensionAccess da) -> editDimensionAccess(da));
		selectedDimensionAccess.setApplyCallback((DimensionAccess da, ITreeManager tree, boolean created) -> getSelectedDimension().getDynamicAccessList().setDirty());
		selectedSyntheticAttribute.setApplyCallback((ManagedAttribute ma) -> {
			getSelectedDimension().getAttributeList().setDirty();
		});
		selectedDynamicElement.setApplyCallback((DynamicElement e, ITreeManager tree, boolean created) -> dynamicElementChanged(e, tree, created));
		selectedDimension.getDynamicElementList().setActivateCallback((DynamicElement de) -> dynamicElementStatusChanged(de));
		selectedDimension.getDynamicElementList().setDeactivateCallback((DynamicElement de) -> dynamicElementStatusChanged(de));
		selectedDimension.getDynamicElementList().setDeleteCallback((DynamicElement de) -> checkClose(selectedDynamicElement, de));
		selectedDimension.getAttributeList().setDeleteCallback((ManagedAttribute a) -> checkClose(selectedSyntheticAttribute, a));
	}

	protected void dynamicElementStatusChanged(DynamicElement element) {
		getConnection().getDynamicElementCache().remove(element.getDimension().getDynCacheKey());
	}

	protected void initDimensionList() {
		TransferableContext context = new TransferableContext();
		context.setProject(getPersistedEntity());
		context.setConnection(getConnection());
		dimensionList.setContext(context);
	}

	/**
	 * The connection list saved a new order: this editor's copies of the connections take their new sort order and version, so
	 * that saving the project neither fails on a stale version nor writes the old order back.
	 */
	protected void connectionsReordered(List<Connection> saved) {
		java.util.Map<Long, Connection> byId = new java.util.HashMap<>();
		saved.forEach(c -> byId.put(c.getId(), c));
		List<Connection> copies = new java.util.ArrayList<>(getInstance().getConnections());
		if (selectedConnection != null) {
			copies.add(selectedConnection);
		}
		for (Connection copy : copies) {
			Connection now = copy.getId() != null ? byId.get(copy.getId()) : null;
			if (now != null && copy != now) {
				copy.setSortOrder(now.getSortOrder());
				copy.setVersion(now.getVersion());
			}
		}
	}

	protected void checkRemoveConnection(Connection removed) {
		if (Objects.equals(removed, selectedConnection)) {
			initConnectionList();
		}
	}

	protected void initConnectionList() {
		TransferableContext context = new TransferableContext();
		context.setProject(getPersistedEntity());
		connectionList.setContext(context);
		Connection selectedConnection = null;
		if (!getOlapConnections().isEmpty()) {
			if (cid != null) {
				for (Connection oc : getOlapConnections()) {
					if (oc.isNew() || cid.equals(oc.getId())) {
						selectedConnection = oc;
					}
				}
			}
			if (selectedConnection == null) { // still not found, use first
				selectedConnection = getOlapConnections().get(0);
			}
		}
		if (selectedConnection != null) {
			initConnection(selectedConnection);
			checkDimensions(selectedConnection);
			getConnectionList().getModuleSelection().clear();
			getConnectionList().getModuleSelection().add(selectedConnection);
		} else {
			getSettingsEditor().setPanelExpanded(true);
			getDimensionPanel().setPanelExpanded(false);
		}
	}

	@Override
	public void initEditor() {
		super.initEditor();
		this.shadowProject = getInstance().shallowCopyOf(new Project());
		globalProject.setProject(getInstance());
		getGroupList().setModuleSelection(getEntity().getViewerGroups());
		checkETLReady(getInstance());
		initConnectionList();
		if (getInstance() != null && getInstance().isNew()) {
			getSettingsEditor().setPanelExpanded(true);
		}
	}
	// ---------------------------------------------------------------

	@Override
	public Project getProject() {
		return shadowProject;
	}

	@Override
	public Project getEntity() {
		return getProject();
	}

	@Override
	public Project getPersistedEntity() {
		return getInstance();
	}

	@Override
	protected void cleanUpConnection() {
		super.cleanUpConnection();
		wrapperMap.clear();
	}

	@Override
	public void clear() {
		super.clear();
		createDashboardEditor = null;
		ownerDescriptor = null;
		dimensionList.clearAll();
		connectionList.clearAll();
	}

	public DimensionList getDimensionList() {
		return dimensionList;
	}

	public OlapConnectionList getConnectionList() {
		return connectionList;
	}

	public ModuleList<View> getViewList() {
		if (viewList == null) {
			viewList = viewModule.provideList();
			List<String> invisibleColumns = Arrays.asList("Project", "Connection");
			viewList.getDisplayDescriptors().stream().filter(d -> invisibleColumns.contains(d.getDisplayName())).forEach(d -> d.setVisible(false));
			viewList.setMyDisplay(new TableUtil(viewList.getDisplayDescriptors()));
			viewList.setRequireActiveProject(false);
			TransferableContext context = new TransferableContext();
			context.setProject(getPersistedEntity());
			context.setConnection(getConnection());
			viewList.setContext(context);
			viewList.setSelectCallback((View v) -> {
				redirect(viewModule.open(v.getId(), false));
			});
		}
		return viewList;
	}

	public ModuleList<Dashboard> getDashboardList() {
		if (dashboardList == null) {
			dashboardList = dashboardModule.provideList();
			List<String> invisibleColumns = Arrays.asList("Project", "Connection");
			dashboardList.getDisplayDescriptors().stream().filter(d -> invisibleColumns.contains(d.getDisplayName())).forEach(d -> d.setVisible(false));
			// the project editor's panel is narrower than the fixed column widths: no horizontal scrolling
			dashboardList.getDisplayDescriptors().stream().filter(d -> "Audience".equals(d.getDisplayName())).forEach(d -> d.setWidth("120px"));
			dashboardList.setMyDisplay(new TableUtil(dashboardList.getDisplayDescriptors()));
			dashboardList.setRequireActiveProject(false);
			TransferableContext context = new TransferableContext();
			context.setProject(getPersistedEntity());
			context.setConnection(getConnection());
			dashboardList.setContext(context);
			dashboardList.setSelectCallback((Dashboard d) -> {
				redirect(dashboardModule.open(d.getId(), false));
			});
		}
		return dashboardList;
	}

	public void initConnection(Connection connection) {
		setConnection(connection);
		if (getDatabase() != null) {
			connection.initOlapDimensions();
		}
		initDimensionList();
		viewList = null;
		dashboardList = null;
		createDashboardEditor = null;
		createViewEditor = null;
		globalProject.setConnection(connection);
		getConnectionPanel().setPanelExpanded(true);
		getDimensionPanel().setPanelExpanded(false);
	}
	// -------------------------------------------------------------------------

	/** {@code excludeId}: the connection being edited, null for a new one or a clone. The stored project: getProject() is a copy without an id. */
	private NameProblem connectionNameProblem(String name, Long excludeId) {
		return NamingRules.connectionName(ValidationUtil.entityManager(), getPersistedEntity().getId(), name, excludeId);
	}

	/** The field's validator has checked the name; another window may have taken it since. Says so and returns true then. */
	private boolean refuseTakenName() {
		NameProblem problem = getConnection() == null ? null : connectionNameProblem(getName(), getConnection().getId());
		if (problem == null || problem.kind() != NamingRules.Kind.DUPLICATE) {
			return false;
		}
		addGlobalError("Not saved: another connection of this project is named " + getName().trim() + ".");
		return true;
	}

	/** The suggested name of a new connection: its database's, with a number when the project has a connection of that name. */
	private String freeConnectionName(String database) {
		if (database == null || database.isBlank()) {
			return null;
		}
		String base = database.replaceAll("[.&<>\"']", "_"); // allowed in a database's name, not in a connection's
		String name = base;
		for (int i = 2; connectionNameProblem(name, getConnection().getId()) != null; i++) {
			name = base + " " + i;
		}
		return name;
	}

	public void validateConnectionName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		ValidationUtil.check(connectionNameProblem((String) obj, getConnection().getId()));
	}

	public void validateConnectionClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		ValidationUtil.check(connectionNameProblem((String) obj, null));
	}

	public void validateViewName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		getViewSettingsEditor().validateName(context, component, obj, null);
	}

	public void validateDashboardName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		getCreateDashboardEditor().validateName(context, component, obj, null);
	}

	@Override
	public PanelHelper getSettingsEditor() {
		PanelHelper ret = super.getSettingsEditor();
		return ret;
	}

	@Override
	public void applyChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		super.applyChanges();
		getEntity().getViewerGroups().clear();
		getEntity().getViewerGroups().addAll(HibernateUtil.getManagedReference(getEntityManager(), getGroupList().getModuleSelection()));
		getEntity().shallowCopyOf(getInstance());
		if (getConnection() != null) {
			this.selectedConnection = HibernateUtil.checkMerge(getEntityManager(), getConnection(), getInstance().getConnections());
		}
	}

	@Override
	public void revertChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		this.shadowProject = getInstance().copyOf();
	}

	protected void dynamicElementChanged(DynamicElement de, ITreeManager tree, boolean created) {
		getConnection().getDynamicElementCache().remove(de.getDimension().getDynCacheKey());
		getSelectedDimension().getDynamicElementList().setDirty();
	}

	private synchronized DynamicDimension getWrapper(ManagedDimension md) throws ComponentRuntimeException {
		if (md != null) {
			DynamicDimension w = wrapperMap.get(md);
			if (w == null) {
				w = md.getDynamicDimension(getCurrentUser(), null, false, getConnection().getDynamicElementCache(), null);
				wrapperMap.put(md, w);
			}
			return w;
		}
		return null;
	}

	@Override
	protected DynamicDimension getDynamicDimension(ManagedDimension managedDimension) throws ComponentRuntimeException {
		return getWrapper(managedDimension);
	}

	@Override
	protected DynamicElement createDynamicElement(ManagedDimension dimension) {
		DynamicElement de = getSelectedDynamicElement().createNewInstance((DynamicElement e) -> {
			e.setId(idGenerator.decrementAndGet());
			e.setType(dimension.isTimeDimension() ? DynamicType.TIME : DynamicType.FILTER);
			e.setLevelOpen(dimension.isTimeDimension() ? 0 : 2);
			e.setDimension(dimension);
		});
		return de;
	}

	@Override
	@Transactional
	public void saveChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager em = getEntityManager();
		setInstance(HibernateUtil.checkManaged(em, getInstance()));
		applyChanges();
		if (getSelectedDynamicElement().isManaged()) {
			getSelectedDynamicElement().saveChanges();
		}
		if (getSelectedSyntheticAttribute().isManaged()) {
			getSelectedSyntheticAttribute().saveChanges();
		}
		if (getSelectedDimensionAccess().isManaged()) {
			getSelectedDimensionAccess().saveChanges();
		}
		if (getSelectedDimension().isManaged()) {
			getSelectedDimension().saveChanges();
		}
		getPersistedEntity().preparePersist(em, false);
		setUnsavedChanges(false);
	}

	@Override
	protected String getNumberFormat() {
		return LocaleUtil.DEFAULT_NUMBERFORMAT;
	}

	@Override
	public String getLanguage() {
		return LocaleUtil.getDefaultLanguage();
	}

	// ---------------------------------------------------------------------
	// public CreateViewEditor getCreateViewEditor()
	// ---------------------------------------------------------------------
	// used to create views
	// ---------------------------------------------------------------------
	public ViewSettingsEditor getViewSettingsEditor() {
		if (createViewEditor == null && getConnection() != null) {
			Connection con = getConnection();
			createViewEditor = new ViewSettingsEditor(getInstance(), con);
		}
		return createViewEditor;
	}

	public void setViewSettingsEditor(ViewSettingsEditor editor) {
		this.createViewEditor = editor;
	}

	public CreateDashboardEditor getCreateDashboardEditor() {
		if (createDashboardEditor == null) {
			createDashboardEditor = new CreateDashboardEditor(null, getInstance(), getConnection());
		}
		return createDashboardEditor;
	}

	public void setCreateDashboardEditor(CreateDashboardEditor createDashboardEditor) {
		this.createDashboardEditor = createDashboardEditor;
	}

	@Override
	protected String getDynElementPrefix() {
		return DimensionMetadataUtil.DYNPREFIX; // only global
	}

	@Override
	protected DimensionAccess createDimensionAccess() {
		DimensionAccess da = getSelectedDimensionAccess().createNewInstance((DimensionAccess a) -> {
			a.setId(idGenerator.decrementAndGet());
			a.setType(DynamicType.FILTER);
			a.setDimension(getSelectedDimension().getPersistedEntity());
		});
		return da;
	}

	@Override
	public void editDimensionAccess(DimensionAccess element) {
		DynamicDimension dw = null;
		DimensionAccessUI ui = getSelectedDimensionAccess();
		try {
			if (element == null) {
				element = createDimensionAccess();
				element.setDimension(getSelectedDimension().getPersistedEntity());
				ui.setInstance(element);
			} else {
				ui.setId(element.getId());
			}
			dw = getDynamicDimension(element.getDimension());
			ui.initEditor(dw);
			ui.getPanel().setPanelExpanded(true);
		} catch (ComponentRuntimeException e) {
			log.warn("OlapProjectEditor.editDimensionAccess failed: " + Errors.describe(e), e);
		}
	}

	@Transactional
	public void onDatabaseSelect() {
		Security.instance().checkRestriction(getConnection(), Security.ADMIN);
		// this stores the connection already (checkDimensions), so its name must be free now, not only when it is saved
		if (getName() == null) {
			setName(freeConnectionName(getDatabase()));
		} else if (refuseTakenName()) {
			return;
		}
		applyChanges();
		cleanUpConnection();
		try {
			getConnection().onDatabaseChanged();

		} catch (Exception e) {
			error("Failed to switch to new database", e);
		}
		initConnection(getConnection());
		checkDimensions(getConnection());
		updateUIConnectionPanel();
	}

	@Override
	public Class<Project> getEntityClass() {
		return Project.class;
	}

	@Override
	public void instanceSelected() {
		super.instanceSelected();
		log.info("Project loaded.");
	}

	public List<Connection> getOlapConnections() {
		return getConnectionList().getResults(2);
	}

	public boolean mayCreateView() {
		return security.hasManagePermission() && getConnection() != null;
	}

	@Transactional
	public void saveView() {
		if (security.hasManagePermission()) {
			ViewSettingsEditor editor = getViewSettingsEditor();
			if (editor.getEntity().getName() != null) {
				getEntityManager().persist(editor.getEntity());
				getEntityManager().flush();
				UndoRecorder.created(editor.getEntity());
				redirect("/KJUB/view/edit.xhtml?id=" + editor.getEntity().getId());
				createViewEditor = null;
			}
		}
	}

	@Transactional
	public void saveDashboard() {
		if (security.hasManagePermission()) {
			CreateDashboardEditor editor = getCreateDashboardEditor();
			if (editor.getName() != null) {
				Dashboard newDashboard = new Dashboard();
				editor.applyToDashboard(newDashboard);
				getEntityManager().persist(newDashboard.ensureFilters());
				getEntityManager().persist(newDashboard);
				getEntityManager().flush();
				UndoRecorder.created(newDashboard);
				redirect("/KJUB/dashboard/edit.xhtml?id=" + newDashboard.getId());
				createDashboardEditor = null;
			}
		}
	}

	public void createNewConnection() {
		setDatabase(null);
		Connection connection = new Connection();
		connection.setProject(getPersistedEntity());
		connection.setdType(ComponentTypes.CONNECTION);
		connection.setType(Connection.OLAPCONNECTIONTYPE);
		setDatabasesAvailable(calculateAvailableDatabases(createConnectionXML(null)));
		initConnection(connection);
		connectionList.setDirty();
		updateUIConnectionPanel();
	}

	protected List<String> getOwnershipRoles() {
		return Arrays.asList(config.getScope().getCustomerAdminRole(), config.getScope().getAdminRole());
	}

	@Override
	@Transactional
	public String persist() {
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		if (refuseTakenName()) {
			return null;
		}
		try {
			saveChanges();
			String outcome = super.persist();
			checkETLReady(getInstance()); // a new project has its name now: register it with the ETL backend
			return outcome;
		} finally {
			globalProject.setProject(getInstance());
		}
	}

	public SelectOneMenuListSelector<ColibriUser> getOwnerDescriptor() {
		if (ownerDescriptor == null) {
			List<ColibriUser> sel = new ArrayList<ColibriUser>();
			if (getEntity().getCreator() != null) {
				sel.add(getEntity().getCreator());
			}
			List<ColibriUser> all = new ArrayList<ColibriUser>();
			for (ColibriUser user : accountModule.getList().getMasterData()) {
				if (user != null) {
					all.add(user);
				}
			}
			if (!all.containsAll(sel)) {
				all.addAll(sel);
			}
			Collections.sort(all, Comparator.comparing(ColibriUser::getCompleteName));
			ownerDescriptor = new SelectOneMenuListSelector<ColibriUser>(sel, all);
		}
		return ownerDescriptor;
	}

	public void setOwnerDescriptor(SelectOneMenuListSelector<ColibriUser> ownerDescriptor) {
		this.ownerDescriptor = ownerDescriptor;
	}

	@Transactional
	public void cloneConnection() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		try {
			UndoRecorder.off(); // with its dimensions and their content: the clone is deleted instead
			EntityManager manager = getEntityManager();
			Connection persistentConnection = manager.find(Connection.class, getConnection().getId());
			manager.refresh(persistentConnection); // we want fresh copy from db
			Connection connection = persistentConnection.copyOf();
			connection.setName(getCloneName());
			connection.setId(null);
			try { // the name in its XML too, as the API's clone
				Element xml = XMLUtil.stringTojdom(connection.getComponentXML());
				xml.setAttribute("name", connection.getName());
				connection.setComponentXML(XMLUtil.jdomToString(xml));
			} catch (Exception e) {
				throw new IllegalStateException("Connection " + persistentConnection.getName() + " not cloned: " + Errors.describe(e), e);
			}
			connection.preparePersist(manager);
			manager.flush();
			initConnection(connection);
			PrimeFaces.current().executeScript("PF('cloneConnectionPanel').hide();");
			getConnectionList().setDirty();
			updateUISettingsPanel();
		} finally {
			setCloneName(null);
		}
	}

	@Override
	public boolean isManaged() {
		return super.isManaged() && getEntity() != null;
	}

	@Override
	public void applyDimensionEditor() {
	}

	@Override
	public void close() {
		userSession.redirectToLandingPage();
	}

}

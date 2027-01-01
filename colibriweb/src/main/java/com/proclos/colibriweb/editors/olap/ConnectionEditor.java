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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.primefaces.PrimeFaces;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.editors.BaseEditor;
import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.etl.IEntityEditor;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.user.GroupModule;
import com.proclos.colibriweb.modules.user.GroupModule.GroupList;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.FilterProvider;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.ContextUtil;
import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.ConnectionFactory;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

public abstract class ConnectionEditor<T extends BaseEntity> extends BaseEditor<T> implements IEntityEditor<T> {

	protected static final Logger log = LogManager.getLogger(ConnectionEditor.class);

	@Inject
	protected ManagedDimensionUI selectedDimension;

	@Inject
	protected DynamicElementUI selectedDynamicElement;

	@Inject
	protected DimensionAccessUI selectedDimensionAccess;

	@Inject
	protected ManagedAttributeUI selectedSyntheticAttribute;

	@Inject
	protected GroupModule groupModule;

	@Inject
	protected ManagedAttributeInitService managedAttributeInitService;

	private PanelHelper connectionPanel = null;
	private PanelHelper dimensionPanel = null;
	private PanelHelper dynamicPanel = null;
	private PanelHelper attributePanel = null;
	private PanelHelper accessPanel = null;

	protected Connection selectedConnection = null;
	protected ModuleConfig config;

	// --------------------
	private String name;

	private String description;
	private String database;
	private List<String> databasesAvailable = new ArrayList<>();

	private Map<ManagedDimension, TreeNode<Object>> dimMap = new HashMap<ManagedDimension, TreeNode<Object>>();

	private boolean showSystem = false;
	private T shadowEntity;
	private GroupList groupList;
	protected String cloneName;

	protected AtomicLong idGenerator = new AtomicLong(0l);
	// -----

	// ---------------------------------------------------------------
	public ConnectionEditor() {
	}

	protected void initialize(ModuleConfig config) {
		this.config = config;
		super.initialize();
		selectedSyntheticAttribute.setPanel(getAttributePanel());
		selectedDimensionAccess.setPanel(getAccessPanel());
		selectedDynamicElement.setPanel(getDynamicPanel());
	}

	public ModuleConfig getConfig() {
		return config;
	}

	protected void checkClose(IEntityEditor<?> editor, IBaseEntity entity) {
		if (Objects.equals(editor.getId(), entity.getId())) {
			editor.close();
		}
	}

	public GroupList getGroupList() {
		if (groupList == null) {
			groupList = groupModule.provideList();
			ModuleConfig groupConfig = new ModuleConfig();
			groupConfig.setName("group");
			groupConfig.setLabel("Group");
			groupConfig.setScope(userSession.getCurrentScope());
			groupList.initialize(groupConfig);
			groupConfig.getFilters().add(FilterProvider.getSelectedFilter(() -> groupList.getSelectedIdsFilter()));
			groupList.setSortValue("name");
		}
		return groupList;
	}

	// ---------------------------------------------------------------

	public Connection getConnection() {
		return selectedConnection;
	}

	private String getOlapTempName() {
		return "#__TEMP__#" + System.currentTimeMillis();
	}

	protected void cleanUpConnection() {
		selectedDimension.clear();
		selectedDimensionAccess.clear();
		selectedDynamicElement.clear();
		selectedSyntheticAttribute.clear();
		dimMap.clear();
	}

	@Override
	public void clear() {
		super.clear();
		cleanUpConnection();
	}

	public void setConnection(Connection selectedConnection) {
		this.selectedConnection = selectedConnection;
		if (selectedConnection != null) {
			this.name = selectedConnection.getName();
			this.description = selectedConnection.getDescription();
			if (selectedConnection.getComponentXML() != null) { // existing connection
				this.database = null;
				Element xml = null;
				try (IContext c = ContextUtil.createDefaultExecutionContext(selectedConnection.getProject().getName())) {
					xml = ConnectionFactory.getInstance().resolveExternalConnection(c, XMLUtil.stringTojdom(selectedConnection.getComponentXML()));
					this.database = xml.getChildText(selectedConnection.catalogOption());
				} catch (Exception e) {
					log.warn("Unable to parse connection " + selectedConnection.getName() + ": " + Errors.describe(e), Errors.internal(e));
				}
				this.description = selectedConnection.getDescription();
				this.databasesAvailable = calculateAvailableDatabases(null);
			}
		}
		cleanUpConnection();
	}

	public boolean databasePresent() {
		return database != null && databasesAvailable != null && databasesAvailable.contains(database);
	}

	@Transactional
	protected void checkDimensions(Connection connection) {
		try {
			if (connection.isOlap() && connection.getDatabase() == null) {
				warn("Database " + connection.getDatabaseName() + " of connection " + connection.getName()
						+ " doesn't exist on the OLAP server: the connection has no dimensions. Choose another database or load it first.");
				return;
			}
		} catch (Exception e) {
			warn("Database " + connection.getDatabaseName() + " of connection " + connection.getName() + " can't be opened: " + e.getMessage());
			return;
		}
		HibernateUtil.checkMerge(getEntityManager(), connection);
		Map<String, ManagedDimension> existing = connection.getDimensions().stream().collect(Collectors.toMap(ManagedDimension::getName, Function.identity()));
		List<ManagedDimension> newDimensions = new ArrayList<>();
		try {
			for (IDimension d : connection.getDatabase().getDimensions(false)) {
				ManagedDimension md = existing.remove(d.getName());
				if (md == null) {
					md = connection.getDimensionByName(d.getName(), true);
					getEntityManager().persist(md);
					newDimensions.add(md);
				}
			}
			for (ManagedDimension md : existing.values()) { // deactivate all not present any more
				md.setActive(false);
			}
			connection.getDimensions().addAll(newDimensions);
			getEntityManager().flush();
		} catch (Exception e) {
			log.error("Failed to retrieve dimensions: " + Errors.describe(e), Errors.internal(e));
		}
	}

	// ---------------------------------------------------------------
	public abstract Project getProject();

	// ---------------------------------------------------------------

	public PanelHelper getDimensionPanel() {
		if (dimensionPanel == null) {
			dimensionPanel = new PanelHelper(false, null, "dimensionPanel", "dimensionPanel");
		}
		return dimensionPanel;
	}

	public void setDimensionPanel(PanelHelper dimensionPanel) {
		this.dimensionPanel = dimensionPanel;
	}

	public ManagedDimensionUI getSelectedDimension() {
		return selectedDimension;
	}

	public PanelHelper getAccessPanel() {
		if (accessPanel == null) {
			accessPanel = new PanelHelper(false, null, "accessPanel", "accessPanel");
		}
		return accessPanel;
	}

	public void setAccessPanel(PanelHelper accessPanel) {
		this.accessPanel = accessPanel;
	}

	public PanelHelper getDynamicPanel() {
		if (dynamicPanel == null) {
			dynamicPanel = new PanelHelper(false, null, "dynamicPanel", "dynamicPanel");
		}
		return dynamicPanel;
	}

	public void setDynamicPanel(PanelHelper dynamicPanel) {
		this.dynamicPanel = dynamicPanel;
	}

	public DynamicElementUI getSelectedDynamicElement() {
		return selectedDynamicElement;
	}

	protected abstract DynamicElement createDynamicElement(ManagedDimension dimension);

	@Transactional
	public void loadDynamicElement(Long id) {
		DynamicElement element = getEntityManager().find(DynamicElement.class, id);
		element.initialize(2);
		editDynamicElement(element);
	}

	public void editDynamicElement(DynamicElement element) {
		DynamicElementUI ui = getSelectedDynamicElement();
		DynamicDimension dw = null;
		try {
			if (element == null) {
				element = createDynamicElement(getSelectedDimension().getPersistedEntity());
			}
			if (element.isNew()) {
				ui.setInstance(element);
				ui.instanceSelected();
			} else {
				ui.setId(element.getId());
			}
			dw = getDynamicDimension(element.getDimension());
			ui.initEditor(dw);
			ui.getPanel().setPanelExpanded(true);
		} catch (ComponentRuntimeException e) {
			log.warn("ConnectionEditor.editDynamicElement failed: " + Errors.describe(e), e);
		}
	}

	public DimensionAccessUI getSelectedDimensionAccess() {
		return selectedDimensionAccess;
	}

	protected abstract DimensionAccess createDimensionAccess();

	protected abstract void editDimensionAccess(DimensionAccess element);

	public PanelHelper getConnectionPanel() {
		if (connectionPanel == null) {
			connectionPanel = new PanelHelper(false, null, "connectionPanel", "connectionPanel");
		}
		return connectionPanel;
	}

	public void setConnectionPanel(PanelHelper connectionPanel) {
		this.connectionPanel = connectionPanel;
	}

	public void openAttribute(ManagedAttribute ma) {
		ManagedAttributeUI ui = getSelectedSyntheticAttribute();
		if (ma == null) {
			ManagedAttribute newMa = new ManagedAttribute();
			ManagedDimension selected = selectedDimension.getPersistedEntity();
			ManagedDimension dimension = null;
			if (selected != null && !selected.isNew()) {
				dimension = managedAttributeInitService.loadInitializedDimension(selected.getId());
			}
			if (dimension == null && selected != null) {
				dimension = HibernateUtil.getManagedReference(entityManager, selected);
				dimension.initialize(2);
			}
			newMa.setDimension(dimension);
			ui.setInstance(newMa);
			ui.instanceSelected();

		} else {
			ui.setId(ma.getId());
			// need to init treemodel for some reason (probable transaction related) here. Will hang, when invoked via xhtml. Investigate later.
			// ui.getTreeModel();
		}
		getAttributePanel().setPanelExpanded(true);

	}

	public PanelHelper getAttributePanel() {
		if (attributePanel == null) {
			attributePanel = new PanelHelper(false, null, "attributePanel", "attributePanel");
		}
		return attributePanel;
	}

	public void setAttributePanel(PanelHelper attributePanel) {
		this.attributePanel = attributePanel;
	}

	public ManagedAttributeUI getSelectedSyntheticAttribute() {
		return selectedSyntheticAttribute;
	}

	public void setSelectedSyntheticAttribute(ManagedAttributeUI selectedSyntheticAttribute) {
		this.selectedSyntheticAttribute = selectedSyntheticAttribute;
	}

	protected abstract DynamicDimension getDynamicDimension(ManagedDimension managedDimension) throws ComponentRuntimeException;

	protected abstract String getNumberFormat();

	protected abstract String getLanguage();

	protected abstract String getDynElementPrefix();

	public abstract void applyDimensionEditor();

	public void checkInvalidCharacters(String name) throws ValidatorException {
		ValidationUtil.checkInvalidETLCharacters(name);
	}

	public List<ICube> getAvailableCubes() {
		List<ICube> allCubes = null;
		List<ICube> cubes = new ArrayList<>();

		if (getConnection() != null && getConnection().getDatabaseName() != null) {
			try {
				IDatabase db = getConnection().getDatabase();
				if (db != null) {
					allCubes = Arrays.asList(db.getCubes());
					cubes = new ArrayList<>();
					Set<ICube.CubeType> allowedTypes = new HashSet<>();
					allowedTypes.add(ICube.CubeType.CUBE_NORMAL);
					for (ICube c : allCubes) {
						if (allowedTypes.contains(c.getType())) {
							cubes.add(c);
						}
					}
				}
			} catch (Exception e) {
				log.warn("Cubes not listed: " + Errors.describe(e), e);
			}
		}
		return cubes;
	}

	public String getAvailableCubesInfo() {
		String result = getAvailableCubes().stream().map(c -> c.getName()).collect(Collectors.joining(","));
		return result.isEmpty() ? "none" : result;
	}

	private List<String> parseDatabases(IProcessor metadata) throws ComponentRuntimeException {
		String column = "name";
		Row row = metadata.current();
		List<String> headerList = new ArrayList<String>();
		for (String h : row.getColumnNames()) {
			headerList.add(h.toLowerCase());
		}
		int index = headerList.indexOf(column.toLowerCase());
		if (index == -1) {
			index = headerList.indexOf(column.toLowerCase().replace("_", "")); // fix for some relational metadata
		}
		if (index != -1) {
			return metadata.getColumnValues(index);
		} else {
			log.warn("Column " + column + " is no metadata column.");
			return new ArrayList<>();
		}
	}

	public List<String> calculateAvailableDatabases(Element xml) {
		boolean isTemp = xml != null;
		List<String> result = new ArrayList<>();
		try {
			IConnection etlConnection = null;
			if (isTemp) {
				if (getProject() == null) { // project not yet set
					return null;
				}
				etlConnection = ContextUtil.createEtlOlapConnection(getProject().getName(), xml);
			} else {
				etlConnection = getConnection().getEtlOlapConnection();
			}
			Properties properties = new Properties();
			properties.setProperty("selector", "database");
			properties.setProperty("mask", "100");
			try {
				result = parseDatabases(etlConnection.getMetadata(properties));
			} finally {
				if (isTemp) { // a connection made for this question only: an external server's session ends here
					etlConnection.keep(false);
					etlConnection.close();
				}
			}
		} catch (Exception e) {
			log.error("Unable to connect to OLAP server: " + Errors.describe(e), Errors.internal(e));
		}
		return result;
	}

	protected Element createConnectionXML(String elementName) {
		if (elementName == null) {
			elementName = getOlapTempName();
		}
		Element xml = new Element(ITypes.Components.connection.toString());
		xml.setAttribute("name", elementName);
		xml.setAttribute("type", Connection.OLAPCONNECTIONTYPE);
		Element database = new Element("database");
		xml.addContent(database);
		database.setText(this.database);
		Element comment = new Element("comment");
		xml.addContent(comment);
		comment.setText("generated");
		return xml;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public String getDatabase() {
		return database;
	}

	public void setDatabase(String database) {
		this.database = database;
	}

	public List<String> getDatabasesAvailable() {
		return databasesAvailable;
	}

	public void setDatabasesAvailable(List<String> databasesAvailable) {
		this.databasesAvailable = databasesAvailable;
	}

	public List<ManagedDimension> getDimensions() {
		return getConnection().getDimensions();
	}

	@Override
	public void applyChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		if (getConnection() != null && Security.instance().hasPermission(getConnection(), Security.ADMIN)) {
			getConnection().setName(getName());
			getConnection().setDescription(getDescription());
			try {
				Element xml = getConnection().getComponentXML() == null ? null : XMLUtil.stringTojdom(getConnection().getComponentXML());
				if (xml != null && !Boolean.parseBoolean(xml.getAttributeValue("external"))) {
					// a stored connection keeps everything KJUB doesn't edit (an external server's type and server settings,
					// options set in the ETL part); KJUB sets its name and its database. A reference to another project's
					// connection (external="true") is written anew, as before
					xml.setAttribute("name", getConnection().getName());
					String option = getConnection().catalogOption();
					Element catalog = xml.getChild(option, xml.getNamespace());
					if (catalog == null) {
						catalog = new Element(option, xml.getNamespace());
						xml.addContent(catalog);
					}
					catalog.setText(this.database);
				} else {
					xml = createConnectionXML(getConnection().getName());
				}
				getConnection().setComponentXML(XMLUtil.jdomToString(xml));
			} catch (Exception e) {
				log.warn("Unable to update connection " + getConnection().getName() + ": " + Errors.describe(e), Errors.internal(e));
			}
		}
	}

	@Override
	public T getPersistedEntity() {
		return getInstance();
	}

	@Override
	public T getEntity() {
		return getShadowEntity();
	}

	protected T getShadowEntity() {
		return shadowEntity;
	}

	protected void setShadowEntity(T shadowEntity) {
		this.shadowEntity = shadowEntity;
	}

	public void setIdGenerator(AtomicLong idGenerator) {
		this.idGenerator = idGenerator;
	}

	public void updateUIConnectionPanel() {
		// setUnsavedChanges(true) calls this from many unrelated actions (including
		// during initial project load, e.g. via f:viewAction), while the connection
		// panel -- closed by default -- has nothing on the client worth refreshing.
		// PrimeFaces logs a "component can not be resolved" warning for an update()
		// issued outside of an active ajax update cycle for that id, which an
		// unconditional call here hits every time the panel happens to be closed.
		if (Boolean.TRUE.equals(getConnectionPanel().getExpanded())) {
			PrimeFaces.current().ajax().update("connectionPanel");
		}
	}

	public void updateUISettingsPanel() {
		PrimeFaces.current().ajax().update("settingsPanel");
	}

	public void updateUIDimensionPanel() {
		// only update left side of panel - not the selection, which may be unapplied
		PrimeFaces.current().ajax().update("dimensionPanel");
	}

	@Override
	public void setUnsavedChanges(boolean unsavedChanges) {
		super.setUnsavedChanges(unsavedChanges);
		if (unsavedChanges) {
			updateUISettingsPanel();
			updateUIConnectionPanel();
		}
	}

	public String getCloneName() {
		if (cloneName == null) {
			cloneName = getConnection().getName() + "-clone";
		}
		return cloneName;
	}

	public void setCloneName(String cloneName) {
		this.cloneName = cloneName;
	}

	/** Stores a copy of the element, in the same View if it is a View's own: then the copy is a change of that View. */
	public static DynamicElement cloneElement(EntityManager manager, Long id, String name) {
		DynamicElement persistentElement = manager.find(DynamicElement.class, id);
		manager.refresh(persistentElement); // we want fresh copy from db
		DynamicElement element = persistentElement.copyOf();
		element.setName(name);
		element.setId(null);
		UndoRecorder.touch(element.getView()); // before the copy is written: it is part of the View (none for a global element)
		manager.persist(element);
		manager.flush();
		UndoRecorder.created(element);
		return element;
	}

	@Transactional
	public void cloneDynamicElement() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		try {
			EntityManager manager = getEntityManager();
			DynamicElement element = cloneElement(manager, getSelectedDynamicElement().getId(), getSelectedDynamicElement().getCloneName());
			getSelectedDynamicElement().setId(element.getId());
			getSelectedDynamicElement().invalidateLocalCache(element);
			getSelectedDimension().getDynamicElementList().setDirty();
			updateUIDimensionPanel();
			getDynamicPanel().updateContent();
			PrimeFaces.current().executeScript("PF('cloneElementPanel').hide();");
		} finally {
			getSelectedDynamicElement().setCloneName(null);
		}
	}

	@Transactional
	public void cloneSyntheticAttribute() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		try {
			EntityManager manager = getEntityManager();
			ManagedAttribute persistentAttribute = manager.find(ManagedAttribute.class, getSelectedSyntheticAttribute().getId());
			manager.refresh(persistentAttribute); // we want fresh copy from db
			ManagedAttribute attribute = persistentAttribute.copyOf();
			attribute.setName(getSelectedSyntheticAttribute().getCloneName());
			attribute.setId(null);
			manager.persist(attribute);
			manager.flush();
			UndoRecorder.created(attribute);
			getSelectedSyntheticAttribute().setId(attribute.getId());
			getSelectedDimension().getAttributeList().setDirty();
			updateUIDimensionPanel();
			getAttributePanel().updateContent();
			PrimeFaces.current().executeScript("PF('cloneAttributePanel').hide();");
		} finally {
			getSelectedSyntheticAttribute().setCloneName(null);
		}
	}

	public String getSaveStateFilter() {
		return hasUnsavedChanges() ? "background-color:var(--primary-color);color:yellow;border-radius: 8px;" : "";
	}

	public String open(Long id) {
		return config.getPath() + "/edit.xhtml?id=" + id + "&faces-redirect=true";
	}

}

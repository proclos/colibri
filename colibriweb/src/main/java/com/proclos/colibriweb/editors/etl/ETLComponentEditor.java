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

package com.proclos.colibriweb.editors.etl;

import static org.omnifaces.util.Messages.createError;

import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;

import javax.swing.SwingConstants;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.jdom2.Text;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.omnifaces.model.tree.ListTreeModel;
import org.omnifaces.model.tree.TreeModel;
import org.primefaces.PrimeFaces;
import org.primefaces.extensions.model.monacoeditor.ETheme;
import org.primefaces.extensions.model.monacoeditor.EditorOptions;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.editors.BaseEditorETL;
import com.proclos.colibriweb.editors.ComponentTreeFilterable;
import com.proclos.colibriweb.editors.IETLEditor;
import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.TreeFilterGroup;
import com.proclos.colibriweb.editors.etl.UIComponentController.ProxyNode;
import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Extract;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.etl.ETLDataUtil;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.etl.CloneHelper;
import com.proclos.colibriweb.modules.etl.ComponentFinder;
import com.proclos.colibriweb.modules.etl.ComponentModule;
import com.proclos.colibriweb.modules.etl.VariableModule;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.ContextUtil;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.scriptapi.APIExtender;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.etl.core.util.svg.GraphManager;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

public abstract class ETLComponentEditor<T extends Component> extends BaseEditorETL<T> implements IUIEntityEditor<T>, IETLEditor {

	protected class TypeSelectItem extends SelectItem {
		private static final long serialVersionUID = 1679457940455202308L;

		public TypeSelectItem(String value, String label) {
			super(value, label);
		}

		public String getValue() {
			return (String) super.getValue();
		}

		@Override
		public String toString() {
			return getLabel();
		}
	}

	private class ConnectionEditComponent extends EditComponent<ComponentProxy> {
		private Component instance;

		public ConnectionEditComponent(List<ComponentProxy> items, Integer minItems, Integer maxItems, Component instance) {
			super(items, ComponentProxy.class, minItems, maxItems);
			this.instance = instance;
		}

		@Override
		public ComponentProxy createNewItem() {
			ComponentProxy item = super.createNewItem();
			UIComponentModel.UIFieldValue v = analyzer.createConnection();
			if (availableConnections != null && !availableConnections.isEmpty()) {
				item.setSelectionRoot(availableConnections);
				item.setSelection(availableConnections.get(0));
				item.init(v, () -> connectionSelectionChanged(item));
				instance.setConnection((Connection) availableConnections.get(0));
			}
			return item;
		}

		@Override
		public void delete(int index) {
			ComponentProxy item = getItems().get(index);
			super.delete(index);
			item.getField().deleteChild(item.getField());
			instance.setConnection(null);
		}
	}

	private class SourcesEditComponent extends EditComponent<ComponentProxy> {

		private Component instance;

		public SourcesEditComponent(List<ComponentProxy> items, Integer minItems, Integer maxItems, Component instance) {
			super(items, ComponentProxy.class, minItems, maxItems);
			this.setMayMove(true);
			this.instance = instance;
		}

		@Override
		public ComponentProxy createNewItem() {
			ComponentProxy item = super.createNewItem();
			UIComponentModel.UIFieldValue v = analyzer.createSource();
			if (availableSources != null && !availableSources.isEmpty()) {
				item.setSelectionRoot(availableSources);
				item.setSelection(availableSources.get(0));
				item.init(v, () -> sourceSelectionChanged(item));
				handleSpecialSourceAttributes(item);
				instance.getSources().add(availableSources.get(0));
			}
			return item;
		}

		@Override
		public void delete(int index) {
			ComponentProxy item = getItems().get(index);
			super.delete(index);
			if (item != null) {
				item.getField().getParent().deleteChild(item.getField());
				instance.getSources().remove(item.getSelection());
			}
		}

		@Override
		public void moveUp(ComponentProxy item) {
			super.moveUp(item);
			UIComponentModel.UIFieldValue v = item.getField();
			v.getParent().moveUp(v);
		}

		@Override
		public void moveDown(ComponentProxy item) {
			super.moveDown(item);
			UIComponentModel.UIFieldValue v = item.getField();
			v.getParent().moveDown(v);
		}
	}

	@Inject
	com.proclos.colibriweb.mcp.EtlReference etlReference;

	@Inject
	protected VariableModule variableModule;

	@Inject
	protected CloneHelper cloneHelper;

	@Inject
	protected UIComponentController componentController;

	@Inject
	protected ComponentFinder componentFinder;

	private T shadowEntity;
	private PanelHelper previewPanel = null;
	private Map<String, List<Component>> dependantsMap = new HashMap<>();
	private String flowGraphXML = null;
	private IEditComponent<ComponentProxy> sourcesEditComponent;
	private IEditComponent<ComponentProxy> connectionEditComponent;
	protected UIComponentModel analyzer;
	private List<Component> availableConnections;
	private List<Component> allConnections;
	protected List<Component> availableSources;
	private List<Component> allSources;

	private boolean xmlMode = false;
	private TreeModel<ProxyNode> rootNode;
	private boolean fromScratch = false;
	private boolean actionsActive;

	private SelectOneMenuListSelector<TypeSelectItem> typeSelector = null;

	private Function<Long, Boolean> deleteFunction;
	private EditorOptions editorOptions = new EditorOptions();

	public ETLComponentEditor() {
		String additionalUpdate = getSettingsPanel().getPanelPath() + ":tools";
		getSettingsEditor().setCloseCallback(() -> getLogPanel().setPanelExpanded(false));
		getPreviewPanel().setCloseCallback(() -> {
			getFlowGraphPanel().setPanelExpanded(true);
			getSettingsEditor().setPanelExpanded(true);
		});
		getPreviewPanel().setOpenCallback(() -> getFlowGraphPanel().setPanelExpanded(false));
		getFlowGraphPanel().setOpenCallback(() -> getPreviewPanel().setPanelExpanded(false));
		getLogPanel().setPanelExpanded(false);
		getLogPanel().setOpenCallback(() -> getSettingsEditor().updateContent());
		getLogPanel().setCloseCallback(() -> getSettingsEditor().updateContent());
		getSettingsEditor().addUpdate(additionalUpdate);
		getLogPanel().addUpdate(additionalUpdate);
		getFlowGraphPanel().addUpdate(additionalUpdate);
	}

	@Override
	public void initEditor() {
		super.initEditor();
		try {
			resetEditor(); // handle for implementing classes
			if (shadowEntity == null) {
				shadowEntity = provideShadowEntity(getPersistedEntity());
			}
			rootNode = new ListTreeModel<>();
			analyzer = initComponentFromXML(getEntity()); // create analyzer and populate
			shadowEntity.setAnalyzer(analyzer);
			// calculate available components
			calculateAvailableConnections(
					ComponentFactory.getInstance().getComponentDescriptor(getEntity().getType(), ETLLocatorUtil.getManagerName(getEntity().getdType())));
			calculateAvailableSources();
			initEditComponents();
			componentController.configure(analyzer.getUIFieldValueRoot(), this, rootNode);
			analyzer.setController(componentController);
			processExtraComponents();
			analyzer.initModel(getEntity().getCode() == null); // check model constraints based on available editors
			analyzer.getController().init(); // now init controller and build ui tree
			setDataUtil(new ETLDataUtil(userSession.getCurrentUser(), getGlobalVariables()));
			editorOptions.setLanguage("xml");
			editorOptions.setTheme(ETheme.VS);
			cloneHelper.setComponent(shadowEntity);
			checkETLReady();
			generateFlowGraph();
			globalProject.setProject(getInstance().getProject());
		} catch (Exception e) {
			error("Component not opened", e);
		}
	}

	protected void processExtraComponents() {
		// to be implemented by subclasses
	}

	protected boolean checkETLReady() {
		try {
			if (getConfigManager().findElement(getLocator()) == null) {
				addToBackend(getConfigManager(), false);
			}
			return true;
		} catch (Exception e) {
			log.error(e);
			return false;
		}
	}

	protected void initEditComponents() {
		// provide special editors based on available components
		initSourcesEditComponent();
		initConnectionEditComponent();
	}

	@Override
	public T getEntity() {
		return shadowEntity;
	}

	@Override
	public T getPersistedEntity() {
		return getInstance();
	}

	public void updateCodeFromModel(Element xml) {
		try {
			StringBuffer buffer = new StringBuffer();
			for (Element e : xml.getChildren()) {
				XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true));
				buffer.append(outputter.outputString(e) + "\n");
			}
			getEntity().setCode(buffer.toString());
		} catch (Exception e) {
			error(Messages.message("etl.update.failed"), e);
		}
	}

	protected abstract void copyToEntity(T entity);

	protected abstract T provideShadowEntity(T entity);

	public String getComponentTypeName(int dType) {
		return ETLLocatorUtil.getComponentTypeName(dType);
	}

	/**
	 * The section of the component reference (resource/doc/etl-components, shipped at /docs/) that describes the
	 * edited component's type: the page the reference describes it on (its group's, or a page the build added, as the
	 * private part's), and the type's heading as anchor.
	 */
	public String getHelpUrl() {
		String group = ETLLocatorUtil.getManagerName(getComponentType(), false);
		if (group == null) {
			return "/docs/etl-components/index.html";
		}
		String type = getEntity() != null ? getEntity().getType() : null;
		String page = type == null || type.isBlank() ? null : etlReference.pageOf(group + "/" + type);
		String url = "/docs/etl-components/" + (page != null ? page : group) + ".html";
		return type == null || type.isBlank() ? url : url + "#" + type.toLowerCase(Locale.ROOT);
	}

	public void updateXML() {
		Security.instance().checkRestriction(getEntity(), Security.EDIT);
		Element root = new Element(ETLLocatorUtil.getComponentTypeName(getEntity().getdType()));
		root.setAttribute("name", getEntity().getName());
		root.setAttribute("type", getEntity().getType());
		if (isExternal()) {
			root.setAttribute("external", "true"); // mark as external
		}
		String newXML = "<root>" + getEntity().getCode() + "</root>";
		try {
			Element e = XMLUtil.stringTojdom(newXML);
			root.addContent(e.cloneContent());
			newXML = XMLUtil.jdomToString(root, Format.getPrettyFormat().setOmitDeclaration(true));
			try (IContext c = ContextUtil.createDefaultExecutionContext(getEntity().getProject().getName())) {
				c.getConfigManager().setValidateOnCreation(true); // force validation
				c.getConfigManager().getProjectManager().clear(); // clear project cache to enforce validation
				getEntity().setComponentXML(newXML);
				getEntity().setAnalyzer(null); // force new
				initEditor();
				addToBackend(getConfigManager(), true);
			}
		} catch (Exception e) {
			error(Messages.message("etl.update.failed"), e);
		} finally {
			PrimeFaces.current().ajax().update("settingsPanel");
			PrimeFaces.current().ajax().update("settingsEditor");
			PrimeFaces.current().ajax().update("flowGraph");
		}
	}

	@Override
	public void applyChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		String newXML = generateXMLString();
		if (newXML == null) {
			return; // the error is shown; the stored XML stays
		}
		if (isXmlMode()) {
			updateXML();
		} else {
			getEntity().setComponentXML(newXML);
		}
		copyToEntity(getPersistedEntity());
		info("Changes applied.");
		setExplorerTree(null); // refresh explorer tree and filter
		setUnsavedChanges(true);
	}

	@Override
	public void saveChanges() {
		getEntityManager().clear();
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager em = getEntityManager();
		setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
		applyChanges();
		addToBackend(getConfigManager(), false);
		setUnsavedChanges(false);
	}

	@Override
	public void revertChanges() {

	}

	public boolean isExternal() { // to be overridden by subclasses
		return false;
	}

	public void setExternal(boolean external) { // to be overridden by subclasses
	}

	protected ConfigManager getConfigManager() {
		try {
			return ConfigManager.getInstance();
		} catch (ConfigurationException e) {
			return null; // should never happen, since exception is thrown only at initialization
		}
	}

	protected Collection<ComponentTreeFilterable> getLinkedComponents(String scope) {
		List<ComponentTreeFilterable> result = new ArrayList<>();
		for (Component c : getDirectDependants(scope)) {
			result.add(new ComponentTreeFilterable(c, false));
		}
		for (Component c : getDirectDependencies(scope)) {
			result.add(new ComponentTreeFilterable(c, true));
		}
		return result;
	}

	// ---------------------------------------------------------------
	// backendCode for ETL-Pages
	// ---------------------------------------------------------------
	@Override
	public void buildExplorerTree(TreeNode<ITreeFilterable> old) {

		// --- build TreeNode<Object> ----------------------------------------
		setExplorerTree(new DefaultTreeNode<>("root", null, null));
		getExplorerTree().setExpanded(true);
		String ft = "folder";
		TreeNode<ITreeFilterable> connections = new DefaultTreeNode<>(ft, new TreeFilterGroup(ft, "Connections"), getExplorerTree());
		connections.setExpanded(true);
		TreeNode<ITreeFilterable> extracts = new DefaultTreeNode<>(ft, new TreeFilterGroup(ft, "Extracts"), getExplorerTree());
		extracts.setExpanded(true);
		TreeNode<ITreeFilterable> transforms = new DefaultTreeNode<>(ft, new TreeFilterGroup(ft, "Transforms"), getExplorerTree());
		transforms.setExpanded(true);
		TreeNode<ITreeFilterable> loads = new DefaultTreeNode<>(ft, new TreeFilterGroup(ft, "Loads"), getExplorerTree());
		loads.setExpanded(true);
		TreeNode<ITreeFilterable> jobs = new DefaultTreeNode<>(ft, new TreeFilterGroup(ft, "Jobs"), getExplorerTree());
		jobs.setExpanded(true);

		// --- build folderContent -----------------------------------
		for (ComponentTreeFilterable ex : getLinkedComponents("connections")) {
			new DefaultTreeNode<>("connection", ex, connections);
		}
		for (ComponentTreeFilterable ex : getLinkedComponents("extracts")) {
			new DefaultTreeNode<>("detail", ex, new DefaultTreeNode<>("extract", ex, extracts));
		}
		for (ComponentTreeFilterable ex : getLinkedComponents("transforms")) {
			new DefaultTreeNode<>("detail", ex, new DefaultTreeNode<>("transform", ex, transforms));
		}
		for (ComponentTreeFilterable ex : getLinkedComponents("loads")) {
			new DefaultTreeNode<>("load", ex, loads);
		}
		for (ComponentTreeFilterable ex : getLinkedComponents("jobs")) {
			new DefaultTreeNode<>("job", ex, jobs);
		}

		if (connections.getChildCount() == 0) {
			new DefaultTreeNode<>("noConnection", null, connections);
		}
		if (extracts.getChildCount() == 0) {
			new DefaultTreeNode<>("noExtract", null, extracts);
		}
		if (transforms.getChildCount() == 0) {
			new DefaultTreeNode<>("noTransform", null, transforms);
		}
		if (loads.getChildCount() == 0) {
			new DefaultTreeNode<>("noLoad", null, loads);
		}
		if (jobs.getChildCount() == 0) {
			new DefaultTreeNode<>("noJob", null, jobs);
		}
	}

	public void generateFlowGraph() {
		try {
			IProject project = getConfigManager().getProject(getEntity().getProject().getName());
			Properties graphProperties = new Properties();
			graphProperties.setProperty("viewType", "all");
			graphProperties.setProperty("orientation", String.valueOf(SwingConstants.NORTH));
			graphProperties.setProperty("linkPrefix", "/system/resolvecomponent.xhtml?locator=");
			Locator componentLocator = getLocator();
			if (getPersistedEntity().getId() != null) {
				setFlowGraph(GraphManager.getInstance().getSVG(project, componentLocator.toString(), graphProperties));
			}
		} catch (Exception e) {
			error(Messages.message("etl.flowgraph.failed"), e);
		}
	}

	public PanelHelper getPreviewPanel() {
		if (previewPanel == null) {
			previewPanel = new PanelHelper(false, null, "previewPanel", "previewPanel");
		}
		return previewPanel;
	}

	public void setPreviewPanel(PanelHelper previewPanel) {
		this.previewPanel = previewPanel;
	}

	public List<Component> getDirectDependants(String scope) {
		if (dependantsMap.containsKey(scope)) {
			return dependantsMap.get(scope);
		} else {
			List<Component> results = new ArrayList<Component>();
			if (!getEntity().getProject().isNew()) {
				try {
					IProject project = (IProject) getConfigManager().getProject(getEntity().getProject().getName());
					Set<String> deps = new LinkedHashSet<>(project.getDirectDependents(getLocator().toString(), false));
					for (String s : deps) {
						Locator l = Locator.parse(s);
						if (l.getManager().equals(scope.toLowerCase())) {
							int dType = ETLLocatorUtil.getComponentType(l.getManager());
							results.add(componentFinder.findComponent(dType, l.getName(), getEntity().getProject().getId()));
						}
					}
				} catch (Exception e) {
					log.error("Error getting direct dependants: ", Errors.describe(e), Errors.internal(e));
				}
				dependantsMap.put(scope, results);
			}
			return results;
		}
	}

	public List<Component> getDirectDependencies(String scope) {
		List<Component> results = new ArrayList<Component>();
		if (!getEntity().getProject().isNew()) {
			try {
				IProject project = (IProject) getConfigManager().getProject(getEntity().getProject().getName());
				Set<String> deps = new LinkedHashSet<>(project.getDirectDependencies(getLocator().toString(), false));
				for (String s : deps) {
					Locator l = Locator.parse(s);
					if (l.getManager().equals(scope.toLowerCase())) {
						int dType = ETLLocatorUtil.getComponentType(l.getManager());
						results.add(componentFinder.findComponent(dType, l.getName(), getEntity().getProject().getId()));
					}
				}
			} catch (Exception e) {
				error("Error getting direct dependencies", e);
			}
		}
		return results;
	}

	private void initConnectionEditComponent() {
		if (analyzer != null) {
			List<ComponentProxy> list = new ArrayList<ComponentProxy>();
			if (getEntity().getConnection() != null) {
				ComponentProxy p = new ComponentProxy(getEntity().getConnection(), getAvailableConnections());
				p.init(analyzer.getConnection(), () -> connectionSelectionChanged(p));
				list.add(p);
			}
			setConnectionEditComponent(new ConnectionEditComponent(list, analyzer.isConnectionRequired() ? 1 : 0, 1, getEntity()));
		} else {
			setConnectionEditComponent(new ConnectionEditComponent(new ArrayList<ComponentProxy>(), 0, 0, getEntity()));
		}
	}

	private void initSourcesEditComponent() {
		if (analyzer != null) {
			List<ComponentProxy> list = new ArrayList<ComponentProxy>();
			for (int i = 0; i < getEntity().getSources().size(); i++) {
				Component c = getEntity().getSources().get(i);
				ComponentProxy p = new ComponentProxy(c, getAvailableSources());
				p.init(analyzer.getSource(i), () -> sourceSelectionChanged(p));
				handleSpecialSourceAttributes(p);
				list.add(p);
			}
			sourcesEditComponent = new SourcesEditComponent(list, analyzer.getMinSources(), getMaxSources(), getEntity());
		} else {
			sourcesEditComponent = new SourcesEditComponent(new ArrayList<ComponentProxy>(), 0, 0, getEntity());
		}
	}

	public IEditComponent<ComponentProxy> getSourcesEditComponent() {
		return sourcesEditComponent;
	}

	public IEditComponent<ComponentProxy> getConnectionEditComponent() {
		return connectionEditComponent;
	}

	public IEditComponent<? extends IFieldProxy> getFunctionEditComponent() {
		return null; // TO BE overridden by subclasses (Transforms)
	}

	public void setConnectionEditComponent(IEditComponent<ComponentProxy> connectionEditComponent) {
		this.connectionEditComponent = connectionEditComponent;
	}

	protected void setSourcesEditComponent(IEditComponent<ComponentProxy> sourcesEditComponent) {
		this.sourcesEditComponent = sourcesEditComponent;
	}

	public void sourceSelectionChanged(ComponentProxy item) {
		int index = sourcesEditComponent.getItems().indexOf(item);
		if (index >= 0) {
			if (index < getEntity().getSources().size()) {
				getEntity().getSources().remove(index);
			}
			getEntity().getSources().add(index, item.getSelection());
			UIComponentModel.UIFieldValue source = item.getField();
			if (source != null) {
				source.setValue(item.getSelection().getName());
				getAnalyzer().getController().buildNode(getAnalyzer().getController().getLookup().get(source), source);
				UIComponentModel.UIFieldValue format = item.getField().getAttributes().get("format");
				if (format != null) {
					format.setSelection("");
				}
				handleSpecialSourceAttributes(item);
			}
			item.getField().getRoot().resetDescendents(); // reset descendants to force rebuild of tree
		}
	}

	protected void handleSpecialSourceAttributes(ComponentProxy proxy) {
	}

	public void checkInvalidCharacters(String name) throws ValidatorException {
		String messageId = "Name invalid: May not contain the following characters: .&<>\"\'";
		if (name.contains("&") || name.contains(".") || name.contains("<") || name.contains(">") || name.contains("\"") || name.contains("\'")) {
			throw new ValidatorException(createError(messageId));
		}
	}

	public void validateName(FacesContext context, UIComponent component, Object obj, String currentName) throws ValidatorException {
		String name = (String) obj;
		if (name != null) {
			name = name.toLowerCase().trim();
			checkInvalidCharacters(name);
		}
		ValidationUtil.requireUnique("from Component component where component.name is not null and component.project.id="
				+ getEntity().getProject().getId() + " and " + getUniqueNameExpression() + " and lower(component.name) = :value", name, currentName,
				"Name already in use");
	}

	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateName(context, component, obj, getPersistedEntity().getName());
	}

	public void validateClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateName(context, component, obj, null);
	}

	public List<Element> generateFields() throws Exception {
		return analyzer.generateModelXML();
	}

	protected Element generateWrapperXML(Component component, boolean withComment) throws Exception {
		Element root = new Element(ETLLocatorUtil.getComponentTypeName(component.getdType()));
		root.setAttribute("name", component.getName() != null ? component.getName().trim() : IContext.defaultName);
		root.setAttribute("type", component.getType());
		// comment
		if (withComment) {
			Element comment = new Element("comment");
			root.addContent(comment);
			Text cdata = XMLUtil.cdata(component.getDescription());
			comment.addContent(cdata);
		}
		return root;
	}

	public Element generateXML() throws Exception {
		Element root = null;
		if (isXmlMode()) {
			root = generateWrapperXML(getEntity(), false);
			String newXML = "<root>" + getEntity().getCode() + "</root>";
			Element e = XMLUtil.stringTojdom(newXML);
			root.addContent(e.cloneContent());
		} else {
			if (analyzer != null && getEntity() != null) {
				root = generateWrapperXML(getEntity(), true);
				// other UI Fields
				root.addContent(generateFields());
			}
		}
		if (root != null && isExternal()) {
			root.setAttribute("external", "true"); // mark as external
		}
		return root;
	}

	public String generateXMLString() {
		try {
			if (analyzer != null && getEntity() != null) {
				Element root = generateXML();
				XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true));
				return outputter.outputString(root);
			}
		} catch (Exception e) {
			error(Messages.message("etl.update.failed"), e);
		}
		return null;
	}

	public boolean addToBackend(ConfigManager configManager, boolean validate) {
		String xml = generateXMLString();
		if (xml != null) {
			Locator locator = getLocator();
			try {
				if (Security.instance().hasManagePermission() || configManager.isValidateOnCreation()) {
					// we have permissions to store to central configmanger or we just use a local
					// configmanager for validation
					Element element = XMLUtil.stringTojdom(xml);
					configManager.add(locator, element);
					if (validate) {
						configManager.validate(locator);
					}
					return true;
				}
			} catch (Exception e) {
				error(Messages.message("etl.update.failed"), e);
			}
		}
		return false;
	}

	public Locator getLocator() {
		return ETLLocatorUtil.getLocator(getEntity());
	}

	public boolean hasConnection() {
		if (analyzer != null) {
			return analyzer.hasConnection();
		}
		return false;
	}

	protected UIComponentModel initComponentFromXML(Component entity) {
		UIComponentModel analyzer;
		try {
			String name = entity.getType();
			analyzer = entity.getAnalyzer(); // try reuse
			Element xml = null;
			boolean external = isExternal();
			if (entity.getComponentXML() != null) {
				xml = XMLUtil.stringTojdom(getEntity().getComponentXML());
				external = Boolean.parseBoolean(xml.getAttributeValue("external"));
				setExternal(external);
			}
			if (analyzer == null) {
				ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(name, ETLLocatorUtil.getManagerName(entity.getdType()));
				analyzer = new UIComponentModel(ComponentFactory.loadClass(d.getClassName()),
						ETLLocatorUtil.getComponentTypeName(entity.getdType()), external);
			}
			if (xml != null) {
				entity.setCode(analyzer.applyValues(xml));
			}
			return analyzer;
		} catch (Exception e) {
			error(Messages.message("etl.update.failed"), e);
			return null;
		}
	}

	@SuppressWarnings("unchecked")
	protected void calculateAvailableConnections(ComponentDescriptor d) throws Exception {
		Project project = findReferenceProject();
		Query query = getEntityManager().createQuery("from Component component where component.active = true and component.dType=" + ComponentTypes.CONNECTION
				+ " and component.project.id=:projectId order by component.name, component.dType");
		query.setParameter("projectId", project.getId());
		allConnections = query.getResultList();
		if (analyzer.hasConnection()) {
			List<String> allowedConnections = new ArrayList<String>();
			if (d.getAllowedConnectionTypes() != null) {
				for (String s : d.getAllowedConnectionTypes()) {// explicitly restricted connection types
					if (!"*".equals(s)) {
						allowedConnections.add(s.toLowerCase());
					}
				}
			}
			// query avaliable connections
			availableConnections = new ArrayList<Component>();
			for (Component c : allConnections) {
				ComponentDescriptor cd = ComponentFactory.getInstance().getComponentDescriptor(c.getType(), ETLLocatorUtil.getManagerName(c.getdType(), false));
				if (allowedConnections.isEmpty()) {
					if (analyzer.getConnectionInterface().isAssignableFrom(ComponentFactory.loadClass(cd.getClassName()))) {
						availableConnections.add(HibernateUtil.unproxy(c));
					}
				} else {
					if (allowedConnections.contains(c.getType().toLowerCase())) {
						availableConnections.add(HibernateUtil.unproxy(c));
					}
				}
			}
			if (analyzer.hasConnection()) {
				UIComponentModel.UIFieldValue v = analyzer.getConnection();
				if (v != null) {
					if (v.getValue() != null) {
						boolean connectionFound = false;
						for (Component connection : availableConnections) {
							if (connection.getName().equals(v.getValue().toString().trim())) {
								getEntity().setConnection((Connection) connection);
								connectionFound = true;
								break;
							}
						}
						if (!connectionFound) {
							v.getParent().deleteChild(v);
						}
					}
				}
			}
		} else {
			availableConnections = new ArrayList<Component>();
		}
		availableConnections.forEach(c -> c.getComponentXML());
	}

	protected TypedQuery<Component> getAvailableSourcesQuery() {
		return getEntityManager().createQuery("from Component component where component.active = true and (component.dType=" + ComponentTypes.EXTRACT
				+ " or component.dType=" + ComponentTypes.TRANSFORM + ") and component.project.id=:projectId order by component.name, component.dType",
				Component.class);
	}

	public Project findReferenceProject() {
		UIComponentModel.UIFieldValue externalProject = getAnalyzer().getExternalProject();
		if (externalProject != null) {
			try {
				Project project = (Project) getEntityManager().createQuery("from Project where name = :name").setParameter("name", externalProject.getValue())
						.getSingleResult();
				return project;
			} catch (Exception e) {
				return getEntity().getProject();
			}
		} else {
			return getEntity().getProject();
		}
	}

	protected void calculateAvailableSources() throws Exception {
		Project project = findReferenceProject();
		TypedQuery<Component> query = getAvailableSourcesQuery();
		query.setParameter("projectId", project.getId());
		allSources = query.getResultList();
		if (analyzer.getMaxSources() > 0) {
			// query available sources
			if (analyzer.isTreeSourceRequired()) {
				availableSources = new ArrayList<Component>();
				for (Component c : allSources) {
					if (isTreeSource(c)) {
						availableSources.add(c);
					}
				}
			} else {
				availableSources = allSources;
			}
			availableSources.remove(getPersistedEntity());
			getEntity().getSources().clear();
			for (UIComponentModel.UIFieldValue v : analyzer.getSources()) {
				if (v.getValue() != null) {
					boolean sourceFound = false;
					for (Component source : availableSources) {
						if (source.getName().equals(v.getValue().toString().trim())) {
							getEntity().getSources().add(source);
							sourceFound = true;
							break;
						}
					}
					if (!sourceFound) { // deactivated or deleted
						v.getParent().deleteChild(v);
					}
				}
			}
		} else {
			availableSources = new ArrayList<Component>();
		}
		availableSources.forEach(s -> s.getComponentXML());
	}

	public UIComponentModel getAnalyzer() {
		return analyzer;
	}

	public void externalProjectSet(UIFieldValue value) {
		try {
			getEntity().setComponentXML(generateXMLString()); // save current component xml with external project set. then reinit editor
			getEntity().getSources().clear();
			getEntity().setConnection(null);
			getEntity().setAnalyzer(null);
			initEditor();
			getComponentController().expandTree();
			PrimeFaces.current().ajax().update("settingsPanel:componentTree");
			getSettingsEditor().updateContent();
		} catch (Exception e) {
			info("Cannot set external reference project: " + e.getMessage());
		}
	}

	public List<Component> getAvailableConnections() {
		return availableConnections;
	}

	public List<Component> getAvailableSources() {
		return availableSources;
	}

	public void connectionSelectionChanged(ComponentProxy item) {
		getEntity().setConnection((Connection) item.getSelection());
		UIComponentModel.UIFieldValue connection = getAnalyzer().getConnection();
		if (connection != null && item.getSelection() != null) {
			connection.setValue(item.getSelection().getName());
			item.getField().getRoot().resetDescendents();
		}
	}

	public UIComponentController getComponentController() {
		return getAnalyzer().getController();
	}

	protected TreeModel<ProxyNode> getRootNode() {
		return rootNode;
	}

	public List<String> getComponentNames(List<Component> components) {
		List<String> result = new ArrayList<String>();
		if (components != null) {
			for (Component c : components) {
				result.add(c.getName());
			}
		}
		return result;
	}

	public List<Component> getConnections(String category) {
		if (category.equals(":NONE")) {
			return new ArrayList<Component>();
		}
		if (category.equals(":ALL")) {
			return allConnections;
		}
		if (category.equals(":MODULE")) {
			if (!getAvailableConnections().isEmpty()) { // we have normal module connections -> return them
				return getAvailableConnections();
			} else if (!allConnections.isEmpty() && ITypes.Connections.equals(ETLLocatorUtil.getManagerName(getPersistedEntity().getdType()))
					&& getEntity() != null) { // external connection case
				String type = getEntity().getType();
				List<Component> result = new ArrayList<>();
				for (Component c : allConnections) {
					if (c.getType().equals(type)) {
						result.add(c);
					}
				}
				return result;
			}
			return new ArrayList<>(); // no connection available via module
		}
		List<Component> result = new ArrayList<Component>();
		try {
			Class<?> categoryClass = ComponentFactory.loadClass(category);
			for (Component c : allConnections) {
				ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(c.getType(), ITypes.Connections);
				Class<?> connectionClass = ComponentFactory.loadClass(d.getClassName());
				if (categoryClass.isAssignableFrom(connectionClass)) {
					// TODO special case IRelational: fix in backend...
					if (categoryClass.equals(IRelationalConnection.class) && IFileConnection.class.isAssignableFrom(connectionClass)) {
						continue;
					}
					result.add(c);
				}
			}
		} catch (Exception e) {
			warn("Connection interface " + category + " is not resolvable: " + e.getMessage());
		}
		return result;
	}

	public void setComponentExtraConnection(Component component, String connectionName) {
		if (component.getAnalyzer() != null && !component.getAnalyzer().hasConnection()) { // only allow this for components with no regular connections, such as functions
			for (Component c : allConnections) {
				if (c.getName().equals(connectionName)) {
					component.setConnection((Connection) c);
					break;
				}
			}
		}
	}

	public int getMaxSources() {
		if (analyzer != null) {
			return analyzer.getMaxSources();
		}
		return 0;
	}

	public Set<UIFieldValue> getSourceFieldInputStrings(UIComponentModel.UIFieldValue field) {
		Set<UIFieldValue> result = new LinkedHashSet<UIFieldValue>();
		for (UIComponentModel.UIFieldValue sourceField : getAnalyzer().getComponentFieldInputs(field,
				getAvailableSources().size() > 0 ? getAvailableSources().get(0).getName() : null, ITypes.Managers.sources)) {
			result.add(sourceField);
		}
		return result;
	}

	public List<Component> getSources(String category) {
		if (category.equals(":NONE")) {
			return new ArrayList<Component>();
		}
		if (category.equals(":ALL")) {
			return allSources;
		}
		if (category.equals(":MODULE")) {
			return getAvailableSources();
		}
		if (category.equals(":LOCAL")) {
			return getEntity().getSources();
		}
		List<Component> result = new ArrayList<Component>();
		if (category.equals(":TREE")) {
			Class<?> sourceInterface = ITreeSource.class;
			for (Component c : allSources) {
				try {
					ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(c.getType(),
							ETLLocatorUtil.getManagerName(c.getdType(), false));
					Class<?> sourceClass = ComponentFactory.loadClass(d.getClassName());
					if (sourceInterface.isAssignableFrom(sourceClass)) {
						result.add(c);
					}
				} catch (Exception e) {
					warn("Source interface " + category + " is not resolvable: " + e.getMessage());
				}
			}
		}
		return result;
	}

	protected String getUniqueNameExpression() {
		return "dType = " + getPersistedEntity().getdType();
	}

	@Override
	public String getFlowGraph() {
		return flowGraphXML;
	}

	public void setFlowGraph(String flowGraphXML) {
		this.flowGraphXML = flowGraphXML;
	}

	@Override
	public boolean isXmlMode() {
		return xmlMode;
	}

	public void setXmlMode(boolean xmlMode) {
		this.xmlMode = xmlMode;
	}

	public List<ComponentOutput> getComponentTypedInputList() {
		List<ComponentOutput> inputList = new ArrayList<ComponentOutput>();
		for (int i = 0; i < getEntity().getSources().size(); i++) {
			Component c = getEntity().getSources().get(i);
			UIFieldValue formatField = getAnalyzer().getSource(i).getAttributes().get("format");
			String format = formatField != null ? (String) formatField.getValue() : null;
			for (ComponentOutput o : getOutputDescription(c, format).getSelectionRoot()) {
				o.setSourcePosition(i + 1);
				inputList.add(o);
			}
		}
		Collections.sort(inputList);
		return inputList;
	}

	public List<String> getComponentInputList() {
		List<String> inputs = new ArrayList<String>();
		for (ComponentOutput co : getComponentTypedInputList()) {
			if (!inputs.contains(co.getName())) {
				inputs.add(co.getName());
			}
		}
		return inputs;
	}

	public List<UIFieldValue> getExtraSources(Component component) {
		List<UIFieldValue> result = new ArrayList<UIFieldValue>();
		Set<UIFieldValue> sourceInputs = new LinkedHashSet<UIFieldValue>();
		UIComponentModel componentAnalzer = component.getAnalyzer() != null ? component.getAnalyzer() : getAnalyzer();
		if (componentAnalzer != null) {
			for (UIComponentModel.UIFieldValue field : componentAnalzer.getRootComplexFieldValue().getChildren()) {
				if (field.isEnabled()) {
					sourceInputs.addAll(getSourceFieldInputStrings(field));
				}
			}
		}
		for (UIFieldValue s : sourceInputs) {
			boolean isStandard = false;
			for (Component standardSource : component.getSources()) {
				if (standardSource.getName().equals(s.getValue().toString())) {
					isStandard = true;
					break;
				}
			}
			if (!isStandard) {
				result.add(s);
			}
		}
		return result;
	}

	protected List<Component> asSources(List<UIFieldValue> extraSources) {
		List<Component> result = new ArrayList<Component>();
		for (UIFieldValue s : extraSources) {
			for (Component c : getAvailableSources()) {
				if (c.getName().equals(s.getValue().toString())) {
					result.add(c);
					break;
				}
			}
		}
		return result;
	}

	public List<ComponentOutput> getComponentExtraSourcesTypedInputList() {
		List<ComponentOutput> inputList = new ArrayList<ComponentOutput>();
		List<UIFieldValue> extraSourcesFields = getExtraSources(getEntity());
		for (int i = 0; i < extraSourcesFields.size(); i++) {
			UIFieldValue sourceField = extraSourcesFields.get(i);
			List<Component> source = asSources(Arrays.asList(sourceField));
			if (source.isEmpty()) {
				continue; // deactivated or deleted meanwhile
			}
			Component c = source.get(0);
			UIFieldValue formatField = sourceField.getParent().getChildOfType("treeformat");
			String format = formatField != null ? (String) formatField.getValue() : null;
			for (ComponentOutput o : getOutputDescription(c, format).getSelectionRoot()) {
				o.setSourcePosition(i + 1);
				inputList.add(o);
			}
		}
		Collections.sort(inputList);
		return inputList;
	}

	public List<Component> getAllSources() {
		List<Component> sources = new ArrayList<Component>();
		sources.addAll(getEntity().getSources());
		sources.addAll(asSources(getExtraSources(getEntity())));
		return sources;
	}

	public List<String> getFileList(FileLocation loc) {
		return FileLocationManager.getFileList(loc, getCurrentUser().getUsername());
	}

	public boolean isFromScratch() {
		return fromScratch;
	}

	protected abstract void resetEditor();

	public void calculateMetadata(Component connection, String selector) {
		Locator locator = new Locator().add(connection.getProject().getName()).add(ITypes.Connections).add(connection.getName());
		try {
			getDataUtil().calculateMetadata(connection.getId(), locator,
					Objects.equals(getPersistedEntity().getId(), connection.getId()) ? generateXML() : null, selector, ETLDataUtil.CALC_TIMEOUT);
		} catch (Exception e) {
			String message = Messages.message("etl.execution.failed") + ": " + e.getMessage();
			this.addErrorMessage(message);
			updateLog(message);
		}
	}

	public void calculatePreview() {
		Locator locator = getLocator();
		try {
			getDataUtil().calculatePreview(getPersistedEntity().getId(), locator, generateXML());
		} catch (Exception e) {
			String message = Messages.message("etl.execution.failed") + ": " + e.getMessage();
			this.addErrorMessage(message);
			updateLog(message);
		}
		getLogPanel().setPanelExpanded(true);
	}

	private void updateLog(String message) {
		String newMessages = StringEscapeUtils.escapeEcmaScript(message); // a string of the script below: any text has to fit
		if (!StringUtils.isEmpty(newMessages)) {
			if (!getLogPanel().getExpanded()) {
				getLogPanel().setPanelExpanded(true);
			}
			PrimeFaces.current().executeScript("handleMessage('" + newMessages + "')");
		}
	}

	protected void executionFinished(ExecutionState state) {
		PrimeFaces.current().ajax().update("settingsEditor:actions");
	}

	public void checkMessages() {
		// Not gated on getDataUtil().isRunning(): every genuinely terminal status below (statusOK, statusWarnings, statusAborted, statusStopped,
		// statusInterrupted, statusErrors, statusFailed, statusInvalid) is already !isRunning() by the time it's observed, so gating on it made
		// the poll tick that finally notices completion skip this whole block - the run's last log messages and final status were never shown.
		// Messages are fetched once, unconditionally, before branching on status, so that final tick still drains whatever is pending.
		if (getDataUtil() != null) {
			try {
				ExecutionState state = getDataUtil().getState();
				if (state != null) {
					updateLog(getDataUtil().getMessagesText());
					switch (state.getStatus()) {
					case statusOK: {
						this.addInfoMessage(ResultCodes.getString(state.getStatus()));
						checkShowPreview();
						executionFinished(state);
						break;
					}
					case statusWarnings: {
						this.addWarnMessage(ResultCodes.getString(state.getStatus()));
						checkShowPreview();
						executionFinished(state);
						break;
					}
					case statusStopping: // fallthrough
					case statusInterrupting: {
						this.addWarnMessage(ResultCodes.getString(state.getStatus()));
						break;
					}
					case statusAborted: // fallthrough
					case statusStopped: // fallthrough
					case statusInterrupted: {
						this.addWarnMessage(ResultCodes.getString(state.getStatus()));
						executionFinished(state);
						break;
					}
					case statusQueued: // fallthrough
					case statusRunning: {
						break;
					}
					case statusErrors: // fallthrough
					case statusFailed: // fallthrough
					case statusInvalid: {
						this.addErrorMessage(state.getFirstErrorMessage());
						executionFinished(state);
					}
					}
				}
			} catch (ExecutionException e) {
				this.addErrorMessage("Error getting execution results: " + Errors.describe(e));
			}
		}
	}

	private void checkShowPreview() {
		if (getDataUtil().hasData()) {
			PrimeFaces.current().ajax().update("previewPanel");
			getPreviewPanel().setPanelExpanded(true);
		}
	}

	@Transactional(rollbackOn = Exception.class) // a copy or rename that fails halfway leaves nothing behind
	protected String executeInstanceActionInternal() throws Exception {
		Component currentInstance = getPersistedEntity();
		CloneHelper cloneHelper = getCloneHelper();
		Project currentProject = HibernateUtil.checkMerge(getEntityManager(), getPersistedEntity().getProject());
		Project target = cloneHelper.getTargetProject();
		Locator locator = currentInstance.getLocator();
		if (cloneHelper.getMode() == CloneHelper.modeCopy) {
			if (cloneHelper.getTarget() == CloneHelper.targetExisting) {
				target = Project.findById(cloneHelper.getTargetProject().getId());
				globalProject.setProject(target);
			}
			if (cloneHelper.getTarget() == CloneHelper.targetNew) {
				try {
					target = (Project) getEntityManager().createQuery("from Project where name = :name").setParameter("name", cloneHelper.getNewProjectName())
							.getSingleResult();
				} catch (Exception e) {
					target = currentProject.copyOf();
					target.setName(cloneHelper.getNewProjectName());
					target.getJobs().forEach(Job::awaitClearance);
					getEntityManager().persist(target);
					Locator targetLocator = new Locator().add(target.getName());
					Element projectElement = target.getETLXML();
					getConfigManager().add(targetLocator, projectElement);
					globalProject.setProject(target);
				}
			}
			String newComponentName = StringUtils.isEmpty(cloneHelper.getNewComponentName()) ? currentInstance.getName() : cloneHelper.getNewComponentName();
			IProject project = getConfigManager().getProject(currentInstance.getProject().getName());
			if (cloneHelper.isWithDependencies()) {
				Map<String, List<String>> map = project.getAllDependencies(locator.toString(), false);
				currentInstance = copyDependenciesTree(currentInstance, target, map, currentInstance, newComponentName);
			} else {
				currentInstance = copyInstance(currentInstance, newComponentName, target);
			}
		}
		if (cloneHelper.getMode() == CloneHelper.modeMove) {
			rename(cloneHelper.getNewComponentName(), cloneHelper.isUpdateDependencies(), target);
		}
		if (cloneHelper.getMode() == CloneHelper.modeDelete) {
			deleteFunction.apply(currentInstance.getId());
			return "/ETL/" + ETLLocatorUtil.getComponentTypeName(currentInstance.getdType()) + "/list.xhtml";
		} else {
			return "/ETL/" + ETLLocatorUtil.getComponentTypeName(currentInstance.getdType()) + "/edit.xhtml?id=" + currentInstance.getId();
		}
	}

	public void executeInstanceAction() {
		security.checkRestriction(getPersistedEntity(), Security.MANAGE);
		try {
			redirect(executeInstanceActionInternal());
		} catch (Exception e) {
			log.warn("ETLComponentEditor.executeInstanceAction failed: " + Errors.describe(e), e);
			this.addErrorMessage(Errors.describe(e));
		}
	}

	private Component copyDependenciesTree(Component toCopy, Project target, Map<String, List<String>> map, Component root, String newRootName)
			throws Exception {
		List<String> deps = map.get(toCopy.getLocator().toString());
		if (deps != null) {
			for (String depQName : deps) {
				Locator l = Locator.parse(depQName);
				Component depComponent = componentFinder.findComponent(ETLLocatorUtil.getComponentType(l.getManager()), l.getName(), root.getProject().getId(),
						true);
				copyDependenciesTree(depComponent, target, map, root, newRootName);
			}
		}
		return copyInstance(toCopy, toCopy.equals(root) ? newRootName : toCopy.getName(), target); // dependencies post
																									// order
	}

	public Component copyInstance(Component toCopy, String newName, Project target) throws Exception {
		security.checkRestriction(getPersistedEntity(), Security.MANAGE);
		Component component = componentFinder.findComponent(toCopy.getdType(), newName, target.getId(), false);
		UndoRecorder.touch(component);
		if (component != null) { // this is not beautyful: TODO find better solution
			if (toCopy instanceof Connection) {
				Connection c = (Connection) toCopy;
				c.copyOf((Connection) component);
			}
			if (toCopy instanceof Extract) {
				Extract c = (Extract) toCopy;
				c.copyOf((Extract) component);
			}
			if (toCopy instanceof Transform) {
				Transform c = (Transform) toCopy;
				c.copyOf((Transform) component);
			}
			if (toCopy instanceof Load) {
				Load c = (Load) toCopy;
				c.copyOf((Load) component);
			}
			if (toCopy instanceof Job) {
				Job c = (Job) toCopy;
				Job schedule = new Job();
				schedule.keepScheduleOf((Job) component); // the target's job keeps its own, as in a project import
				c.copyOf((Job) component);
				((Job) component).keepScheduleOf(schedule);
			}
		} else {
			ICopyable<?> copyable = (ICopyable<?>) toCopy;
			component = (Component) copyable.copyOf();
			if (component instanceof Job job) {
				job.awaitClearance();
			}
			getEntityManager().persist(component);
			UndoRecorder.created(component);
		}
		component.setName(newName);
		component.setProject(target);
		Element element = XMLUtil.stringTojdom(component.getComponentXML());
		element.setAttribute("name", newName);
		Locator locator = component.getLocator();
		ConfigManager.getInstance().add(locator, element);
		getEntityManager().flush();
		return component;
	}

	protected IContext createDefaultExecutionContext(String project) throws ConfigurationException, CreationException, ComponentRuntimeException {
		return ContextUtil.createDefaultExecutionContext(project);
	}

	protected boolean mailOnError() {
		return false;
	}

	protected void execute(Locator locator, boolean addToBackend) {
		try {
			getDataUtil().executeComponent(getPersistedEntity().getId(), locator, addToBackend ? generateXML() : null, mailOnError());
		} catch (Exception e) {
			log.warn("ETLComponentEditor.execute failed: " + Errors.describe(e), e);
			this.addErrorMessage(Messages.message("etl.execution.failed") + ": " + Errors.describe(e));
		}
	}

	public void execute() {
		Locator locator = getLocator();
		execute(locator, true);
	}

	public String getAccessString() {
		return getEntity().getProject().getViewerGroups().isEmpty() ? "PRIVATE" : "USER";
	}

	public List<TypeSelectItem> getAvailableTypes() {
		List<TypeSelectItem> types = getAvailableTypes(getPersistedEntity());
		if (getPersistedEntity().getdType() != null && !types.stream().anyMatch(s -> s.getValue().equals(getPersistedEntity().getType()))) {
			types.add(new TypeSelectItem(getPersistedEntity().getType(), getPersistedEntity().getType()));
		}
		return types;
	}

	public List<TypeSelectItem> getAvailableTypes(Component component) {
		List<TypeSelectItem> result = new ArrayList<>();
		ComponentDescriptor defaultType = null;
		List<ComponentDescriptor> descriptors = ComponentFactory.getInstance()
				.getComponentDescriptors(ETLLocatorUtil.getManagerName(component.getdType(), false));
		for (ComponentDescriptor d : descriptors) {
			if (d.isDefault()) {
				defaultType = d;
			} else {
				if (!d.isDeprecated()) {
					result.add(new TypeSelectItem(d.getName(), d.getLabel()));
				}
			}
		}
		Collections.sort(result, (SelectItem s1, SelectItem s2) -> s1.getLabel().compareTo(s2.getLabel()));
		if (defaultType != null) {
			result.add(0, new TypeSelectItem(defaultType.getName(), defaultType.getLabel()));
		}
		return result;
	}

	public CloneHelper getCloneHelper() {
		return cloneHelper;
	}

	public boolean hasLogs() {
		return getDataUtil() != null && getDataUtil().isRunning();
	}

	@Override
	public void setNewInstanceProperties() {
		super.setNewInstanceProperties();
		getInstance().setdType(getComponentType());
		getInstance().setProject(getEntityManager().find(Project.class, globalProject.getProject().getId()));
		List<TypeSelectItem> typeList = getAvailableTypes();
		if (!typeList.isEmpty()) {
			getInstance().setType(typeList.get(0).getValue().toString());
		}
		this.fromScratch = true;
		getInstance().getProject().initialize(2);
		getInstance().getProject().getETLComponents().forEach(c -> c.getComponentXML()); // initialize component xml
	}

	@Override
	public void instanceSelected() {
		if (!getInstance().isNew()) {
			List<TypeSelectItem> types = getAvailableTypes();
			// check if we have valid type, if not set default or show warning
			if (getInstance() != null && getInstance().getType() != null && !types.stream().anyMatch(s -> s.getValue().equals(getInstance().getType()))) {
				for (SelectItem t : types) {
					if (t.getValue().toString().equalsIgnoreCase(getInstance().getType())) {
						getInstance().setType(t.getValue().toString());
						break;
					}
				}
			}
			if (getInstance() != null && getInstance().getType() != null && !types.stream().anyMatch(s -> s.getValue().equals(getInstance().getType()))) {
				addWarnMessage("Component type " + getInstance().getType() + " is not supported.");
			}
			this.fromScratch = false;
			getInstance().getProject().getETLComponents().forEach(c -> c.getComponentXML()); // initialize component xml
		}
		super.instanceSelected();
	}

	protected Properties getGlobalVariables() {
		return variableModule.getAsProperties();
	}

	public boolean isConnectionRequired() {
		if (analyzer != null) {
			return analyzer.isConnectionRequired();
		}
		return false;
	}

	public boolean isSourceRequired() {
		if (analyzer != null) {
			return analyzer.getMinSources() > 0;
		}
		return false;
	}

	public boolean isExecuting() {
		return getDataUtil() != null && getDataUtil().isExecuting();
	}

	public boolean isTreeSource(Object object) {
		try {
			return ETLLocatorUtil.isTreeSource(object);
		} catch (Exception e) {
			log.error(e);
		}
		return false;
	}

	public void nameChanged() {
	}

	@Override
	@Transactional
	public String persist() {
		security.checkRestriction(getPersistedEntity(), Security.MANAGE);
		if (generateXMLString() == null) {
			return null; // the error is shown; nothing is reported as saved
		}
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		saveChanges();
		String result = super.persist();
		generateFlowGraph();
		PrimeFaces.current().ajax().update("flowGraph");
		PrimeFaces.current().ajax().update("settingsPanel");
		PrimeFaces.current().ajax().update("settingsEditor:actions");
		return result;
	}

	protected void updateDependencyNames(Component entity, Locator oldLocator, Locator newLocator) {
		ComponentXmlModel.renameReference(entity.getAnalyzer(), oldLocator, entity.getLocator(), newLocator.getName(), this::error);
	}

	public void updateDependencyNames(Locator oldLocator, Locator newLocator) {
		updateDependencyNames(getEntity(), oldLocator, newLocator);
	}

	public void rename(String newName, boolean checkDependants, Project target) throws Exception {
		getEntityManager().clear();
		security.checkRestriction(getPersistedEntity(), Security.MANAGE);
		IProject project = getConfigManager().getProject(target.getName());
		Locator locator = getLocator();
		Locator newLocator = locator.clone().reduce().add(newName);
		Locator oldLocator = locator.clone();
		List<String> deps = project.getDirectDependents(locator.toString(), false);
		Locator backupLoc = locator.clone();
		if (checkDependants && !deps.isEmpty()) {
			List<Component> dependencies = new ArrayList<Component>();
			for (String s : deps) {
				Locator l = Locator.parse(s);
				if (!l.isRoot()) { // ignore dependency to project
					int dType = ETLLocatorUtil.getComponentType(l.getManager());
					if (dType >= 0) {
						dependencies.add(componentFinder.findComponent(dType, l.getName(), getEntity().getProject().getId(), true));
					}
				}
			}
			for (Component c : dependencies) {
				UndoRecorder.touch(c);
				c.initialize(2);
				Locator depLocator = c.getLocator();
				InstanceHandle<ComponentModule<?>> moduleHandle = Arc.container().instance(ITypes.getComponentName(depLocator.getManager()) + "Module");
				if (moduleHandle.isAvailable()) {
					ComponentModule<?> module = moduleHandle.get();
					ETLComponentEditor<?> helperEditor = module.provideEditor();
					helperEditor.setId(c.getId());
					helperEditor.updateDependencyNames(oldLocator, newLocator);
					helperEditor.saveChanges();
					getEntityManager().flush(); // the next save starts with an empty session: what isn't written by then is lost
				}
			}
		}
		// we need to update dependencies before renaming etlcomponent - scripts
		getConfigManager().removeElement(backupLoc);
		getEntity().setName(newName);
		saveChanges(); // will write new xml to etl backend
		getEntityManager().flush();
	}

	public void setEtlLogs(String etlLogs) {
		// do nothing
	}

	public void stopExecution() {
		if (getDataUtil() != null) {
			try {
				getDataUtil().stop();
			} catch (ExecutionException e) {
				error("Error stopping execution");
			}
		}
	}

	@Override
	public void toggleXmlMode() {
		security.checkRestriction(getPersistedEntity(), Security.EDIT);
		try {
			if (!isXmlMode()) {
				updateCodeFromModel(generateXML());
			} else {
				if (security.hasManagePermission()) { // only apply xml to editor if we have actual permission to change
					if (generateXMLString() == null) {
						return; // not well-formed, the error is shown: the text stays to be corrected
					}
					updateXML();
				}
			}

		} catch (Exception e) {
			this.addErrorMessage(Messages.message("etl.update.failed") + ": " + Errors.describe(e));
		}
		setXmlMode(!isXmlMode());
	}

	public void testComponent() {
		Locator locator = getLocator();
		try {
			getDataUtil().testComponent(getPersistedEntity().getId(), locator, generateXML());
		} catch (Exception e) {
			String message = Messages.message("etl.test.failed") + ": " + e.getMessage();
			this.addErrorMessage(message);
			updateLog(message);
		}
	}

	@Transactional
	public void onTypeChanged() {
		security.checkRestriction(getPersistedEntity(), Security.EDIT);
		// the configuration as edited so far, applied or not: the new type's model takes over every element and
		// attribute its schema knows (initComponentFromXML), connection and sources are checked against the new type
		String current = null;
		try {
			Element root = generateXML(); // still the old type's model
			if (root != null) {
				current = XMLUtil.jdomToString(root, Format.getPrettyFormat().setOmitDeclaration(true));
			}
		} catch (Exception e) {
			log.debug("type change: current configuration not readable, the last applied one is used", e); // e.g. broken XML in XML mode
		}
		if (current != null) {
			getEntity().setComponentXML(current);
		}
		getEntity().setAnalyzer(null); // force new analyzer
		getEntity().setConnection(null); // reset connection as it might not be valid for new type
		getEntity().getSources().clear();
		initEditor(); // we get new editor
		getSettingsEditor().updateContent();
	}

	public void validateComponent() {
		try (IContext c = createDefaultExecutionContext(getPersistedEntity().getProject().getName())) {
			c.getConfigManager().setValidateOnCreation(true); // force validation
			c.getConfigManager().getProjectManager().clear(); // clear project cache to enforce validation
			if (addToBackend(c.getConfigManager(), true)) {
				this.addInfoMessage("etl.validation.ok");
			}
		} catch (Exception e) {
			// we already did error handling in addToBackend...
		}
	}

	public boolean isRunning() {
		return getDataUtil() != null && getDataUtil().isRunning();
	}

	@Override
	public String getXml() {
		return getEntity().getCode();
	}

	public void setXml(String xml) {
		getEntity().setCode(xml);
	}

	public boolean hasTreeData() {
		return getDataUtil() != null && getDataUtil().getTreeManager() != null;
	}

	public SelectOneMenuListSelector<TypeSelectItem> getTypeSelector() {
		if (typeSelector == null) {
			// --- create selectorLists --------------------------
			List<TypeSelectItem> selectionRoot = new ArrayList<>();
			List<TypeSelectItem> selectionList = new ArrayList<>();

			// --- add possible types to choose ---------------
			selectionRoot.addAll(getAvailableTypes());

			if (getPersistedEntity().getType() != null) {
				for (TypeSelectItem si : selectionRoot) {
					if (si.getValue().toString().equalsIgnoreCase(getPersistedEntity().getType())) {
						selectionList.add(si);
						break;
					}
				}
			}
			// --- create selector -------------------------------
			typeSelector = new SelectOneMenuListSelector<TypeSelectItem>(selectionList, selectionRoot);
		}
		return typeSelector;
	}

	public void setTypeSelector(SelectOneMenuListSelector<TypeSelectItem> typeSelector) {
		this.typeSelector = typeSelector;
	}

	@Override
	public boolean allowCreation() {
		return globalProject.getProject() != null && !globalProject.getProject().isNew() && security.hasPermission(globalProject.getProject(), Security.MANAGE);
	}

	public Function<Long, Boolean> getDeleteFunction() {
		return deleteFunction;
	}

	public void setDeleteFunction(Function<Long, Boolean> deleteFunction) {
		this.deleteFunction = deleteFunction;
	}

	@Override
	public EditorOptions getEditorOptions() {
		return editorOptions;
	}

	@Override
	public boolean hasHistoryPanel() {
		return false;
	}

	@Override
	public boolean hasLogPanel() {
		return true;
	}

	@Override
	public boolean isTestable() {
		return true;
	}

	@Override
	public boolean isValidable() {
		return true;
	}

	public String getLogHeight() {
		if (getLogPanel().getExpanded()) {
			return "260px";
		} else {
			return "0px";
		}
	}

	public boolean isActionsActive() {
		return actionsActive;
	}

	public void setActionsActive(boolean actionsActive) {
		this.actionsActive = actionsActive;
	}

	protected abstract Integer getComponentType();

}

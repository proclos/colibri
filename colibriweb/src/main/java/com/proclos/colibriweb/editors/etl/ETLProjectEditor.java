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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.swing.SwingConstants;

import org.jdom2.Element;
import org.omnifaces.model.tree.ListTreeModel;
import org.omnifaces.model.tree.TreeModel;
import org.primefaces.PrimeFaces;
import org.primefaces.event.DragDropEvent;
import org.primefaces.extensions.model.monacoeditor.ETheme;
import org.primefaces.extensions.model.monacoeditor.EditorOptions;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.editors.BaseEditorETL;
import com.proclos.colibriweb.editors.ComponentTreeFilterable;
import com.proclos.colibriweb.editors.IETLEditor;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.TreeFilterGroup;
import com.proclos.colibriweb.entity.etl.ComponentHistory;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Extract;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.entity.etl.Variable;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.etl.ETLDataUtil;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.etl.VariableModule;
import com.proclos.colibriweb.modules.user.AccountModule;
import com.proclos.colibriweb.modules.user.GroupModule;
import com.proclos.colibriweb.modules.user.GroupModule.GroupList;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.FilterProvider;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.etl.core.util.svg.GraphManager;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class ETLProjectEditor extends BaseEditorETL<Project> implements IEntityEditor<Project>, IETLEditor {

	private static final Logger log = LogManager.getLogger(ETLProjectEditor.class);

	public class VariableEditComponent extends EditComponent<VariableProxy> {

		public class VariableTreeItem implements ITreeFilterable {
			private final String type;
			private final VariableProxy item;
			private boolean expanded;
			private boolean visible = true;

			public VariableTreeItem(String type, VariableProxy item) {
				this.type = type;
				this.item = item;
			}

			public String getType() {
				return type;
			}

			public VariableProxy getItem() {
				return item;
			}

			public boolean isExpanded() {
				return expanded;
			}

			public void setExpanded(boolean expanded) {
				this.expanded = expanded;
			}

			@Override
			public boolean isVisible() {
				return visible;
			}

			@Override
			public void setVisible(boolean visible) {
				this.visible = visible;
			}
		}

		private long sequencer = 0;
		private TreeModel<VariableTreeItem> itemTree = null;

		public VariableEditComponent(List<VariableProxy> items, Integer minItems, Integer maxItems) {
			super(items, VariableProxy.class, minItems, maxItems);
			sequencer = -items.size();
			this.setMayMove(true);
		}

		@Override
		public synchronized VariableProxy createNewItem() {
			VariableProxy item = super.createNewItem();
			Variable v = new Variable();
			v.setId(sequencer--);
			item.setSelection(v);
			return item;
		}

		private void buildItemTree(TreeModel<VariableTreeItem> root) {
			for (VariableProxy item : getItems()) {
				VariableTreeItem defaultItem = new VariableTreeItem("default", item);
				if (item.equals(newItem)) {
					defaultItem.setExpanded(true);
					newItem = null;
				}
				TreeModel<VariableTreeItem> defaultNode = root.addChild(defaultItem);
				defaultNode.addChild(new VariableTreeItem("editor", item));
			}
			if (root.getChildren().isEmpty()) {
				root.addChild(new VariableTreeItem("noItems", null));
			}
		}

		public TreeModel<VariableTreeItem> getItemTree() {
			if (itemTree == null) {
				itemTree = new ListTreeModel<>();
				itemTree.setData(new VariableTreeItem("root", null));
				buildItemTree(itemTree);
			}
			return itemTree;
		}

		public void onItemDrop(DragDropEvent<?> event) {
			Security.instance().checkRestriction(Security.EDIT);
			String sourceKey = extractRowKey(event.getDragId());
			String destKey = extractRowKey(event.getDropId());
			TreeModel<VariableTreeItem> sourceNode = findTreeNode(getItemTree(), sourceKey);
			TreeModel<VariableTreeItem> destNode = findTreeNode(getItemTree(), destKey);
			if (sourceNode == null || destNode == null || sourceNode == destNode) {
				return;
			}
			VariableTreeItem sourceData = sourceNode.getData();
			VariableTreeItem destData = destNode.getData();
			if (sourceData == null || destData == null || sourceData.getItem() == null || destData.getItem() == null) {
				return;
			}
			boolean insertBefore = !destNode.isLast();
			moveItem(sourceData.getItem(), destData.getItem(), insertBefore);
			itemTree = null;
		}

		private void moveItem(VariableProxy source, VariableProxy destination, boolean insertBefore) {
			int sourceIndex = getItems().indexOf(source);
			int destinationIndex = getItems().indexOf(destination);
			if (sourceIndex < 0 || destinationIndex < 0 || sourceIndex == destinationIndex) {
				return;
			}
			getItems().remove(sourceIndex);
			destinationIndex = getItems().indexOf(destination);
			int targetIndex = insertBefore ? destinationIndex : destinationIndex + 1;
			if (targetIndex < 0 || targetIndex > getItems().size()) {
				targetIndex = getItems().size();
			}
			getItems().add(targetIndex, source);
		}

		private TreeModel<VariableTreeItem> findTreeNode(TreeModel<VariableTreeItem> searchRoot, String rowKey) {
			return TreeUtil.findTreeNode(searchRoot, rowKey);
		}

		private String extractRowKey(String clientId) {
			if (clientId == null) {
				return null;
			}
			String[] parts = clientId.split(":");
			if (parts.length > 1) {
				return parts[parts.length - 2];
			}
			return null;
		}

		@Override
		protected void listChanged() {
			itemTree = null;
		}

	}

	@Inject
	protected VariableModule variableModule;

	@Inject
	protected AccountModule accountModule;
	@Inject
	protected GroupModule groupModule;

	private Project shadowEntity = new Project();
	private String flowGraphXML = null;
	private VariableEditComponent parameterEditComponent;
	private SelectOneMenuListSelector<ColibriUser> ownerDescriptor = null;
	private String xml;
	private String shownXml; // as generated, to see whether the user changed it
	private boolean xmlMode = false;
	private String initialProjectName;
	private Function<String, Project> importFunction;
	private List<ComponentHistory> componentHistory;
	private EditorOptions editorOptions = new EditorOptions();
	private GroupList groupList;

	public void initialize(Function<String, Project> importFunction) {
		this.importFunction = importFunction;
		String additionalUpdate = getSettingsPanel().getPanelPath() + ":tools";
		getSettingsEditor().setCloseCallback(() -> getFlowGraphPanel().setPanelExpanded(true));
		getFlowGraphPanel().setCloseCallback(() -> {
			getSettingsEditor().setPanelExpanded(true);
		});
		getHistoryPanel().setOpenCallback(() -> getSettingsEditor().updateContent());
		getHistoryPanel().setCloseCallback(() -> getSettingsEditor().updateContent());
		getSettingsEditor().addUpdate(additionalUpdate);
		getHistoryPanel().addUpdate(additionalUpdate);
		getFlowGraphPanel().addUpdate(additionalUpdate);
		super.initialize();
	}

	public IModuleList<ColibriGroup> getGroupList() {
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

	@Override
	public void initEditor() {
		super.initEditor();
		ownerDescriptor = null;
		xmlMode = false;
		xml = null;
		flowGraphXML = null;
		this.shadowEntity = getInstance().shallowCopyOf(new Project());
		this.initialProjectName = getInstance().getName();
		globalProject.setProject(getInstance());
		setDataUtil(new ETLDataUtil(userSession.getCurrentUser(), getGlobalVariables()));
		initParameterEditComponent();
		getGroupList().setModuleSelection(getEntity().getViewerGroups()); // directly work on shadow entityselection
		checkETLReady(getInstance());
		editorOptions.setLanguage("xml");
		editorOptions.setTheme(ETheme.VS);
	}

	public Project getProject() {
		return shadowEntity;
	}

	@Override
	public Project getEntity() {
		return shadowEntity;
	}

	private void initParameterEditComponent() {
		List<VariableProxy> editList = new ArrayList<>();
		for (Variable v : getEntity().getVariables()) {
			editList.add(new VariableProxy(v, new ArrayList<>()));
		}
		parameterEditComponent = new VariableEditComponent(editList, 0, Integer.MAX_VALUE);
	}

	@Override
	public Project getPersistedEntity() {
		return getInstance();
	}

	@Override
	public void applyChanges() {
		List<Variable> variables = new ArrayList<>(parameterEditComponent.getItems().stream().map(p -> p.getSelection()).collect(Collectors.toList()));
		if (!Objects.equals(variables, getEntity().getVariables())) { // only modify on change
			getEntity().getVariables().clear();
			// delete all variables and create anew from edit component
			for (VariableProxy v : parameterEditComponent.getItems()) {
				// copyOf creates new variable and is necessary because of position column
				getEntity().getVariables().add(v.getSelection().copyOf());
			}
		}
		// we use group module for managing viewer group. reaaply selection
		getEntity().getViewerGroups().clear();
		getEntity().getViewerGroups().addAll(HibernateUtil.getManagedReference(getEntityManager(), getGroupList().getModuleSelection()));
		getEntity().shallowCopyOf(getPersistedEntity());
		info("Changes applied.");
		setUnsavedChanges(true);
	}

	@Override
	public void saveChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager em = getEntityManager();
		setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
		applyChanges();
		getPersistedEntity().preparePersist(em, false);
		// make sure persisted varibables are updated
		getEntity().getVariables().clear();
		getEntity().getVariables().addAll(getPersistedEntity().getVariables());
		initParameterEditComponent();
		setUnsavedChanges(false);
	}

	@Override
	public void revertChanges() {
	}

	public void generateFlowGraph() {
		try {
			IProject project = ConfigManager.getInstance().getProject(getEntity().getName());
			Properties graphProperties = new Properties();
			graphProperties.setProperty("viewType", "all");
			graphProperties.setProperty("orientation", String.valueOf(SwingConstants.NORTH));
			graphProperties.setProperty("linkPrefix", "/system/resolvecomponent.xhtml?locator=");
			// graphProperties.setProperty("onClick",
			// "Jedox.studio.etl.flowGraphClick('%')");
			// graphProperties.setProperty("onClick", "window.close()");
			Locator componentLocator = Locator.parse(getEntity().getName());
			flowGraphXML = GraphManager.getInstance().getSVG(project, componentLocator.toString(), graphProperties);
		} catch (Exception e) {
			error(Messages.message("etl.flowgraph.failed"), e);
		}
	}

	/** The project's documentation as HTML (DocumentationResource), which links its PDF. */
	@Override
	public String getDocumentationUrl() {
		if (getEntity() == null || getEntity().getName() == null || !getInstance().isPersisted()) {
			return null;
		}
		return "/etl-documentation/" + java.net.URLEncoder.encode(getEntity().getName(), java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
	}

	@Override
	public String getFlowGraph() {
		if (flowGraphXML == null) {
			generateFlowGraph();
		}
		return flowGraphXML != null ? flowGraphXML : "";
	}

	public IEditComponent<VariableProxy> getParameterEditComponent() {
		return parameterEditComponent;
	}

	@Override
	public void buildExplorerTree(TreeNode<ITreeFilterable> old) {

		// --- build TreeNode<Object> ----------------------------------------
		setExplorerTree(new DefaultTreeNode<>("root", null, null));
		getExplorerTree().setExpanded(true);
		String ft = "folder";
		// --- build groupFolder -------------------------------------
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
		for (Connection ex : getEntity().getConnections()) {
			ITreeFilterable f = new ComponentTreeFilterable(ex, true);
			new DefaultTreeNode<>(f.getType(), f, connections);
		}
		for (Extract ex : getEntity().getExtracts()) {
			ITreeFilterable f = new ComponentTreeFilterable(ex, true);
			new DefaultTreeNode<>(f.getType(), f, extracts);
		}
		for (Transform ex : getEntity().getTransforms()) {
			ITreeFilterable f = new ComponentTreeFilterable(ex, true);
			TreeNode<ITreeFilterable> tn = new DefaultTreeNode<>(f.getType(), f, transforms);
			new DefaultTreeNode<>("detail", f, tn); // placeholder for column output data
		}
		for (Load ex : getEntity().getLoads()) {
			ITreeFilterable f = new ComponentTreeFilterable(ex, true);
			new DefaultTreeNode<>(f.getType(), f, loads);
		}
		for (Job ex : getEntity().getJobs()) {
			ITreeFilterable f = new ComponentTreeFilterable(ex, true);
			new DefaultTreeNode<>(f.getType(), f, jobs);
		}

		// --- add emptyElement if neccessary ------------------------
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

	@Override
	public Class<Project> getEntityClass() {
		return Project.class;
	}

	@Transactional
	public String generateXML() {
		String xml = "";
		try {
			Project project = getEntityManager().find(Project.class, getInstance().getId());
			xml = XMLUtil.jdomToString(project.toEditorXML());
		} catch (Exception e) {
			log.error("Project XML not generated: " + Errors.describe(e), e);
		}
		return xml;
	}

	@Override
	public String getXml() {
		if (xml == null) {
			xml = generateXML();
			shownXml = xml;
		}
		return xml;
	}

	public void setXml(String xml) {
		this.xml = xml;
	}

	@Override
	public boolean isXmlMode() {
		return xmlMode;
	}

	@Override
	public void toggleXmlMode() {
		if (xmlMode && isXmlChanged() && security.hasManagePermission()) {
			updateXML();
		} else {
			xmlMode = !xmlMode;
			xml = null;
		}
	}

	/** Whether the text of the XML view differs from what it showed at first (the browser may change the line ends). */
	private boolean isXmlChanged() {
		return xml != null && shownXml != null && !xml.strip().replace("\r\n", "\n").equals(shownXml.strip().replace("\r\n", "\n"));
	}

	public void updateXML() {
		security.checkRestriction(getInstance(), Security.MANAGE);
		if (importFunction != null) {
			Project projectUI = importFunction.apply(getXml());
			if (projectUI == null) {
				return; // the reason is shown; the text stays for another try
			}
			select(projectUI.getId());
			this.addInfoMessage("Project " + projectUI.getName() + " imported / updated.");
			PrimeFaces.current().ajax().update("settingsPanel", "flowGraph");
		}
	}

	@Override
	public void setNewInstanceProperties() {
		super.setNewInstanceProperties();
		if (getCurrentUser() != null) {
			getInstance().setContactPerson(getCurrentUser().getCompleteName());
			getInstance().setContactOnError(getCurrentUser().getEmail());
		}
	}

	protected Properties getGlobalVariables() {
		return variableModule.getAsProperties();
	}

	@Override
	@Transactional
	public String persist() {
		security.checkRestriction(getInstance(), Security.MANAGE);
		if (xmlMode && isXmlChanged()) { // the XML on the screen is what is to be saved, not the hidden form
			updateXML();
			return null;
		}
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		UndoRecorder.touchWithVariables(getInstance());
		saveChanges();
		try {
			if (initialProjectName != null && !getInstance().isNew() && !getInstance().getName().equals(initialProjectName)) {
				try {
					ConfigManager.getInstance().removeElement(new Locator().add(initialProjectName));
				} catch (Exception e) {
					this.addErrorMessage(Messages.message("etl.xml.delete.failed") + ": " + Errors.describe(e));
				}
			}
			addToBackend(getInstance());
			initialProjectName = getInstance().getName();
			xml = null; // the XML view shows the saved state
			String result = super.persist();
			return result;
		} catch (Exception e) {
			this.addErrorMessage(Messages.message("etl.save.project.failed") + ": " + Errors.describe(e));
		} finally {
			globalProject.setProject(getInstance());
		}
		return null;
	}

	public List<ComponentHistory> getHistory() {
		if (componentHistory == null && !getInstance().isNew()) {
			componentHistory = new ArrayList<>();
			List<ComponentHistory> list = getEntityManager()
					.createQuery("select h from ComponentHistory h join h.component c where c.dType < 100 and c.project.id = :id order by h.creationDate desc",
							ComponentHistory.class)
					.setParameter("id", getInstance().getId()).setMaxResults(50).getResultList();
			for (ComponentHistory h : list) {
				if (h.getPatch().getDeltas().size() > 0) {
					h.initialize(2);
					componentHistory.add(h);
				}
			}
		}
		return componentHistory;
	}

	@Override
	public EditorOptions getEditorOptions() {
		return editorOptions;
	}

	@Override
	public boolean hasHistoryPanel() {
		return true;
	}

	@Override
	public boolean hasLogPanel() {
		return false;
	}

	@Override
	public boolean hasPreviewPanel() {
		return false;
	}

	@Override
	public boolean isTestable() {
		return false;
	}

	@Override
	public boolean isValidable() {
		return false;
	}

	@Override
	public boolean hasMetadataPanel() {
		return false;
	}

	@Override
	public boolean isExecutable() {
		return false;
	}

	public String getHistoryHeight() {
		if (getHistoryPanel().getExpanded()) {
			return "300px";
		} else {
			return "0px";
		}
	}

	@Override
	public void close() {
		userSession.redirectToLandingPage();
	}

}

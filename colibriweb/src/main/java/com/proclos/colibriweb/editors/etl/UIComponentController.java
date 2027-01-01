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

import static org.omnifaces.util.Messages.addGlobalError;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jaxen.dom.DOMXPath;
import org.omnifaces.model.tree.TreeModel;
import org.primefaces.PrimeFaces;
import org.primefaces.event.DragDropEvent;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.editors.olap.ViewLoader;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.modules.etl.ETLProjectModule;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.components.config.transform.IAttributeProvider;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;

@Dependent
public class UIComponentController {
	public static class ProxyNode implements Comparable<ProxyNode> {

		private String type;
		private IFieldProxy proxy;
		private boolean expanded;

		public ProxyNode(String type, IFieldProxy proxy) {
			this.type = type;
			this.proxy = proxy;
		}

		public void setExpanded(boolean expanded) {
			this.expanded = expanded;
		}

		public boolean isExpanded() {
			return expanded;
		}

		public String getType() {
			return type;
		}

		public void setType(String type) {
			this.type = type;
		}

		public IFieldProxy getProxy() {
			return proxy;
		}

		public void setProxy(IFieldProxy proxy) {
			this.proxy = proxy;
		}

		@Override
		public int compareTo(ProxyNode other) {
			if (this.getProxy() instanceof IFieldProxy && other.getProxy() instanceof IFieldProxy) {
				IFieldProxy thisData = (IFieldProxy) this.getProxy();
				IFieldProxy otherData = (IFieldProxy) other.getProxy();
				return thisData.getField().getTypeName().compareTo(otherData.getField().getTypeName());
			}
			return 0;
		}

		public String getDescription() {
			if (proxy != null && !isExpanded()) {
				return proxy.getDescription();
			}
			return "";
		}

		public boolean isTerminal() {
			return !DEFAULTNODETYPE.equals(getType()) && !getType().startsWith("layout");
		}

	}

	@Inject
	protected ETLProjectModule projectModule;

	protected static final Logger log = LogManager.getLogger(UIComponentController.class);

	private ETLComponentEditor<?> editor;
	private static final String DEFAULTNODETYPE = "default";
	private UIComponentModel.UIFieldValue rootValue;
	private DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();

	private TreeModel<ProxyNode> root;

	private Integer pathDepth;
	private String path;
	private Map<UIComponentModel.UIFieldValue, TreeModel<ProxyNode>> lookup = new HashMap<UIComponentModel.UIFieldValue, TreeModel<ProxyNode>>();

	private AtomicLong idGenerator = new AtomicLong();

	public UIComponentController() {
	}

	/**
	 * create a controller instance for a UI ETL component backend
	 * 
	 * @param data
	 *            root node of the UI component representation
	 * @param instance
	 *            persistent component representation (hibernate entity)
	 * @param position
	 */
	public void configure(UIComponentModel.UIFieldValue data, ETLComponentEditor<?> editor, TreeModel<ProxyNode> root) {
		lookup.clear();
		this.editor = editor;
		this.setRootValue(data);
		this.root = root;
		this.path = editor.getSettingsEditor().getPanelPath();
		pathDepth = path.split(":").length;
	}

	public void init() {
		getRootValue().init(); // init root field
		root.setData(new ProxyNode("root", null));
		TreeModel<ProxyNode> dataRoot = root.addChild(new ProxyNode("default", getRootValue()));
		dataRoot.getData().setExpanded(true);
		lookup.put(getRootValue(), dataRoot);
		buildTree(getRootValue().getChildren(), dataRoot);
		expandTree(getExpandedSet(lookup.get(getRootValue())));
	}

	protected void addErrorMessage(String message) {
		addGlobalError(message);
	}

	protected List<String> evaluate(IConnection etlConnection, String annotation) throws ComponentRuntimeException {
		List<String> result = new ArrayList<String>();
		String[] parts = annotation.split(";");
		String[] selectorParts = parts[0].split("\\.");
		if (selectorParts.length == 3) {
			String selector = selectorParts[1];
			String column = selectorParts[2];
			Properties properties = new Properties();
			for (int i = 1; i < parts.length; i++) {
				String[] paramParts = parts[i].split("=");
				if (paramParts.length == 2) {
					if (paramParts[1].startsWith("$")) {
						paramParts[1] = evalXPath(paramParts[1].substring(1), getRootFieldValue()); // XPATH evaluation
					}
					if (paramParts[1] != null) {
						properties.setProperty(paramParts[0], paramParts[1]);
					}
				}
			}
			properties.setProperty("selector", selector);
			properties.setProperty("database", etlConnection.getDatabase());
			IProcessor metadata = null;
			try {
				metadata = etlConnection.getMetadata(properties);
			} catch (com.proclos.etl.core.component.ComponentRuntimeException e) { // fallback when cube does not exist
				properties.remove("cube");
				metadata = etlConnection.getMetadata(properties);
			}
			if (metadata != null) {
				Row row = metadata.current();
				List<String> headerList = new ArrayList<String>();
				for (String h : row.getColumnNames()) {
					headerList.add(h.toLowerCase());
				}
				int index = headerList.indexOf(column.toLowerCase());
				if (index == -1) {
					index = headerList.indexOf(column.toLowerCase().replace("_", "")); // fix for some relational
																						// metadata
				}
				if (index != -1) {
					result.addAll(metadata.getColumnValues(index));
				} else {
					log.warn("Column " + column + " is no metadata column.");
				}
			}
		} else if (selectorParts.length == 2 && selectorParts[1].equals("selector")) {
			for (MetadataCriteria c : etlConnection.getMetadataCriterias()) {
				result.add(c.getName());
			}
		} else if (selectorParts.length == 2 && selectorParts[1].equals("filter")) {
			Properties properties = new Properties();
			for (int i = 1; i < parts.length; i++) {
				String[] paramParts = parts[i].split("=");
				if (paramParts.length == 2) {
					if (paramParts[1].startsWith("$")) {
						paramParts[1] = evalXPath(paramParts[1].substring(1), getRootFieldValue()); // XPATH evaluation
					}
					if (paramParts[1] != null) {
						properties.setProperty(paramParts[0], paramParts[1]);
					}
				}
			}
			String name = properties.getProperty("selector");
			if (name != null) {
				for (String s : etlConnection.getMetadataCriteria(name).getFilters()) {
					result.add(s);
				}
			} else {
				log.warn("Selector is not yet choosen.");
			}
		}
		return result;
	}

	protected UIFieldValue getRootFieldValue() {
		return root.getChildren().get(0).getData().getProxy().getField();
	}

	/**
	 * calculate the metadata list for a specific UI field
	 * 
	 * @param module
	 * @param field
	 */
	public List<String> calculateMetadataList(IUIField field) {
		List<String> result = new ArrayList<String>();
		String annotation = field.getAnnotation();
		if (annotation.startsWith("metadata.view")) {// special handling view metadata
			if (annotation.equals("metadata.view")) {
				List<View> viewList = editor.getEntity().getProject().getViews();
				for (View v : viewList) {
					result.add(v.getName());
				}
			}
			if (annotation.equals("metadata.view.dimension.Name")) {
				String viewName = evalXPath("/view", getRootFieldValue());
				List<View> viewList = editor.getEntity().getProject().getViews();
				for (View v : viewList) {
					if (v.getName().equals(viewName)) {
						try {
							result.addAll(ViewLoader.getFilterDimNames(XMLUtil.stringTojdom(v.getComponentXML())));
						} catch (Exception e) {
							log.debug("Filter dimensions of a View not read: " + Errors.describe(e));
						}
					}
					break;
				}
			}
		} else if (annotation.startsWith("metadata.attribute")) {// special handling tree attributes
			try {
				if (editor.getAnalyzer().isTreeSourceRequired()) { // we are a tree transform and want attributes from
																	// our sources
					ConfigManager configManager = ConfigManager.getInstance();
					for (Component s : editor.getEntity().getSources()) {
						String manager = ETLLocatorUtil.getManagerName(editor.getPersistedEntity().getdType(), false);
						Locator locator = new Locator().add(s.getProject().getName()).add(manager).add(s.getName());
						ITreeSource treeSource = (ITreeSource) configManager.getComponent(locator, IContext.defaultName);
						for (IColumn c : treeSource.getAttributes().getColumns()) {
							if (!result.contains(c.getName())) {
								result.add(c.getName());
							}
						}
					}
				} else { // we are a tree build transform and want our own attributes
					org.jdom2.Element element = editor.generateXML();
					IComponent component = (IComponent) ComponentFactory.loadClass(ComponentFactory.getInstance()
									.getComponentDescriptor(element.getAttributeValue("type"),
											ETLLocatorUtil.getManagerName(editor.getPersistedEntity().getdType()))
									.getClassName())
							.getDeclaredConstructor().newInstance();
					IConfigurator configurator = component.getConfigurator();
					configurator.setXML(element, new ArrayList<>());
					if (configurator instanceof IAttributeProvider) {
						IAttributeProvider ap = (IAttributeProvider) configurator;
						for (Attribute a : ap.calculateAttributes()) {
							result.add(a.getName());
						}
					}
				}
				if (annotation.contains("metadata.attribute.sorter")) {
					result.add(NamingUtil.getElementnameElement());
				}
			} catch (Exception e) {
				log.info("Failed to calculate attribute list: " + e.getMessage());
			}
		} else if (annotation.startsWith("metadata.variable")) {// variable list from project
			return editor.findReferenceProject().getVariables().stream().map(v -> v.getName()).collect(Collectors.toList());
		} else {// normal connection metadata
			Connection connection = editor.getEntity() instanceof Connection ? (Connection) editor.getEntity() : editor.getEntity().getConnection();
			if (connection != null) {
				try {
					Locator componentLocator = editor.getLocator();
					Locator connectionLocator = new Locator().add(componentLocator.getRootName()).add(ITypes.Connections).add(connection.getName());
					ConfigManager configManager = ConfigManager.getInstance().spawnReadOnlyInstance(componentLocator.getRootLocator());
					configManager.setValidateOnCreation(false);
					if (configManager.findElement(connectionLocator) == null) { // can only be if we are in connection
																				// module and are a connection ourself
						configManager.add(connectionLocator, editor.generateXML());
					}
					IConnection etlConnection = (IConnection) configManager.getComponent(connectionLocator, IContext.defaultName);
					result = evaluate(etlConnection, annotation);
				} catch (Exception e) {
					log.warn("Metadata cannot be calculated: " + Errors.describe(e), Errors.internal(e));
				}
			} else if (ITypes.Loads.equals(ETLLocatorUtil.getManagerName(editor.getPersistedEntity().getdType()))) { // implicit connection
				try {
					Locator locator = editor.getLocator();
					ConfigManager configManager = ConfigManager.getInstance().spawnReadOnlyInstance(locator.getRootLocator());
					configManager.setValidateOnCreation(false);
					if (configManager.findElement(locator) == null) {
						configManager.add(locator, editor.generateXML());
					}
					ILoad load = (ILoad) configManager.getComponent(locator, IContext.defaultName);
					if (load.getConnection() != null) {
						result = evaluate(load.getConnection(), annotation);
					} else {
						log.warn("Component has no connection.");
					}
				} catch (Exception e) {
					log.warn("Metadata cannot be calculated: " + Errors.describe(e), Errors.internal(e));
				}
			} else {
				log.warn("Component has no connection.");
			}
		}
		return result;
	}

	public List<String> getFileList(String backend) {
		return editor.getFileList(FileLocation.valueOf(backend.toUpperCase()));
	}

	public List<Component> getSources(String category) {
		return editor.getSources(category);
	}

	public List<Component> getConnections(String category) {
		return editor.getConnections(category);
	}

	/**
	 * calculate the possible input value help for a particular UI field
	 * 
	 * @param available
	 * @param extras
	 * @param field
	 * @return
	 */
	public List<ComponentOutput> getInputList(IUIField field) {
		List<ComponentOutput> available = editor.getComponentTypedInputList();
		List<ComponentOutput> extras = editor.getComponentExtraSourcesTypedInputList();
		List<ComponentOutput> result = new ArrayList<ComponentOutput>();
		result.addAll(available);
		if (field.getValue() != null && !field.getValue().toString().isEmpty()) {
			boolean inputPresent = false;
			for (ComponentOutput o : available) {
				if (o.getName().equals(field.getValue())) {
					inputPresent = true;
					break;
				}
			}
			if (!inputPresent) {
				ComponentOutput input = new ComponentOutput();
				input.setName(field.getValue().toString());
				input.setType("?????");
				input.setId(0l);
				result.add(input);
			}
		}
		// check for annotated restriction on a certain source
		String annotation = field.getAnnotation();
		if (annotation.startsWith("input.$")) { // only deliver inputs of certain source. Also consider extra sources
			List<ComponentOutput> allInputs = new ArrayList<ComponentOutput>();
			allInputs.addAll(result);
			if (extras != null) {
				allInputs.addAll(extras);
			}
			String xPath = annotation.substring(7);
			String sourceName = evalXPath(xPath, (UIFieldValue) field.getRoot());
			if (sourceName != null) {
				Iterator<ComponentOutput> i = allInputs.iterator();
				while (i.hasNext()) {
					ComponentOutput o = i.next();
					if (o.getComponent() != null && !sourceName.equals(o.getComponent().getName())) {
						i.remove();
					}
				}
			}
			return allInputs;
		} else if (annotation.startsWith("input.")) { // only deliver inputs of certain source
			String position = annotation.substring(6);
			try {
				Integer pos = Integer.parseInt(position);
				Iterator<ComponentOutput> i = result.iterator();
				while (i.hasNext()) {
					ComponentOutput o = i.next();
					if (!pos.equals(o.getSourcePosition())) {
						i.remove();
					}
				}
			} catch (NumberFormatException e) {
			}
		} else { // deliver inputs with unique name only
			Set<String> uniqueNames = new HashSet<String>();
			Iterator<ComponentOutput> i = result.iterator();
			while (i.hasNext()) {
				ComponentOutput o = i.next();
				if (uniqueNames.contains(o.getName())) {
					i.remove();
				}
				uniqueNames.add(o.getName());
			}
		}
		return result;
	}

	public Component getInstance() {
		return editor.getEntity();
	}

	/**
	 * get the (cached) metadata list for a particular UI field
	 * 
	 * @param module
	 * @param field
	 * @return
	 */
	public List<String> getMetadataList(IUIField field) {
		List<String> result = new ArrayList<String>();
		List<String> metadata = calculateMetadataList(field);
		if (metadata != null) {
			result.addAll(metadata);
		}
		if (field.getValue() != null && !field.getValue().toString().isEmpty() && !result.contains(field.getValue().toString())) {
			result.add(0, field.getValue().toString());
		}
		return result;
	}

	public void initExternalProjectSelection(UIFieldValue selectorField) {
		List<Project> allProjects = projectModule.getList().getMasterData();
		allProjects.sort(Comparator.comparing(p -> p.getName()));

		// --- add only projects with matching connections -----
		List<String> selectionRoot = new ArrayList<String>(allProjects.stream().map(p -> p.getName()).collect(Collectors.toList()));
		selectorField.setSelectionRoot(selectionRoot);
		selectorField.setSelectCallback(() -> {
			editor.externalProjectSet(selectorField);
		});
	}

	public String getTreeNodeType(IUIField field) {
		// --- determine treeNodeType ----------------------
		if (field.isNormalField()) {
			if (field.isBoolean()) {
				return "boolean";
			}
			if (field.isScript()) {
				return "code";
			}
			if (field.isEnum()) {
				return "selection";
			}
			if (field.isInteger()) {
				return "integer";
			}
			if (field.isFloat()) {
				return "float";
			}
			if (field.isFileListening()) {
				return "selection";
			}
			if (field.isEncryptable()) {
				return "string_encrypt";
			}
			return "string";
		} else {
			if (field.isInputField()) {
				return "inputField";
			}
			if (field.isMetadataField()) {
				return "selection";
			}
			if (field.isSourceField()) {
				return field.hasCustomHandle() ? "source" : "selection";
			}
			if (field.isConnectionField()) {
				return field.hasCustomHandle() ? "connection" : "selection";
			}
			if (field.isProjectField()) {
				return "selection";
			}
			if (field.isFileSelector()) {
				return "selection";
			}
		}
		return null;
	}

	public IFieldProxy getFieldProxy(UIFieldValue field) {
		if (field.getParent() != null) {
			IEditComponent<? extends IFieldProxy> editor = field.getParent().getEditComponent(field.getType());
			if (editor != null) {
				for (IFieldProxy item : editor.getItems()) {
					if (field.equals(item.getField())) {
						return item;
					}
				}
			}
		}
		return null;
	}

	private List<ProxyNode> buildAttributes(UIFieldValue field) {
		List<ProxyNode> attributes = new ArrayList<>();
		IFieldProxy proxy = getFieldProxy(field);
		boolean specialProcessed = false;
		for (IFieldProxy af : field.getAttributeList()) {
			// --- process visible Attributes --------------------------
			if (af.getField().isVisible()) {
				String tnType = getTreeNodeType(af.getField());
				// --- create TreeNode -----------------------------
				if (tnType != null) {
					ProxyNode attribute = new ProxyNode(tnType, af);
					attributes.add(attribute);
				}
			} else {
				if (!field.isNormalField() && !specialProcessed && !field.isValueHolder()) {
					if (field.isFunctionField()) {
						ProxyNode name = new ProxyNode("functionName", field.attributes.get("name"));
						attributes.add(name);
						ProxyNode type = new ProxyNode("functionType", proxy);
						attributes.add(type);
					} else {
						// --- process specials of other nodes--------------------------------
						String tnType = getTreeNodeType(field);
						// --- create TreeNode -----------------------------
						if (tnType != null) {
							specialProcessed = true; // just in case of multiple invisible attributes
							ProxyNode attribute = new ProxyNode(tnType, proxy);
							attributes.add(attribute);
						}
					}
				}
			}
		}
		return attributes;
	}

	public TreeModel<ProxyNode> buildNode(TreeModel<ProxyNode> node, UIFieldValue field) {
		if (node != null) {
			for (TreeModel<ProxyNode> c : new ArrayList<>(node.getChildren())) {
				c.remove(); // we cannot clear collection because it is not modifyable
			}
			// --- add attributes if not empty -------------------
			List<ProxyNode> attributes = buildAttributes(field);
			if (!attributes.isEmpty()) {
				TreeModel<ProxyNode> attributesNode = node.addChild(new ProxyNode("layoutGroup1", null));
				attributesNode.getData().setExpanded(true);
				for (ProxyNode an : attributes) {
					attributesNode.addChild(an);
				}
			}
			// --- process Value -------------------------------------------
			if (field.isValueHolder()) {
				// --- create layoutGroup ------------------------
				TreeModel<ProxyNode> values = node.addChild(new ProxyNode("layoutGroup2", null));
				values.getData().setExpanded(true);
				// --- determine treeNodeType ----------------------
				String tnType = getTreeNodeType(field);
				// --- create TreeNode -----------------------------
				if (tnType != null) {
					values.addChild(new ProxyNode(tnType.equals("string") ? "value" : tnType, field));
				}
			}
		}
		return node;
	}

	public List<TreeModel<ProxyNode>> buildTree(List<UIFieldValue> children, TreeModel<ProxyNode> parent) {
		List<TreeModel<ProxyNode>> childNodes = new ArrayList<>(children.size());
		for (int i = 0; i < children.size(); i++) {
			UIComponentModel.UIFieldValue field = children.get(i);
			String nodeType = DEFAULTNODETYPE;
			TreeModel<ProxyNode> node = lookup.get(field);
			if (node == null) {
				IFieldProxy proxy = getFieldProxy(field);
				ProxyNode data = new ProxyNode(nodeType, proxy);
				node = parent.addChild(data);
				lookup.put(field, node);
				buildNode(node, field);
			}
			childNodes.add(node);
			node.getData().setExpanded(editor.isFromScratch() || !(field.isFunctionField() || field.isCompactable()));
			buildTree(field.getChildren(), node);
		}
		return childNodes;
	}

	public void createUI(UIComponentModel.UIFieldValue parent, UIComponentModel.ComplexType type) {
		create(parent, type);
		// just no return value which would cause navigation
	}

	/**
	 * create a new UI field of a given legal type
	 * 
	 * @param parent
	 * @param type
	 */
	public UIComponentModel.UIFieldValue create(UIComponentModel.UIFieldValue parent, UIComponentModel.ComplexType type) {

		IEditComponent<? extends IFieldProxy> editor = parent.getEditComponent(type);
		UIComponentModel.UIFieldValue field = editor.create().getField();
		create(parent, field);
		return field;
	}

	public void create(UIComponentModel.UIFieldValue parent, UIComponentModel.UIFieldValue field) {
		TreeModel<ProxyNode> parentNode = lookup.get(parent);
		for (TreeModel<ProxyNode> child : buildTree(Arrays.asList(field), parentNode)) {
			child.getData().setExpanded(true);
		}
		TreeModel<ProxyNode> node = lookup.get(field);
		if (node != null) {
			node.getData().setExpanded(true);
			expandTree(getExpandedSet(lookup.get(parent)));
			expandTree(getDescendants(node));

			// move to right position
			List<UIComponentModel.UIFieldValue> sortedChildren = parent.getSortedChildren();
			for (int i = 0; i < sortedChildren.size(); i++) {
				if (sortedChildren.get(i).type.isAll() && sortedChildren.get(i).type.getMaxOccurs() != 1) {
					break; // unbounded all (e.g variables) are always at bottom
				}
				int j = parent.getChildrenOfTypes().indexOf(sortedChildren.get(i));
				for (int k = j; k < i; k++) {
					moveDown(sortedChildren.get(i));
				}
				for (int k = i; k < j; k++) {
					moveUp(sortedChildren.get(i));
				}
			}
			parent.setEnabled(true);
			String nodeId = path + ":tree:" + node.getIndex() + ":node";
			PrimeFaces.current().ajax().update(getFullUpdate());
			PrimeFaces.current().executeScript("document.getElementById('" + nodeId + "').scrollIntoView({ block: 'center' });");
		}
	}

	/**
	 * delete an UI field
	 * 
	 * @param toDelete
	 */
	public void delete(UIComponentModel.UIFieldValue toDelete) {
		TreeModel<ProxyNode> childNode = lookup.get(toDelete);
		TreeModel<ProxyNode> parentNode = childNode.getParent();
		IFieldProxy parent = parentNode.getData().getProxy();
		lookup.remove(toDelete);
		childNode.remove();
		parent.getField().deleteChild(toDelete);
	}

	protected String evalXPath(String expression, UIFieldValue field) {
		try {
			Node section = getAsDocument(field);
			if (section != null) {
				DOMXPath fieldExpression = new DOMXPath("/root/" + expression);
				List<?> nodes = fieldExpression.selectNodes(section);
				if (nodes.size() == 1) {
					Node node = (Node) nodes.get(0);
					return node.getTextContent();
				} else {
					// addErrorMessage("Invalid XPath expression found in component definition: " +
					// expression);
				}
			}
		} catch (Exception e) {
			log.warn("XPath " + expression + " cannot be avaluated: " + Errors.describe(e), Errors.internal(e));
		}
		return null;
	}

	public void expandTree() {
		expandTree(getDescendants(root));
	}

	private void expandTree(Set<TreeModel<ProxyNode>> nodeSet) {
		for (TreeModel<ProxyNode> node : nodeSet) {
			node.getData().setExpanded(true);
		}
	}

	private Set<TreeModel<ProxyNode>> getAncestors(TreeModel<ProxyNode> node) {
		Set<TreeModel<ProxyNode>> result = new LinkedHashSet<TreeModel<ProxyNode>>();
		while (node.getParent() != null && !node.getParent().equals(root)) {
			result.add(node.getParent());
			node = node.getParent();
		}
		return result;
	}

	private Set<TreeModel<ProxyNode>> getDescendants(TreeModel<ProxyNode> node) {
		Set<TreeModel<ProxyNode>> result = new LinkedHashSet<TreeModel<ProxyNode>>();
		for (TreeModel<ProxyNode> c : node.getChildren()) {
			result.add(c);
			result.addAll(getDescendants(c));
		}
		return result;
	}

	private Document getAsDocument(UIFieldValue field) {
		try {
			Document document = factory.newDocumentBuilder().newDocument();
			document.appendChild(document.createElement("root"));
			// function have direct root nodes, other components start with empty root node
			for (UIFieldValue node : field.getChildren()) {
				document.getDocumentElement().appendChild(getAsElement(document, node));
			}
			return document;
		} catch (ParserConfigurationException e) {
			log.warn("XML representation cannot be built: " + Errors.describe(e));
			return null;
		}
	}

	private Element getAsElement(Document document, UIFieldValue field) {
		Element e = document.createElement(field.getName());
		for (IFieldProxy a : field.getAttributeList()) {
			if (a.getField().getValue() != null) {
				e.setAttribute(a.getField().getName(), a.getField().getValue().toString());
			}
		}
		for (UIFieldValue child : field.getChildren()) {
			Element c = getAsElement(document, child);
			if (c != null) {
				e.appendChild(c);
			}
		}
		if (field.getChildren().size() == 0) {
			e.setTextContent(field.getValue() != null ? field.getValue().toString() : null);
		}
		return e;
	}

	private Set<TreeModel<ProxyNode>> getExpandedSet(TreeModel<ProxyNode> root) {
		Set<TreeModel<ProxyNode>> result = new HashSet<TreeModel<ProxyNode>>();
		for (TreeModel<ProxyNode> node : root.getChildren()) {
			if (node.getData().isExpanded()) {
				result.addAll(getAncestors(node));
			}
			getExpandedSet(node);
		}
		return result;
	}

	/**
	 * return the carrier tree node. TreeModel<ProxyNode> carry the UI component representations (IUIFields) as data
	 * 
	 * @return
	 */
	public TreeModel<ProxyNode> getRoot() {
		return root;
	}

	public void setRoot(TreeModel<ProxyNode> root) {
		this.root = root;
	}

	/**
	 * gets the root Node of the UI component representation
	 * 
	 * @return
	 */
	public UIComponentModel.UIFieldValue getRootField() {
		if (!root.getChildren().isEmpty()) {
			IFieldProxy data = (IFieldProxy) root.getChildren().get(0).getData();
			return data.getField();
		}
		return null;
	}

	public boolean isRootField(UIComponentModel.UIFieldValue field) {
		return field == null || lookup.get(field).getParent() == null || lookup.get(field).getParent().equals(root);
	}

	public boolean mayDeleteItem(UIComponentModel.UIFieldValue field) {
		if (field == null || field.getParent() == null || field.equals(getRootValue())) {
			return false;
		}
		return field.getParent().getEditComponent(field.getType()).canDeleteItem();
	}

	public boolean mayMove(UIComponentModel.UIFieldValue field) {
		if (field != null) {
			boolean mayMove = field.getType().isSequence() || field.getType().isChoice() || (field.getType().isAll() && field.getType().getMaxOccurs() < 0);
			return mayMove;
		}
		return false;
	}

	public String getDragType(UIComponentModel.UIFieldValue field) {
		if (mayMove(field)) {
			return field.getParent().getTypeName() + field.getTypeName();
		}
		return null;
	}

	private void swapNodes(TreeModel<ProxyNode> node1, TreeModel<ProxyNode> node2) {
		if (node1 != null && node2 != null && node1.getData().getProxy() != null && node2.getData().getProxy() != null) {
			ProxyNode data1 = node1.getData();
			ProxyNode data2 = node2.getData();
			node2.setData(data1);
			node1.setData(data2);
			lookup.remove(data1.getProxy().getField());
			lookup.remove(data2.getProxy().getField());
			lookup.put(data2.getProxy().getField(), node1);
			lookup.put(data1.getProxy().getField(), node2);
			List<TreeModel<ProxyNode>> children1 = new ArrayList<TreeModel<ProxyNode>>(node2.getChildren());
			List<TreeModel<ProxyNode>> children2 = new ArrayList<TreeModel<ProxyNode>>(node1.getChildren());
			node2.getChildren().clear();
			node2.getChildren().addAll(children2);
			node1.getChildren().clear();
			node1.getChildren().addAll(children1);
			// swap editor items
			IEditComponent<? extends IFieldProxy> editor = data1.getProxy().getField().getParent().getEditComponent(data1.getProxy().getField().getType());
			if (editor != null) {
				List<? extends IFieldProxy> items = editor.getItems();
				int index1 = items.indexOf(data1.getProxy());
				int index2 = items.indexOf(data2.getProxy());
				if (index1 >= 0 && index2 >= 0 && index1 != index2) {
					Collections.swap(items, index1, index2);
				}
			}
		}
	}

	// -------------------------------------------------------------------------
	// private void moveNode(..)
	// -------------------------------------------------------------------------
	// routine to move a TreeNode from one place to another
	// -------------------------------------------------------------------------
	public void moveNode(TreeModel<ProxyNode> sourceNode, TreeModel<ProxyNode> destNode, Boolean insertBefore) {

		// --- remove sourceNode from its parent ---------------
		sourceNode.remove();

		// --- calculate index of destination in its parent ----
		TreeModel<ProxyNode> destParent = destNode.getParent();
		int index = destParent.getChildren().indexOf(destNode);

		// --- increment index, if insertion not before --------
		if (!insertBefore) {
			index++;
		}

		// children collection is not modifiable -> rebuild
		List<TreeModel<ProxyNode>> children = new ArrayList<>(destParent.getChildren());
		children.forEach(c -> c.remove());
		children.add(index, sourceNode);
		children.forEach(c -> destParent.addChildNode(c));
	}

	// -------------------------------------------------------------------------
	// private void moveField(..)
	// -------------------------------------------------------------------------
	// routine to move a ComplexFieldValue from one place to another
	// -------------------------------------------------------------------------
	public void moveField(UIFieldValue source, UIFieldValue destination, Boolean insertBefore) {

		// --- remove source from its parent --------------------
		source.getParent().getChildren().remove(source);

		// --- calculate index of destination in its parent ----
		int index = destination.getParent().getChildren().indexOf(destination);

		// --- increment index, if insertion not before --------
		if (!insertBefore) {
			index++;
		}

		// --- add source to destinations parent ---------------
		destination.getParent().getChildren().add(index, source);
	}
	// -------------------------------------------------------------------------

	public void moveDown(UIComponentModel.UIFieldValue field) {
		TreeModel<ProxyNode> node = lookup.get(field);
		TreeModel<ProxyNode> parent = node.getParent();
		IFieldProxy parentField = (IFieldProxy) parent.getData();
		int index = parent.getChildren().indexOf(node);
		TreeModel<ProxyNode> successor = parent.getChildren().get(index + 1);
		swapNodes(node, successor);
		parentField.getField().moveDown(field);
	}

	public void moveUp(UIComponentModel.UIFieldValue field) {
		TreeModel<ProxyNode> node = lookup.get(field);
		TreeModel<ProxyNode> parent = node.getParent();
		IFieldProxy parentField = (IFieldProxy) parent.getData();
		int index = parent.getChildren().indexOf(node);
		TreeModel<ProxyNode> precessor = parent.getChildren().get(index - 1);
		swapNodes(node, precessor);
		parentField.getField().moveUp(field);
	}

	// -------------------------------------------------------------------------

	private <T> TreeModel<T> findTreeNode(TreeModel<T> searchRoot, String rowKey) {
		return TreeUtil.findTreeNode(searchRoot, rowKey);
	}

	public void onFieldDrop(DragDropEvent<?> _event) {
		Security.instance().checkRestriction(Security.EDIT);
		String[] sourceKeyParts = _event.getDragId().split(":");
		String[] destKeyParts = _event.getDropId().split(":");
		String sourceKey = sourceKeyParts[pathDepth + 1];
		String destKey = destKeyParts[pathDepth + 1];
		TreeModel<ProxyNode> sourceNode = findTreeNode(root, sourceKey);
		TreeModel<ProxyNode> destNode = findTreeNode(root, destKey);
		if (sourceNode != null && destNode != null && sourceNode != destNode) {
			boolean insertBefore = !destNode.isLast();
			IFieldProxy source = sourceNode.getData().getProxy();
			IFieldProxy destination = destNode.getData().getProxy();
			moveNode(sourceNode, destNode, insertBefore);
			moveField(source.getField(), destination.getField(), insertBefore);
		}
	}

	public UIComponentModel.UIFieldValue getRootValue() {
		return rootValue;
	}

	public void setRootValue(UIComponentModel.UIFieldValue rootValue) {
		this.rootValue = rootValue;
	}

	protected ETLComponentEditor<?> getEditor() {
		return editor;
	}

	public Map<UIComponentModel.UIFieldValue, TreeModel<ProxyNode>> getLookup() {
		return lookup;
	}

	public String getFullUpdate() {
		return ":" + path + ":root";
	}

	public AtomicLong getIdGenerator() {
		return idGenerator;
	}

}

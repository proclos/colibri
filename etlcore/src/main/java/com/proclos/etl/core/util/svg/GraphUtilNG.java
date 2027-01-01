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

package com.proclos.etl.core.util.svg;

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.FileReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.mxgraph.canvas.mxICanvas;
import com.mxgraph.canvas.mxSvgCanvas;
import com.mxgraph.layout.hierarchical.mxHierarchicalLayout;
import com.mxgraph.model.mxICell;
import com.mxgraph.util.mxCellRenderer;
import com.mxgraph.util.mxCellRenderer.CanvasFactory;
import com.mxgraph.util.mxConstants;
import com.mxgraph.util.mxDomUtils;
import com.mxgraph.util.mxRectangle;
import com.mxgraph.util.mxUtils;
import com.mxgraph.view.mxCellState;
import com.mxgraph.view.mxGraph;
import com.mxgraph.view.mxStylesheet;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.project.IProject;

class GraphUtilNG {

	public enum ViewTypes {
		dependencies, dependants, all
	}

	private static final String STYLE_GROUP_INVALID = "INVALID";
	private static final String STYLE_GROUP_LABEL_NAME = "LABEL_NAME";
	private static final String STYLE_GROUP_LABEL_TYPE = "LABEL_TYPE";
	private static final String STYLE_FOCUS_GROUP_LABEL_NAME = "FOCUS_LABEL_NAME";
	private static final String STYLE_FOCUS_GROUP_LABEL_TYPE = "FOCUS_LABEL_TYPE";
	private static final String STYLE_GROUP_EDGE = "EDGE";
	private static final Logger log = LogManager.getLogger(GraphUtilNG.class);
	boolean validProject = true;
	private Pattern pattern = Pattern.compile("'(.+)'");

	private class MyCellObject {
		private String link;
		private String title;
		private String styleClass;

		public MyCellObject(String link, String title) {
			setLink(link);
			setTitle(title);
		}

		public void setLink(String link) {
			this.link = link;
		}

		public String getLink() {
			return link;
		}

		public void setTitle(String title) {
			this.title = title;
		}

		public String getTitle() {
			return title;
		}

		public String getStyleClass() {
			return styleClass;
		}

		public void setStyleClass(String styleClass) {
			this.styleClass = styleClass;
		}
	}

	private class SVGCanvasFactory extends CanvasFactory {
		public mxSvgCanvas createCanvas(int width, int height) {
			return new mxSvgCanvas(mxDomUtils.createSvgDocument(width, height));
		}
	}

	private class Graph extends mxGraph {
		private Map<Object, List<Object>> subelements = new HashMap<Object, List<Object>>();
		private Object parentElement;

		protected String getLinkForCell(Object cell) {
			mxICell c = (mxICell) cell;
			if (c.getValue() instanceof MyCellObject) {
				MyCellObject cellObject = (MyCellObject) c.getValue();
				return cellObject.getLink();
			}
			/*
			 * if (c.getChildCount() > 0 && c.getValue() != null && (c.getValue().toString().startsWith("http") || c.getValue().toString().startsWith("#") ||
			 * c.getValue().toString().startsWith("javascript"))) { return c.getValue().toString(); }
			 */
			return null;
		}

		public String getToolTipForCell(Object cell) {
			mxICell c = (mxICell) cell;
			if (c.getValue() instanceof MyCellObject) {
				MyCellObject cellObject = (MyCellObject) c.getValue();
				return cellObject.getTitle();
			}
			return null;
		}

		// regroup dom nodes, so that child nodes are grouped with parent node within same anchor node (link)
		protected void cellDrawn(mxICanvas canvas, mxCellState state, Object element, Object labelElement) {
			super.cellDrawn(canvas, state, element, labelElement);
			Node n = ((Element) element).getParentNode();
			Element e = (Element) n;
			if (e.getNodeName().equals("a") && e.getAttribute("xlink:href").contains("javascript")) {
				if (!e.getAttribute("xlink:title").isEmpty()) {
					Element newLink = e.getOwnerDocument().createElement("a");
					newLink.setAttribute("xlink:title", e.getAttribute("xlink:title"));
					newLink.appendChild(e.getElementsByTagName("rect").item(0));
					e.appendChild(newLink);
				}
				e.setAttribute("style", "cursor: pointer;");
				e.setAttribute("onclick", e.getAttribute("xlink:href").replace("javascript:", ""));
				Matcher matcher = pattern.matcher(e.getAttribute("xlink:href"));
				if (matcher.find()) {
					String match = matcher.group();
					e.setAttribute("id", match.substring(1, match.length() - 1));
				}

				e.removeAttribute("xlink:href");
				e.removeAttribute("xlink:title");
				n.getOwnerDocument().renameNode(n, n.getOwnerDocument().getNamespaceURI(), "g");
			}

			mxICell c = (mxICell) state.getCell();

			// --- apply styleClass ----------------------------------
			Object mco = c.getValue();
			String css = "";
			if (mco instanceof MyCellObject) {
				css = ((MyCellObject) mco).getStyleClass();

				// --- set styleClass on <a> ---
				Element px = (Element) n;
				px.setAttribute("class", css);

				// --- set styleClass on <rect> ---
				Element ele = (Element) element;
				ele.setAttribute("class", css);
			}

			if (!c.getParent().equals(this.getDefaultParent())) {
				List<Object> children = subelements.get(parentElement);
				if (children == null) {
					children = new ArrayList<Object>();
					subelements.put(parentElement, children);
				}
				children.add(element);
				children.add(labelElement);
			} else {
				for (Object parent : subelements.keySet()) {
					if (parent instanceof Element) {
						Element p = (Element) parent;
						for (Object child : subelements.get(parent)) {
							Node parentNode = p.getParentNode();
							parentNode.appendChild((Element) child);
						}
					}
				}
				subelements.clear();
				parentElement = element;
			}
		}
	}

	private Properties properties;
	private String componentName;
	private mxGraph graph;
	private int ListMaxX = 0;
	private IProject project;

	public GraphUtilNG(IProject project, String componentName, Properties graphProperties) throws ConfigurationException, ComponentRuntimeException {

		this.project = project;
		this.componentName = componentName.trim();
		this.properties = getDefaultProperties();
		properties.putAll(graphProperties);

	}

	public void generate() throws ConfigurationException, ComponentRuntimeException {
		ViewTypes viewType = parseViewType(properties.getProperty("viewType"));
		graph = new Graph();
		setStyles();

		Map<String, mxICell> cellMap = new HashMap<String, mxICell>();

		/*
		 * // if this is a project if(Locator.parse(componentName).isRoot()){ buildListsView(cellMap); } else
		 */
		if (Locator.parse(componentName).getManager().equals(ITypes.Managers.variables.toString())) {
			buildVariablesView(cellMap);
		} else {

			Set<String> rootComponents = new HashSet<String>();
			List<Object> rootCells = new ArrayList<Object>();

			graph.getModel().beginUpdate();
			boolean onlyDirect = Boolean.parseBoolean(properties.getProperty("onlyDirect"));
			try {
				switch (viewType) {
				case all: {
					Map<String, List<String>> dependants = getComponentDependents(onlyDirect);
					Map<String, List<String>> dependancies = getComponentDependencies(onlyDirect);
					handleRelations(dependants, true, cellMap);
					handleRelations(dependancies, false, cellMap);
					rootComponents = getTerminalDependants(componentName, dependants, rootComponents);
					break;
				}
				case dependencies: {
					// get Graph for dependencies
					Map<String, List<String>> dependancies = getComponentDependencies(onlyDirect);
					handleRelations(dependancies, false, cellMap);
					rootComponents.add(componentName);
					break;
				}
				case dependants: {
					// get Graph for dependants
					Map<String, List<String>> dependants = getComponentDependents(onlyDirect);
					handleRelations(dependants, true, cellMap);
					rootComponents = getTerminalDependants(componentName, dependants, rootComponents);
					break;
				}
				default:
					break;
				}
			} finally {
				graph.getModel().endUpdate();
			}

			for (String root : rootComponents) {
				rootCells.add(cellMap.get(root));
			}

			applyLayout(rootCells);
		}
	}

	public mxGraph getGraph() {
		return graph;
	}

	private void applyLayout(List<Object> rootCells) {
		int orientation = parseInt(properties.getProperty("orientation"));
		mxHierarchicalLayout graphLayout = new mxHierarchicalLayout(graph, orientation);
		graphLayout.execute(graph.getDefaultParent(), rootCells);
	}

	public String getSVG() {
		mxRectangle boundary = graph.getView().getGraphBounds();
		int translateX = 17;
		int translateY = 5;
		boundary.setY(boundary.getY() - translateY);
		boundary.setX(boundary.getX() - translateX);
		boundary.setWidth(Math.max(ListMaxX, boundary.getWidth() + translateX));
		boundary.setHeight(boundary.getHeight() + translateY);
		mxSvgCanvas canvas = (mxSvgCanvas) mxCellRenderer.drawCells(graph, graph.getChildCells(graph.getDefaultParent()), 1, boundary, new SVGCanvasFactory());
		Document document = canvas.getDocument();
		// the stylesheet of the UI and the project documentation (colibriweb css/default/flowgraph.css) selects svg.flowGraph
		document.getDocumentElement().setAttribute("class", "flowGraph");
		TransformerFactory tFactory = TransformerFactory.newInstance();
		Transformer transformer;
		try {
			transformer = tFactory.newTransformer();
			DOMSource source = new DOMSource(document);
			StringWriter writer = new StringWriter();
			StreamResult resultStream = new StreamResult(writer);
			transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
			transformer.setOutputProperty(OutputKeys.METHOD, "xml");
			transformer.setOutputProperty(OutputKeys.INDENT, "yes");
			transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
			transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");
			transformer.transform(source, resultStream);
			writer.close();
			return writer.toString();
		} catch (Exception e) {
			log.warn("Flow graph SVG not written: " + Errors.describe(e), e);
			return null;
		}
	}

	private void setStyles() throws ComponentRuntimeException {
		mxStylesheet stylesheet = graph.getStylesheet();
		Map<String, Object> commonStyle = new HashMap<String, Object>();
		commonStyle.put(mxConstants.STYLE_FONTFAMILY, properties.getProperty("fontFamily"));
		commonStyle.put(mxConstants.STYLE_STROKEWIDTH, parseFloat(properties.getProperty("lineWidth"), "lineWidth"));
		commonStyle.put(mxConstants.STYLE_FONTCOLOR, properties.getProperty("foreground"));
		commonStyle.put(mxConstants.STYLE_STROKECOLOR, "#000000");
		commonStyle.put(mxConstants.STYLE_SHAPE, mxConstants.SHAPE_RECTANGLE);
		commonStyle.put(mxConstants.STYLE_ROUNDED, true);
		commonStyle.put(mxConstants.STYLE_OPACITY, 100);
		commonStyle.put(mxConstants.STYLE_OVERFLOW, "fill");
		commonStyle.put(mxConstants.STYLE_NOLABEL, true);
		// add component specific styles
		for (ITypes.Components c : ITypes.Components.values()) {
			Map<String, Object> style = new HashMap<String, Object>();
			style.putAll(commonStyle);
			style.put(mxConstants.STYLE_FONTCOLOR, properties.getProperty(c.toString() + "Foreground"));
			style.put(mxConstants.STYLE_FILLCOLOR, properties.getProperty(c.toString() + "Background"));
			style.put(mxConstants.STYLE_STROKECOLOR, properties.getProperty(c.toString() + "Border"));
			stylesheet.putCellStyle(c.toString(), style);
		}
		// add invalid style
		Map<String, Object> invalidStyle = new HashMap<String, Object>();
		invalidStyle.putAll(commonStyle);
		invalidStyle.put(mxConstants.STYLE_FONTCOLOR, properties.getProperty("invalidForeground"));
		invalidStyle.put(mxConstants.STYLE_FILLCOLOR, properties.getProperty("invalidBackground"));
		invalidStyle.put(mxConstants.STYLE_STROKECOLOR, properties.getProperty("invalidBorder"));
		stylesheet.putCellStyle(STYLE_GROUP_INVALID, invalidStyle);
		// add component name label style
		Map<String, Object> nameStyle = new HashMap<String, Object>();
		nameStyle.putAll(commonStyle);
		nameStyle.put(mxConstants.STYLE_STROKEWIDTH, 0);
		nameStyle.put(mxConstants.STYLE_OPACITY, 0);
		nameStyle.put(mxConstants.STYLE_FONTSIZE, parseInt(properties.getProperty("fontSizeName")));
		nameStyle.put(mxConstants.STYLE_NOLABEL, false);
		stylesheet.putCellStyle(STYLE_GROUP_LABEL_NAME, nameStyle);
		// add component type label style
		Map<String, Object> typeStyle = new HashMap<String, Object>();
		typeStyle.putAll(commonStyle);
		typeStyle.put(mxConstants.STYLE_STROKEWIDTH, 0);
		typeStyle.put(mxConstants.STYLE_OPACITY, 0);
		typeStyle.put(mxConstants.STYLE_FONTSIZE, parseInt(properties.getProperty("fontSizeType")));
		typeStyle.put(mxConstants.STYLE_NOLABEL, false);
		stylesheet.putCellStyle(STYLE_GROUP_LABEL_TYPE, typeStyle);
		// add edge styles
		Map<String, Object> edgeStyle = new HashMap<String, Object>();
		edgeStyle.put(mxConstants.STYLE_STARTARROW, mxConstants.ARROW_CLASSIC);
		edgeStyle.put(mxConstants.STYLE_ENDARROW, "none");
		edgeStyle.put(mxConstants.STYLE_STROKECOLOR, "#000000");
		stylesheet.putCellStyle(STYLE_GROUP_EDGE, edgeStyle);

		// add component name focus label style
		Map<String, Object> focusnameStyle = new HashMap<String, Object>();
		focusnameStyle.putAll(nameStyle);
		focusnameStyle.put(mxConstants.STYLE_FONTSIZE, parseInt(properties.getProperty("focusfontSizeName")));
		stylesheet.putCellStyle(STYLE_FOCUS_GROUP_LABEL_NAME, focusnameStyle);
		// add component type focus label style
		Map<String, Object> focustypeStyle = new HashMap<String, Object>();
		focustypeStyle.putAll(typeStyle);
		focustypeStyle.put(mxConstants.STYLE_FONTSIZE, parseInt(properties.getProperty("focusfontSizeType")));
		stylesheet.putCellStyle(STYLE_FOCUS_GROUP_LABEL_TYPE, focustypeStyle);

		String focusStyle = properties.getProperty("focusFontStyle").trim();

		if (!focusStyle.isEmpty()) {
			if (focusStyle.equals("bold")) {
				focusnameStyle.put(mxConstants.STYLE_FONTSTYLE, mxConstants.FONT_BOLD);
				focustypeStyle.put(mxConstants.STYLE_FONTSTYLE, mxConstants.FONT_BOLD);
			} else if (focusStyle.equals("italic")) {
				focusnameStyle.put(mxConstants.STYLE_FONTSTYLE, mxConstants.FONT_ITALIC);
				focustypeStyle.put(mxConstants.STYLE_FONTSTYLE, mxConstants.FONT_ITALIC);
			}
		}
	}

	public Properties getDefaultProperties() {
		Properties properties = new Properties();
		properties.setProperty("viewType", "all");
		properties.setProperty("layout", "hierarchy");
		properties.setProperty("orientation", "1");
		properties.setProperty("foreground", "#000000");
		properties.setProperty("projectBackground", "pink");
		properties.setProperty("jobBackground", "#003D8E");
		properties.setProperty("loadBackground", "#409ED1");
		properties.setProperty("transformBackground", "#8AC2D6");
		properties.setProperty("extractBackground", "#92A7B0");
		properties.setProperty("connectionBackground", "#E5EBF3");
		properties.setProperty("invalidBackground", "#FF3333");
		properties.setProperty("projectForeground", "#FFFFFF");
		properties.setProperty("jobForeground", "#FFFFFF");
		properties.setProperty("loadForeground", "#000000");
		properties.setProperty("transformForeground", "#000000");
		properties.setProperty("extractForeground", "#000000");
		properties.setProperty("connectionForeground", "#000000");
		properties.setProperty("focusprojectForeground", "#000000");
		properties.setProperty("focusjobForeground", "#FFFFFF");
		properties.setProperty("focusloadForeground", "#000000");
		properties.setProperty("focustransformForeground", "#000000");
		properties.setProperty("focusextractForeground", "#000000");
		properties.setProperty("focusconnectionForeground", "#000000");
		properties.setProperty("invalidForeground", "#FFFFFF");
		properties.setProperty("projectBorder", "#000000");
		properties.setProperty("jobBorder", "#000000");
		properties.setProperty("loadBorder", "#000000");
		properties.setProperty("transformBorder", "#000000");
		properties.setProperty("extractBorder", "#000000");
		properties.setProperty("connectionBorder", "#000000");
		properties.setProperty("foregroundDetail", "#C30000");
		properties.setProperty("projectForegroundDetail", "#C30000");
		properties.setProperty("jobForegroundDetail", "#C30000");
		properties.setProperty("loadForegroundDetail", "#C30000");
		properties.setProperty("transformForegroundDetail", "#C30000");
		properties.setProperty("extractForegroundDetail", "#C30000");
		properties.setProperty("connectionForegroundDetail", "#C30000");
		properties.setProperty("invalidBorder", "#C30000");
		properties.setProperty("invalidText", "#FF3333");
		properties.setProperty("invalidLineWidth", "2");
		properties.setProperty("fontSizeName", "11");
		properties.setProperty("fontSizeType", "9");
		properties.setProperty("fontSizeTitle", "11");
		properties.setProperty("focusfontSizeName", "12");
		properties.setProperty("focusfontSizeType", "10");
		properties.setProperty("fontFamily", "Arial");
		properties.setProperty("cellPadding", "10");
		properties.setProperty("linkPrefix", "http://localhost/");
		properties.setProperty("lineWidth", "1");
		properties.setProperty("lineWidthFocus", "3");
		properties.setProperty("onClick", "");
		properties.setProperty("tooltip", "none");
		properties.setProperty("focusFontStyle", "bold");
		properties.setProperty("onlyDirect", "false");

		try {
			String fileName = Settings.getConfigDir() + File.separator + "svg.properties";
			Properties fileproperties = new Properties();
			try (FileReader reader = new FileReader(fileName)) {
				fileproperties.load(reader);
			}
			properties.putAll(fileproperties);
		} catch (Exception e) {
			log.info("svg.properties is not found, hardcoded values will be used as a default");
		}
		return properties;
	}

	private ViewTypes parseViewType(String name) throws ConfigurationException {
		ViewTypes type;
		try {
			type = ViewTypes.valueOf(name);
		} catch (Exception e) {
			throw new ConfigurationException("Invalid View Type " + name, e);
		}
		return type;
	}

	private int parseInt(String value) {
		try {
			return Integer.parseInt(value);
		} catch (Exception e) {
			return 0;
		}
	}

	private float parseFloat(String number, String name) throws ComponentRuntimeException {
		try {
			return Float.valueOf(number);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Parameter " + name + " with value " + number + " must be a number!", e);
		}
	}

	private boolean hasType(String component, String type) {
		return Locator.parse(component).getType().equals(type);
	}

	private void buildVariablesView(Map<String, mxICell> cellMap) throws ComponentRuntimeException, ConfigurationException {
		int minX = 0;
		int minY = 0;
		double maxXInType = 0;

		Locator loc = Locator.parse(componentName);
		// cschw: new variable resolvement code
		for (IComponent c : project.getModelComponents()) {
			List<String> varPerComponent = c.getConfigurator().getResolvedVariables();
			for (String s : varPerComponent) {
				if (s.equals(loc.getName())) {
					mxICell cell = addCell(c.getLocator().toString(), cellMap);
					if (cell != null) {
						cell.getGeometry().setY(minY);
						cell.getGeometry().setX(minX);
						minY += 50;
						maxXInType = Math.max(maxXInType, minX + cell.getGeometry().getWidth());
					}
				}
			}
		}
		ListMaxX = (int) maxXInType + 20;
	}

	private Map<String, List<String>> modifyDependencyMap(Map<String, List<String>> map, String fromComp, String toComp) {
		class DepChange {
			String key;
			String value;

			DepChange(String from, String to) {
				this.key = from;
				this.value = to;
			}
		}

		// Remove dependencies between connections and load, except if Flow Graph is done for connection or load
		if (!hasType(componentName, fromComp) && !hasType(componentName, toComp)) {
			HashSet<DepChange> changeSet = new HashSet<DepChange>();
			for (Map.Entry<String, List<String>> entry : map.entrySet())
				if (hasType(entry.getKey(), fromComp))
					for (String value : entry.getValue())
						if (hasType(value, toComp))
							changeSet.add(new DepChange(entry.getKey(), value));

			if (changeSet.size() > 0)
				map = cloneMap(map);

			for (DepChange vp : changeSet)
				map.get(vp.key).remove(vp.value);

		}
		return map;
	}

	private Map<String, List<String>> getComponentDependencies(boolean onlyDirect) {
		Map<String, List<String>> map;
		if (onlyDirect) {
			map = new HashMap<String, List<String>>();
			map.put(componentName, project.getDirectDependencies(componentName, false));
		} else {
			map = project.getAllDependencies(componentName, false);
			map = modifyDependencyMap(map, "load", "connection");
		}
		return map;
	}

	private Map<String, List<String>> getComponentDependents(boolean onlyDirect) {
		Map<String, List<String>> map;
		if (onlyDirect) {
			map = new HashMap<String, List<String>>();
			map.put(componentName, project.getDirectDependents(componentName, false));
		} else {
			map = project.getAllDependents(componentName, false);
			map = modifyDependencyMap(map, "connection", "load");
		}
		return map;
	}

	private Map<String, List<String>> cloneMap(Map<String, List<String>> orignMap) {
		Map<String, List<String>> map = new HashMap<String, List<String>>();
		for (String key : orignMap.keySet()) {
			ArrayList<String> list = new ArrayList<String>();
			list.addAll(orignMap.get(key));
			map.put(key, list);
		}
		return map;
	}

	private String getConfigString(String qname) {
		try {
			org.jdom2.Element element = (org.jdom2.Element) ConfigManager.getInstance().findElement(Locator.parse(qname)).clone();
			element.removeAttribute("modified");
			element.removeAttribute("modifiedBy");
			StringWriter writer = new StringWriter();
			org.jdom2.Document document = new org.jdom2.Document();
			document.setRootElement(element);
			XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true));
			outputter.output(document, writer);
			return writer.toString();
		} catch (Exception e) {
			return "no config found.";
		}
	}

	private mxICell addCell(String qname, Map<String, mxICell> addedComponents) {
		try {
			Locator l = Locator.parse(qname);
			String componentType = l.getType();
			String componentImplementation = ConfigManager.getInstance().get(l).getAttributeValue("type", "");
			String componentNameLabel = l.getName();
			String componentTypeLabel = componentType.substring(0, 1).toUpperCase() + componentType.substring(1) + ": " + componentImplementation;

			double detailMaxWidth = 0;

			String styleName = STYLE_GROUP_LABEL_NAME;
			String styleType = STYLE_GROUP_LABEL_TYPE;
			if (qname.equals(this.componentName)) {
				styleName = STYLE_FOCUS_GROUP_LABEL_NAME;
				styleType = STYLE_FOCUS_GROUP_LABEL_TYPE;
			}

			double typeLabelWidth = mxUtils.getLabelSize(componentTypeLabel, graph.getStylesheet().getStyles().get(styleType), true, 1.0).getWidth();
			double nameLabelWidth = mxUtils.getLabelSize(componentNameLabel, graph.getStylesheet().getStyles().get(styleName), true, 1.0).getWidth();
			double containerWidth = Math.max(detailMaxWidth, Math.max(typeLabelWidth, nameLabelWidth)) + 2 * parseInt(properties.getProperty("cellPadding"));

			String style = componentType;
			IComponent comp = project.getContext().getComponent(Locator.parse(qname));
			if (comp != null && comp.isDirty(true)) {
				style = "invalid";
			}

			String onClick = properties.getProperty("onClick").replace("%", l.toString());
			String link = properties.getProperty("linkPrefix") + l.toString(); // add custom rendered link
			String containerValue = onClick.isEmpty() ? link : "javascript:" + onClick;// +";return false;";
			// title used for tooltip
			String title = (properties.getProperty("tooltip").equalsIgnoreCase("xml")) ? getConfigString(qname) : "";
			MyCellObject cellObject = new MyCellObject(containerValue, title);
			mxICell cellContainer = (mxICell) graph.insertVertex(graph.getDefaultParent(), null, cellObject, 0, addedComponents.size() * 50, containerWidth, 40,
					componentType);

			Object obj = cellContainer.getValue();
			if (obj instanceof MyCellObject) {
				MyCellObject mobj = (MyCellObject) obj;
				// christian: never show project as active
				if (qname.equals(this.componentName) && !Locator.parse(qname).isRoot()) {
					mobj.setStyleClass(style + " active");
				} else {
					mobj.setStyleClass(style);
				}
			}

			// apply labels
			String color = ";" + mxConstants.STYLE_FONTCOLOR + "=" + properties.getProperty(componentType + "Foreground");
			graph.insertVertex(cellContainer, null, componentTypeLabel, 0, 5, containerWidth, 15, styleType + color);
			graph.insertVertex(cellContainer, null, componentNameLabel, 0, 20, containerWidth, 20, styleName + color);

			addedComponents.put(qname, cellContainer);
			return cellContainer;
		} catch (Exception e) {
			log.error("Failed to add cell " + qname + " to graph: " + Errors.describe(e), Errors.internal(e));
		}
		return null;
	}

	private void addEdge(mxICell source, mxICell target, boolean withArrow, boolean forward, boolean visible) {
		// Create Edge
		mxICell edge = null;
		if (!forward) {
			edge = (mxICell) graph.insertEdge(graph.getDefaultParent(), null, "", source, target, STYLE_GROUP_EDGE);
		} else {
			edge = (mxICell) graph.insertEdge(graph.getDefaultParent(), null, "", target, source, STYLE_GROUP_EDGE);
		}

		if (!visible)
			edge.setVisible(false);
	}

	private void handleRelations(Map<String, List<String>> map, boolean forward, Map<String, mxICell> addedComponents) throws ComponentRuntimeException {
		handleRelations(componentName, map, forward, addedComponents, new HashSet<String>());
	}

	private void handleRelations(String qname, Map<String, List<String>> map, boolean forward, Map<String, mxICell> addedComponents,
			HashSet<String> componentSet) throws ComponentRuntimeException {
		List<String> list = map.get(qname);
		if (list != null && !componentSet.contains(qname)) {
			componentSet.add(qname);
			if (!addedComponents.containsKey(qname)) {
				addCell(qname, addedComponents);
			}
			for (String s : list) {
				if (!addedComponents.containsKey(s)) {
					addCell(s, addedComponents);
				}
				addEdge(addedComponents.get(qname), addedComponents.get(s), true, forward, true);
				handleRelations(s, map, forward, addedComponents, componentSet);
			}
		}
	}

	private Set<String> getTerminalDependants(String componentName, Map<String, List<String>> map, Set<String> terminals) {
		List<String> list = map.get(componentName);
		if (list != null && !list.isEmpty()) {
			for (String s : list) {
				getTerminalDependants(s, map, terminals);
			}
		} else {
			terminals.add(componentName);
		}
		return terminals;
	}
}

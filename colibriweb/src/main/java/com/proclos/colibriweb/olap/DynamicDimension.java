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

package com.proclos.colibriweb.olap;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.colibriweb.ISelector;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.joc.IAttributeManager;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;

public class DynamicDimension implements ISelector, IAttributeManager {

	private static final Logger log = LogManager.getLogger(DynamicDimension.class);
	/** how many of a layout's unresolved element paths the log names; the rest is only counted */
	private static final int MAX_LOGGED_UNRESOLVED = 10;

	private IDimension dimension = null;
	private int currentIndex = 0;
	private IDatabase database;
	private int maxChildNodes = Integer.MAX_VALUE;
	private ManagedDimension managedDimension;
	private Map<String, IAttribute> syntheticAttributes = new LinkedHashMap<>();
	private Map<String, IAttribute> calculatedAttributes = new LinkedHashMap<>();
	private boolean expanded = false;
	private DynamicForrest dynamicForrest;
	private DynamicForrest dynamicForrestBackup;
	private ElementSelectionHandler selectionHandler = new ElementSelectionHandler();
	private ElementSelectionHandler selectionHandlerBackup;
	private boolean overlay = false;

	public DynamicDimension(DynamicDimension other) {
		dimension = other.dimension;
		dynamicForrest = new DynamicForrest(other.dynamicForrest); // same forrest with different selection handler
		dynamicForrestBackup = other.dynamicForrestBackup;
		selectionHandlerBackup = other.selectionHandlerBackup;
		overlay = other.overlay;
		database = other.database;
		selectionHandler = dynamicForrest.getSelectionHandler(); // use new selection handler from forrest
		managedDimension = other.managedDimension;
		syntheticAttributes = other.syntheticAttributes;
		maxChildNodes = other.maxChildNodes;
		expanded = other.expanded;
		initCalculatedAttributes(); // reinit a local childcount attribute with this new instance.
		selectionHandler.setAttribute(getAttributeByName(selectionHandler.getSelectedAttribute())); // reselect attribute
	}

	public DynamicDimension(ManagedDimension managedDimension, IDimension dimension) throws ComponentRuntimeException {
		this.managedDimension = managedDimension;
		this.database = managedDimension.getConnection().getDatabase();
		this.dimension = dimension;
		initCalculatedAttributes();
	}

	/** For a dimension whose database is at hand (tests): no connection is opened. */
	DynamicDimension(ManagedDimension managedDimension, IDimension dimension, IDatabase database) {
		this.managedDimension = managedDimension;
		this.database = database;
		this.dimension = dimension;
		initCalculatedAttributes();
	}

	private void initCalculatedAttributes() {
		ChildcountAttribute ca = new ChildcountAttribute(this);
		calculatedAttributes.put(ca.getName(), ca);
	}

	public void setDynamicForrest(DynamicForrest dynamicForrest, boolean overlay) {
		if (overlay) {
			this.dynamicForrestBackup = this.dynamicForrest;
			this.selectionHandlerBackup = this.selectionHandler; // backup selection handler independently, because we may have set it differently for this dimension than in shared forrest.
		}
		this.dynamicForrest = dynamicForrest;
		this.selectionHandler = dynamicForrest.getSelectionHandler();
		this.overlay = overlay;
	}

	public DynamicForrest removeOverlayForrest() {
		if (overlay) {
			DynamicForrest overlayForrest = this.dynamicForrest;
			this.overlay = false;
			this.dynamicForrest = this.dynamicForrestBackup;
			this.selectionHandler = this.selectionHandlerBackup;
			this.dynamicForrestBackup = null;
			this.selectionHandlerBackup = null;
			return overlayForrest;
		}
		return null;
	}

	public DynamicForrest getDynamicForrest() {
		return dynamicForrest;
	}

	public boolean isOverlay() {
		return overlay;
	}

	/** Each element once, for the members a dashboard filter passes on. */
	private Map<IElement, List<String>> getDescendants(IElement element, List<String> path, boolean recursive, int level) {
		Map<IElement, List<String>> map = new LinkedHashMap<>();
		map.put(element, path);
		for (IElement c : element.getChildren()) {
			List<String> childPath = new ArrayList<String>(path);
			childPath.add(c.getName());
			if (recursive && level > 1) {
				map.putAll(getDescendants(c, childPath, recursive, level - 1));
			} else {
				map.put(c, childPath);
			}
		}
		return map;
	}

	/** What an element opened to {@code level} levels shows below it, in order: one of several parents below each of them, as when opened by hand. */
	private static void addOpened(IElement element, List<String> path, int level, List<ElementWrapper> result) {
		for (IElement c : element.getChildren()) {
			result.add(new ElementWrapper(c, path.toArray(String[]::new)));
			if (level > 1) {
				List<String> childPath = new ArrayList<>(path);
				childPath.add(c.getName());
				addOpened(c, childPath, level - 1, result);
			}
		}
	}

	private void setAttributeSelection(Element config) {
		String attributeName = config.getAttributeValue("attribute", "");
		if (!attributeName.isEmpty()) {
			IAttribute a = getAttributeByName(attributeName);
			if (a == null) { // fallback to id of ManagedAttribute
				String attributeId = config.getAttributeValue("attributeId", "");
				if (!attributeId.isEmpty()) {
					Optional<IAttribute> synAttribute = syntheticAttributes.values().stream().filter(attr -> String.valueOf(attr.getId()).equals(attributeId))
							.findAny();
					if (synAttribute.isPresent()) {
						a = synAttribute.get();
					}
				}
			}
			selectionHandler.setAttribute(a);
		}
	}

	public void initFromConfig(Element config) throws ComponentRuntimeException {
		initFromConfig(config, null);
	}

	/**
	 * @param context who is loading (e.g. "view 4711"), only used to make the warning about
	 *                unresolvable elements traceable; may be null
	 */
	public void initFromConfig(Element config, String context) throws ComponentRuntimeException {
		long timestamp = System.currentTimeMillis();
		// restriction manager may already have populated selection. just restrict filter element to more specific element is set matching in restriction
		boolean prepopulated = !selectionHandler.getSelectedElementObjects().isEmpty();
		if (dimension == null) {
			return;
		}
		setAttributeSelection(config);
		Map<String, Set<List<String>>> expansions = new HashMap<>();
		Element exps = config.getChild("expansions");
		if (exps != null) {
			for (Element exp : exps.getChildren("expansion")) {
				String name = exp.getAttributeValue("name");
				Set<List<String>> expansionPaths = new HashSet<>();
				expansions.put(name, expansionPaths);
				for (Element paths : exp.getChildren("paths")) {
					List<String> pathList = new ArrayList<>();
					for (Element p : paths.getChildren("p")) {
						pathList.add(p.getText());
					}
					// added once filled: added empty, a list equal to one already there (the empty section) was dropped,
					// so every section after a <paths/> was lost and the rows expanded there not shown (fixed 2026-11-22)
					expansionPaths.add(pathList);
				}
			}
		}
		List<String> unresolved = new ArrayList<>();
		// layout version 2: open entries stand for the element and its current children (LayoutOpenings); the items are
		// the entries version 1 stored one by one, so the loop below is the same for both
		boolean opens = config.getChildren("e").stream().anyMatch(c -> c.getAttribute(LayoutOpenings.OPEN) != null);
		List<LayoutOpenings.Item> items = opens ? LayoutOpenings.items(config, layoutTree()) : null;
		List<Element> entries = opens ? List.of() : config.getChildren("e");
		int count = opens ? items.size() : entries.size();
		for (int index = 0; index < count; index++) {
			Element c = opens ? null : entries.get(index);
			LayoutOpenings.Item item = opens ? items.get(index) : null;
			String selectedAsFilter = opens ? String.valueOf(item.active()) : c.getAttributeValue("active", "false");
			String path = opens ? item.path() : c.getText();
			String[] stringArray = PaloLibUtil.stringPathToStringArray(path);
			String ename = stringArray[stringArray.length - 1];
			IElement element = getElementByName(ename);
			if (element == null) { // a class or the rest of a ranking: an element of its tree, not of the dimension
				element = getRankingElement(stringArray);
			}
			if (element == null && c != null) { // search dynamic element via id (version 1)
				String dynId = c.getAttributeValue("dynId");
				if (dynId != null) {
					try {
						String byId = getDynamicForrest().getTreeNameById(Long.parseLong(dynId)); // without building the others
						Optional<ITreeManager> dynTree = byId != null ? Optional.ofNullable(getDynamicForrest().getTreeManagerInternal(byId))
								: getDynamicForrest().getAll().stream().filter(t -> String.valueOf(t.getId()).equals(dynId)).findAny();
						if (dynTree.isPresent()) {
							ITreeManager manager = dynTree.get();
							element = manager.getElementByName(manager.getName());
						}
					} catch (Exception e) {
						log.debug("Dynamic element of the layout not resolved: " + Errors.describe(e));
					}
					;
				}
			}
			if (element != null) {
				ElementWrapper e = new ElementWrapper();
				e.setElement(element);
				e.setParentPath(ArrayUtils.subarray(stringArray, 0, stringArray.length - 1));
				Set<List<String>> expansionPaths = opens ? item.blockPath() : expansions.get(ename);
				if (expansionPaths != null) {
					e.getBlockPath().addAll(expansionPaths);
				}
				if (!prepopulated) {// normal case - no restriction
					selectionHandler.getSelectedElementObjects().add(e);
					if (selectedAsFilter.equalsIgnoreCase("true")) {
						selectionHandler.setSelectedFilterElement(e);
					}
				} else {// restricted case - only set filter in case normal element is in restriction set.
					if (!e.isArteficial() && selectedAsFilter.equalsIgnoreCase("true")) {
						selectionHandler.setSelectedFilterElement(e);
					}
				}
			} else {
				unresolved.add(c != null && c.getAttributeValue("dynId") != null ? path + " (dynId " + c.getAttributeValue("dynId") + ")" : path);
			}
		}
		if (!unresolved.isEmpty()) {
			// the layout keeps referencing these, but they are silently left out of what the user sees
			String message = (context != null ? context + ": " : "") + "dimension " + getName() + ": skipped " + unresolved.size()
					+ " selected element(s) that no longer resolve: " + unresolved.stream().limit(MAX_LOGGED_UNRESOLVED).collect(Collectors.joining(", "))
					+ (unresolved.size() > MAX_LOGGED_UNRESOLVED ? ", ... (" + (unresolved.size() - MAX_LOGGED_UNRESOLVED) + " more)" : "");
			if (prepopulated) {
				log.debug(message + " (access-restricted dimension, may simply be outside the restriction)");
			} else if (com.proclos.colibriweb.util.LogOnce.firstToday("unresolved\u0001" + context + "\u0001" + getName() + "\u0001" + unresolved.size())) {
				// once per view, dimension and day (view-layout-storage.md §5.4): filter views of dashboards load on every
				// page view and are rarely saved, so the same warning filled the log; the conversion run lists them all
				log.warn(message + " (logged once a day)");
			} else {
				log.debug(message);
			}
		}
		if (selectionHandler.getSelectedElementObjects().isEmpty()) {
			addRootElements(selectionHandler);
		}
		// measures
		initAttributes(config);
		if (managedDimension.isTimeDimension()) {
			selectionHandler.backup(); // save original time elements set to prevent override with calendar
		}
		log.debug("Initialized dimension " + getName() + " in " + (System.currentTimeMillis() - timestamp) + " ms with "
				+ selectionHandler.getSelectedElementObjects().size() + " selected elements.");
	}

	private void openDynamicElements(ElementSelectionHandler selected, Set<ITreeManager> present) {
		if (!present.isEmpty()) {
			Set<String> open = new HashSet<>();
			Set<IElement> elementsPresent = new HashSet<>();
			Map<String, ITreeManager> lookup = new HashMap<String, ITreeManager>();
			for (ITreeManager manager : present) {
				lookup.put(manager.getName(), manager);
				IElement e = manager.getElementByName(manager.getName());
				elementsPresent.add(e);
				if (!e.isVisible() || ElementExpansion.FORCED.equals(manager.getExpansion())) { // force open, even if not saved as open
					open.add(manager.getName());
				}
			}
			Set<ElementWrapper> toRemove = new HashSet<>();
			for (ElementWrapper w : selected.getSelectedElementObjects()) {
				if (w.getPath().length > 1) {
					IElement element = getElementByName(w.getPath()[0]);
					if (element != null && elementsPresent.contains(element)) { // only refresh synthetic elements present in view. keep detached descendants
						open.add(w.getPath()[0]);
						toRemove.add(w);
					}
				}
			}
			// this is much faster than removal...
			List<ElementWrapper> strippedSelection = new ArrayList<ElementWrapper>(selected.getSelectedElementObjects().size() - toRemove.size());
			for (ElementWrapper w : selected.getSelectedElementObjects()) {
				if (!toRemove.contains(w)) {
					strippedSelection.add(w);
				}
			}
			selected.getSelectedElementObjects().clear(); // remove all present descendants of dynamic element
			selected.getSelectedElementObjects().addAll(strippedSelection);
			for (String o : open) { // re-add all currently present descendants
				IElement element = getElementByName(o);
				if (element != null) {
					int position = Math.max(0, selected.getElementIndex(element));
					ITreeManager treeManager = lookup.get(element.getName());
					if (!ElementExpansion.RESTRICTED.equals(treeManager.getExpansion())) {
						int openDepth = treeManager != null ? treeManager.getOpenLevelsCount() : Integer.MAX_VALUE - 1;
						// --- correct openDepth when Sum-Element is hidden ---
						if (!element.isVisible()) {
							openDepth++;
						}
						// -----------------------------------------------------
						List<ElementWrapper> readd = new ArrayList<>();
						addOpened(element, Arrays.asList(element.getName()), openDepth, readd);
						selected.getSelectedElementObjects().addAll(position + 1, readd);
					}
				}
			}
			log.debug("Dimension '{}' expanded elements ({}): {}", getName(), selected.getSelectedElementObjects().size(), selected.getSelectedElementObjects()
					.stream().map(ew -> ew.getElement() != null ? ew.getElement().getName() : "null").limit(5).collect(Collectors.joining(", ")));
		}
	}

	public List<ElementWrapper> getDescendantWrappers(IElement element, List<String> elementPath, int openDepth, boolean withHierachy) {
		int elementDepth = PaloLibUtil.getElementDepth(element);
		Map<IElement, List<String>> lookup = getDescendants(element, elementPath, true, openDepth);
		lookup.remove(element); // do not readd dynElement itself
		List<ElementWrapper> result = new ArrayList<>(lookup.size());
		for (IElement desc : lookup.keySet()) {
			ElementWrapper e = new ElementWrapper();
			e.setElement(desc);
			List<String> path = lookup.get(desc);
			List<String> parentpath = path.subList(0, path.size() - 1);
			e.setParentPath(parentpath.toArray(new String[parentpath.size()]));
			if (withHierachy) {
				result.add(e);
			} else {
				IElement dimElement = getDimension().getElementByName(desc.getName());
				int depth = PaloLibUtil.getElementDepth(dimElement);
				if (depth - elementDepth >= openDepth) {
					result.add(e);
				}
			}
		}
		;
		return result;
	}

	private IDimension getManagerForElement(IElement e) {
		IElement element = dimension.getElementByName(e.getName());
		if (element != null) {
			return dimension;
		} else {
			return dynamicForrest.getTreeManager(e.getName());
		}
	}

	private IDimension getManagerForElement(ElementWrapper w) {
		return w.isArteficial() ? dynamicForrest.getTreeManager(w.getElement().getName()) : dimension;
	}

	public void initAttributes(Element config) {
		if (managedDimension.isMeasuresDimension() || managedDimension.isTimeDimension()) {
			if (config != null) {
				for (Element a : config.getChildren("a")) { // check attribute
					String aName = a.getAttributeValue("name");
					String eName = a.getAttributeValue("element");
					String value = a.getAttributeValue("value");
					IElement e = getElementByName(eName);
					if (e != null && !StringUtils.isAllEmpty(value)) {
						addAttributeValue(e, aName, value, getManagerForElement(e));
					}
				}
			}
		}
	}

	/**
	 * The default selection: all root elements, the total root first (see {@link TotalRoot}), so that the filter
	 * element, which is the first selected element unless one is chosen, is the dimension's total.
	 */
	public void addRootElements(ElementSelectionHandler selectionHandler) {
		selectionHandler.getSelectedElementObjects().clear();
		selectionHandler.clearSelectedFilterElement();
		IElement[] elements = TotalRoot.rootsTotalFirst(dimension);
		if (elements.length > 0) {
			for (int i = 0; i < elements.length; i++) {
				ElementWrapper e = new ElementWrapper();
				e.setElement(elements[i]);
				selectionHandler.getSelectedElementObjects().add(e);
			}
		}
	}

	public List<IAttribute> getAttributes() {
		List<IAttribute> result = new ArrayList<>();
		result.addAll(Arrays.asList(getDimension().getAttributes()));
		result.addAll(syntheticAttributes.values());
		return result;
	}

	public List<String> getAvailableAttributes() {
		return getAvailableAttributes(true, false);
	}

	public IAttribute getAttributeByName(String name) {
		IAttribute a = syntheticAttributes.get(name); // synthetic attributes defined in managed dimension
		if (a == null) {
			a = calculatedAttributes.get(name); // calculated attributes
		}
		if (a == null) {
			a = getDimension().getAttributeByName(name); // real attributes
		}
		if (a == null && name != null && !name.equals(NamingUtil.getElementnameElement())) { // some other attribute in dynamic element trees
			return new Attribute(name);
		}
		return a;
	}

	public List<String> getAvailableAttributes(boolean includeSynthetix, boolean includeCalculated) {
		List<String> ret = new ArrayList<>();
		for (IAttribute a : getDimension().getAttributes()) {
			boolean addAtt = true;
			if (a.getName().startsWith(NamingUtil.internalPrefix()))
				addAtt = false;
			if (managedDimension.isMeasuresDimension()) {
				if (DimensionMetadataUtil.ATT_MEASUREFORMAT.equals(a.getName()))
					addAtt = false;
			}
			if (addAtt) {
				ret.add(a.getName());
			}
		}
		// add attributes only available in dynamic elements
		for (ITreeManager m : getDynamicForrest().getAll()) {
			for (IAttribute a : m.getAttributes()) {
				if (!(a.getName().startsWith(NamingUtil.internalPrefix())) && !ret.contains(a.getName()))
					ret.add(a.getName());
			}
		}
		// add synthetic attributes
		if (includeSynthetix) {
			ret.addAll(syntheticAttributes.keySet().stream().filter(k -> k != null).collect(Collectors.toList()));
		}
		if (includeCalculated) {
			ret.add(DimensionMetadataUtil.ATT_CHILDREN.getName()); // always add calculated attributes for synthetics definition only
		}
		return ret;
	}

	public int getCurrentIndex() {
		return currentIndex;
	}

	public IDatabase getDatabase() {
		return database;
	}

	public IDimension getDimension() {
		return dimension;
	}

	public String getName() {
		return dimension.getName();
	}

	public ElementSelectionHandler getSelectionHandler() {
		return selectionHandler;
	}

	public void setSelectionHandler(ElementSelectionHandler selectionHandler) {
		this.selectionHandler = selectionHandler;
	}

	public void setCurrentIndex(int currentIndex) {
		this.currentIndex = currentIndex;
	}

	public void setDatabase(IDatabase database) {
		this.database = database;
	}

	public void setDimension(IDimension dimension) {
		this.dimension = dimension;
	}

	public int getMaxChildNodes() {
		return maxChildNodes;
	}

	public void setMaxChildNodes(int maxChildNodes) {
		this.maxChildNodes = maxChildNodes;
	}

	public ITreeManager getSyntheticElements(String name) {
		return dynamicForrest.getTreeManager(name);
	}

	public IDimension getPaloDimension() {
		return getDatabase().getDimensionByName(getName());
	}

	private boolean isOptimizable(IDimension dimension, ElementWrapper e) {
		if (!ElementType.ELEMENT_DYNAMIC.equals(e.getElement().getType()))
			return false;
		if (e.getParentPath().length > 0)
			return false; // only root elements permitted
		if (!ElementOperation.SUM.equals(e.getElement().getOperation()))
			return false;
		if (dimension.hasElementsWithMultipleParents())
			return false;
		if (dimension.getRootElements().length != 1)
			return false;
		ITreeManager manager = getDynamicForrest().getTreeManager(e.getElement().getName());
		if (manager.hasElementsWithMultipleParents())
			return false;
		if (manager.getConsolidationSet(null, false).stream().anyMatch(c -> c.getWeight() != null && c.getWeight() != 1.0))
			return false;
		return true;

	}

	/**
	 * Whether the dimension's total can stand for the tree's sum: the total adds every base element with weight 1, and the tree's
	 * leaves are base elements (a tree of as many consolidated elements has the same count, but not the same sum).
	 */
	static boolean countsBasesOnce(IDimension dimension, IDimension tree) {
		int shared = 0;
		for (IElement e : dimension.getElementsSet()) {
			for (IElement parent : e.getParents()) {
				Double weight = e.getWeight(parent);
				if (weight != null && weight != 1.0) {
					return false;
				}
			}
			if (e.getChildCount() == 0 && tree.getElementByName(e.getName()) != null) {
				shared++;
			}
		}
		return shared == tree.getBaseElementCount();
	}

	private void preprocessSelectionForQuery(IDimension dimension, ElementWrapper e, ElementSelectionHandler handler, boolean isFilter) {
		if (e != null && e.getPaloElementId() == null && e.getElement() != null) {
			if (!e.isArteficial()) {
				IElement paloElement = dimension.getElementByName(e.getElement().getName());
				if (paloElement != null) {
					e.setPaloElementId(paloElement.getId());
				}
			} else {
				e.setPaloElementId(e.getElement().getId()); // not a palo id as default
				e.setSubstitueCalc(null);
				// check if we are able to optimize
				if (isOptimizable(dimension, e)) {
					ITreeManager manager = getDynamicForrest().getTreeManager(e.getElement().getName());
					int localBases = manager.getBaseElementCount();
					int globalBases = dimension.getBaseElementCount();
					if (localBases > globalBases * 0.66 && !countsBasesOnce(dimension, manager)) {
						return;
					}
					if (localBases == globalBases) {
						// we can substitue ourself with native palo root element - performance improvement
						IElement substiuteRoot = dimension.getRootElements()[0];
						e.setPaloElementId(substiuteRoot.getId());
						e.setSubstitueCalc(substiuteRoot);
					} else if (!DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES.equals(manager.getType())
							&& (isFilter || handler.getSelectedElementObjects().size() == 1) && localBases > globalBases * 0.66) {
						// we can build a more efficient element using difference sets
						Set<IElement> elementComplement = new HashSet<>();
						for (IElement dimElement : dimension.getElementsSet()) {
							if (dimElement.getChildCount() == 0 && manager.getElement(dimElement.getName()) == null) {
								elementComplement.add(dimElement);
							}
						}
						// now we have global element set to subtract. see if we can make use of consolidated elements
						Set<IElement> compressedCompliment = null;
						Set<IElement> lastIteration = null;

						do { // find representation with minimum nodes using existing consolidates
							lastIteration = new HashSet<>(elementComplement);
							compressedCompliment = new HashSet<>();
							while (!elementComplement.isEmpty()) {
								Iterator<IElement> iterator = elementComplement.iterator();
								IElement base = iterator.next();
								if (base.getParentCount() > 0) {
									IElement parent = base.getParents()[0]; // we have ensured, that we only have a single parent.
									Set<IElement> children = new HashSet<>(Arrays.asList(parent.getChildren()));
									if (elementComplement.containsAll(children)) { // substitute with consolidate
										compressedCompliment.add(parent);
										elementComplement.removeAll(children);
									} else { // readd self
										compressedCompliment.add(base);
										elementComplement.remove(base);
									}
								} else { // readd self
									compressedCompliment.add(base);
									elementComplement.remove(base);
								}
							}
							elementComplement = compressedCompliment;
						} while (!lastIteration.equals(compressedCompliment));

						if (e.getElement().getChildCount() > (compressedCompliment.size() + 1)) { // we found a possible optimization
							// ensure substitute gets identical ID as original element.
							TreeManager builder = new TreeManager(manager.getName(), new AtomicLong(e.getElement().getId() + 1));
							builder.setAutoCommit(false);
							IElement substitute = builder.addBaseElement(manager.getName(), ElementType.ELEMENT_DYNAMIC);
							IElement fullRoot = builder.addBaseElement(dimension.getRootElements()[0].getName(), ElementType.ELEMENT_NUMERIC);
							builder.addConsolidation(substitute, fullRoot, 1.0);
							for (IElement subtract : compressedCompliment) {
								IElement s = builder.addBaseElement(subtract.getName(), ElementType.ELEMENT_NUMERIC);
								builder.addConsolidation(substitute, s, -1.0);
							}
							e.setSubstitueCalc(substitute);
							builder.commitConsolidations();
							builder.setAutoCommit(true);
						}
					}
				}
			}
		}
	}

	/**
	 * The top-level dynamic elements of the selection whose children a saved layout leaves out ({@link LayoutSlimming}:
	 * open levels, invisible or FORCED; unlike the runtime expansion below, not RESTRICTED). The runtime generates them.
	 */
	public Set<String> getSelfOpeningRoots() {
		Set<String> roots = new HashSet<>();
		for (ElementWrapper e : getSelectionHandler().getSelectedElementObjects()) {
			if (e != null && e.isArteficial() && e.getParentPath().length == 0) {
				ITreeManager manager = getDynamicForrest().getTreeManager(e.getElement().getName());
				if (manager != null && (manager.getOpenLevelsCount() > 0 || !e.getElement().isVisible() || ElementExpansion.FORCED.equals(manager.getExpansion()))) {
					roots.add(e.getElement().getName());
				}
			}
		}
		return roots;
	}

	public ElementSelectionHandler getExpandedSelection() {
		if (!expanded || getSelectionHandler().getExpandedSelection() == null) { // only expand once or if we do not have an expanded selection yet
			ElementSelectionHandler handler = new ElementSelectionHandler();
			handler.setSelectedFilterElement(getSelectionHandler().getSelectedFilterElement());
			handler.getSelectedElementObjects().addAll(getSelectionHandler().getSelectedElementObjects());

			Set<ITreeManager> presentDynamics = new HashSet<>();
			for (ElementWrapper e : handler.getSelectedElementObjects()) {
				if (e != null && e.isArteficial() && e.getParentPath().length == 0) {
					// check if we have to open the element
					ITreeManager manager = getDynamicForrest().getTreeManager(e.getElement().getName());
					if (manager != null && (manager.getOpenLevelsCount() > 0 || !e.getElement().isVisible()
							|| ElementExpansion.FORCED.equals(manager.getExpansion()) || ElementExpansion.RESTRICTED.equals(manager.getExpansion()))) {
						presentDynamics.add(manager);
					}
				}
			}
			openDynamicElements(handler, presentDynamics);
			if (handler.getSelectedElementObjects().isEmpty()) {
				addRootElements(handler);
				// also add in selection handler.
				addRootElements(getSelectionHandler());
			}
			expanded = true;
			getSelectionHandler().setExpandedSelection(handler.getSelectedElementObjects());
			return handler;
		} else {
			ElementSelectionHandler handler = new ElementSelectionHandler();
			handler.setSelectedFilterElement(getSelectionHandler().getSelectedFilterElement());
			handler.getSelectedElementObjects().addAll(getSelectionHandler().getExpandedSelection());
			return handler;
		}
	}

	public void preprocessSelectionForQuery(boolean isFilter) {
		IDimension dimension = getPaloDimension();
		if (dimension != null) {
			ElementSelectionHandler handler = getExpandedSelection(); // ensure we have expanded selection to preprocess
			for (ElementWrapper e : handler.getSelectedElementObjects()) {
				e.setPaloElementId(null);
				preprocessSelectionForQuery(dimension, e, getSelectionHandler(), isFilter);
			}
			// may be a different wrapper than in list due to dynamic element expansion. unless nothing is done here.
			preprocessSelectionForQuery(dimension, handler.getSelectedFilterElement(), getSelectionHandler(), isFilter);
			// preprocess expanded set
			Collection<ElementWrapper> baseSelection = isFilter ? Arrays.asList(handler.getSelectedFilterElement()) : handler.getSelectedElementObjects();
			Set<ElementWrapper> result = new LinkedHashSet<>();
			for (ElementWrapper baseWrapper : baseSelection) {
				if (baseWrapper != null && baseWrapper.getElement() != null) {
					result.add(baseWrapper);
					if (baseWrapper.needsExpansion()) {
						for (IElement c : baseWrapper.getElement().getChildren()) {
							ElementWrapper cw = new ElementWrapper();
							cw.setElement(c);
							cw.setParentPath(baseWrapper.getPath());
							cw.setPaloElementId(c.getId());
							result.add(cw);
						}
					}
				}
			}
			getSelectionHandler().setCalculationSelection(result);
		}

	}

	public boolean isArteficial(String name) {
		return dynamicForrest.getTreeManager(name) != null;
	}

	/**
	 * The children an open layout entry stands for, as the editor's expansion inserts them (LayoutDetail.expandElement):
	 * the element's children up to {@link #getMaxChildNodes()}, none for a RESTRICTED dynamic element.
	 */
	public LayoutOpenings.Tree layoutTree() {
		return path -> {
			String[] p = PaloLibUtil.stringPathToStringArray(path);
			IElement element = getRankingElement(p);
			if (element != null) {
				// a ranking's root, classes and rest as defined, not as calculated: their members change with the data, so
				// a layout keeps them as entries (version 1) and the next calculation reconciles them (applyCalculatedTree);
				// a stored "open" would come back without them
				return Arrays.stream(element.getChildren()).map(IElement::getName).limit(getMaxChildNodes()).toList();
			}
			element = getElementByName(p[p.length - 1]);
			if (element == null || element.getChildCount() == 0) {
				return List.of();
			}
			if (element.getType().isDynamic()) {
				ITreeManager tree = getDynamicTree(element.getName());
				if (tree != null && ElementExpansion.RESTRICTED.equals(tree.getExpansion())) {
					return List.of();
				}
			}
			IElement[] children = element.getChildren();
			List<String> names = new ArrayList<>(Math.min(children.length, getMaxChildNodes()));
			for (int i = 0; i < children.length && i < getMaxChildNodes(); i++) {
				names.add(children[i].getName());
			}
			return names;
		};
	}

	/**
	 * The element a path names inside the definition of a ranking element (its root, a class, the rest), or null: the path
	 * starts with the ranking's tree name. Members are elements of the dimension, found by {@link #getElementByName}.
	 */
	public IElement getRankingElement(String[] path) {
		if (path == null || path.length == 0 || !dynamicForrest.isRanking(path[0])) {
			return null;
		}
		ITreeManager definition = dynamicForrest.getDefinitionTree(path[0]);
		IElement element = definition.getElementByName(path[path.length - 1]);
		return element != null && element.getType().isDynamic() ? element : null;
	}

	/** Whether a layout entry's last name resolves: an element of the dimension, a dynamic element, or a ranking's class or rest. */
	public boolean resolvesLayoutName(String name) {
		if (getElementByName(name) != null) {
			return true;
		}
		for (ITreeManager tree : dynamicForrest.getAll()) {
			if (dynamicForrest.isRanking(tree.getName()) && getRankingElement(new String[] { tree.getName(), name }) != null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Puts the tree calculated for a ranking element in place of its definition in this dimension's forest and brings the
	 * selection to it (plan {@code olap-abc-analysis.md} §6). The ranking's entries keep their place: the root, a class or
	 * the rest point to the new tree's element; an element whose children the selection showed (one of its entries has it
	 * as parent) shows its current members, in the ranking's order and with the sections of the children before (its classes
	 * and rest only as far as the selection had them: they are defined, not data); a member
	 * that is no longer below its parent (it moved to another class, or out of the top) is gone. The filter element points
	 * to the new element as well; a member as filter keeps its element. The expanded selection (what the table shows,
	 * with what was opened there) is brought to the new tree the same way.
	 */
	public void applyCalculatedTree(String name, ITreeManager tree) {
		dynamicForrest.setCalculated(name, tree);
		ElementSelectionHandler handler = getSelectionHandler();
		reconcile(name, tree, handler.getSelectedElementObjects(), 0);
		if (handler.getExpandedSelection() != null) {
			// what the table shows, with the elements opened there (LayoutDetail.checkAction); rebuilt from the selection
			// instead, a ranking that opens by itself would show its first level only and close an opened class again.
			// What opens by itself (as openDynamicElements: FORCED or invisible) opens here to its levels.
			IElement root = tree.getElementByName(name);
			boolean opensItself = root != null && (!root.isVisible() || ElementExpansion.FORCED.equals(tree.getExpansion()));
			int depth = opensItself ? Math.max(1, tree.getOpenLevelsCount()) + (root.isVisible() ? 0 : 1) : 0;
			reconcile(name, tree, handler.getExpandedSelection(), depth);
		}
		ElementWrapper filter = handler.getSelectedFilterElement();
		if (filter != null && filter.getElement() != null && filter.getPath().length > 0 && name.equals(filter.getPath()[0])) {
			IElement element = elementAt(tree, filter.getPath());
			if (element != null) {
				filter.setElement(element);
			} else if (filter.isArteficial()) {
				IElement byName = tree.getElementByName(filter.getElement().getName());
				filter.setElement(byName != null ? byName : tree.getElementByName(name));
			}
		}
	}

	/** Brings one list of entries (the selection or the expanded selection) to the calculated tree, in place. */
	private void reconcile(String name, ITreeManager tree, List<ElementWrapper> selection, int openDepth) {
		Set<List<String>> present = new HashSet<>();
		Set<List<String>> open = new HashSet<>();
		Map<List<String>, ElementWrapper> old = new HashMap<>();
		Map<List<String>, Set<List<String>>> sectionsOfChildren = new HashMap<>();
		for (ElementWrapper w : selection) {
			String[] path = w.getPath();
			if (path.length > 0 && name.equals(path[0])) {
				List<String> p = Arrays.asList(path);
				present.add(p);
				old.put(p, w);
				if (path.length > 1) {
					List<String> parent = Arrays.asList(w.getParentPath());
					open.add(parent);
					sectionsOfChildren.putIfAbsent(parent, w.getBlockPath());
				}
			}
		}
		if (present.isEmpty()) {
			return;
		}
		List<ElementWrapper> result = new ArrayList<>(selection.size());
		for (ElementWrapper w : selection) {
			String[] path = w.getPath();
			if (path.length == 0 || !name.equals(path[0])) {
				result.add(w);
				continue;
			}
			if (path.length > 1 && present.contains(Arrays.asList(w.getParentPath()))) {
				continue; // added below its parent, if still there
			}
			IElement element = elementAt(tree, path);
			if (element == null) {
				continue;
			}
			w.setElement(element);
			result.add(w);
			addOpenChildren(element, Arrays.asList(path), open, old, sectionsOfChildren, result, openDepth);
		}
		selection.clear();
		selection.addAll(result);
	}

	/** The element of the tree at the path: named as the path's last name, below the element its parent path names. */
	private static IElement elementAt(ITreeManager tree, String[] path) {
		IElement element = tree.getElementByName(path[path.length - 1]);
		if (element == null || path.length == 1) {
			return element;
		}
		String parent = path[path.length - 2];
		for (IElement p : element.getParents()) {
			if (p.getName().equals(parent)) {
				return element;
			}
		}
		return null;
	}

	/** {@code openDepth}: the levels that open by themselves (path length up to it), with all their children. */
	private void addOpenChildren(IElement element, List<String> path, Set<List<String>> open, Map<List<String>, ElementWrapper> old,
			Map<List<String>, Set<List<String>>> sectionsOfChildren, List<ElementWrapper> result, int openDepth) {
		boolean opensItself = path.size() <= openDepth;
		if (!opensItself && !open.contains(path)) {
			return;
		}
		IElement[] children = element.getChildren();
		String[] parentPath = path.toArray(String[]::new);
		for (int i = 0; i < children.length && i < getMaxChildNodes(); i++) {
			IElement child = children[i];
			List<String> childPath = new ArrayList<>(path);
			childPath.add(child.getName());
			ElementWrapper cw = old.get(childPath);
			if (cw == null && child.getType().isDynamic() && !opensItself) {
				continue; // a class or the rest: defined, not data; one the selection left out stays out
			}
			if (cw == null) {
				cw = new ElementWrapper(child, parentPath);
				cw.getBlockPath().addAll(sectionsOfChildren.getOrDefault(path, Set.of()));
			} else {
				cw.setElement(child);
			}
			result.add(cw);
			addOpenChildren(child, childPath, open, old, sectionsOfChildren, result, openDepth);
		}
	}

	public ITreeManager getDynamicTree(String dynElementName) {
		return dynamicForrest.getTreeManager(dynElementName);
	}

	public IElement getElementByName(String name) {
		IElement element = dimension.getElementByName(name);
		if (element == null) {
			element = dynamicForrest.getElementByName(name);
		}
		return element;
	}

	public IElement getElementById(long id) {
		IElement element = dimension.getElementById(id);
		if (element == null) {
			// the built trees only: a dynamic element's element ids are made when its tree is built
			for (ITreeManager manager : dynamicForrest.getBuilt()) {
				element = manager.getElementById(id);
				if (element != null) {
					break;
				}
			}
		}
		return element;
	}

	public IElement getElementByName(String name, IElement.ElementType type) {
		if (type.isDynamic()) {
			return dynamicForrest.getElementByName(name);
		} else {
			return dimension.getElementByName(name);
		}
	}

	private void addAttributeValue(IElement element, String attributeName, Object value, IDimension dimension) {
		IAttribute att = dimension.getAttributeByName(attributeName);
		element = dimension.getElementByName(element.getName());
		if (element != null && att != null) {
			dimension.addAttributeValues(att, new IElement[] { element }, new Object[] { value });
		}
	}

	public void addAttributeValue(ElementWrapper element, String attributeName, Object value) {
		addAttributeValue(element.getElement(), attributeName, value, getManagerForElement(element));
	}

	public List<IElement> getAllElements() {
		List<IElement> result = new ArrayList<>();
		result.addAll(Arrays.asList(dimension.getElements()));
		for (ITreeManager dynTree : dynamicForrest.getAll()) {
			result.add(dynTree.getElementByName(dynTree.getName()));
		}
		return result;
	}

	public List<IElement> getRootElements() {
		List<IElement> result = new ArrayList<>();
		result.addAll(Arrays.asList(dimension.getRootElements()));
		for (ITreeManager dynTree : dynamicForrest.getAll()) {
			IElement e = dynTree.getElementByName(dynTree.getName());
			if (e != null) { // non empty tree
				result.add(dynTree.getElementByName(dynTree.getName()));
			} else {
				log.warn("Forrest tree " + dynTree.getName() + " is empty.");
			}
		}
		return result;
	}

	public Set<ElementWrapper> getViewRootElements() {
		Set<String> paths = new HashSet<String>();
		for (ElementWrapper element : selectionHandler.getSelectedElementObjects()) {
			paths.add(element.getStringPath());
		}
		Set<ElementWrapper> result = new LinkedHashSet<>();
		for (ElementWrapper element : selectionHandler.getSelectedElementObjects()) {
			boolean include = true;
			for (String p : element.getAncestorPathes()) {
				if (paths.contains(p)) {
					include = false;
					break;
				}
			}
			if (include) {
				result.add(element);
			}
		}
		return result;
	}

	public ManagedDimension getManagedDimension() {
		return managedDimension;
	}

	public void setManagedDimension(ManagedDimension managedDimension) {
		this.managedDimension = managedDimension;
	}

	public String getFriendlyName() {
		/* inkl. Fallback für fehlende ManagedDimension */
		return getManagedDimension() != null && getManagedDimension().getFriendlyName() != null ? getManagedDimension().getFriendlyName() : getName();
	}

	public String getFriendlyName(String prefix) {
		if (prefix != null && !prefix.isEmpty()) {
			return prefix + " " + getFriendlyName();
		} else
			return getFriendlyName();
	}

	public boolean isPassiveAsFilter() {
		if (isMeasuresDimension() || isTimeDimension())
			return false;
		String filterName = getSelectedFilterElementName();
		IElement[] rootElements = dimension.getRootElements();
		return rootElements.length == 1 && rootElements[0].getName().equals(filterName) && selectionHandler.getSelectedElementObjects().size() == 1;
	}

	public boolean isPassiveSelection() {
		String filterName = getSelectedFilterElementName();
		IElement[] rootElements = dimension.getRootElements();
		return rootElements.length == 1 && rootElements[0].getName().equals(filterName) && selectionHandler.getSelectedElementObjects().size() == 1;
	}

	public void addSyntheticAttribute(IAttribute attribute) {
		syntheticAttributes.put(attribute.getName(), attribute);
	}

	public IAttribute getSyntheticAttribute(String name) {
		return syntheticAttributes.get(name);
	}

	public void removeSyntheticAttribute(String name) {
		if (selectionHandler.getSelectedAttribute() != null && selectionHandler.getSelectedAttribute().equals(name)) {
			selectionHandler.setAttribute(null);
		}
		if (syntheticAttributes.containsKey(name))
			syntheticAttributes.remove(name);
	}

	public boolean isExpanded() {
		return expanded;
	}

	public void setExpanded(boolean expanded) {
		this.expanded = expanded;
	}

	public String getCurrentTimeRange() {
		if (managedDimension.isTimeDimension() && selectionHandler.getSelectedFilterElement() != null) {
			Tuple<String, String> t = DimensionTimeUtil.getElementTimeSpan(selectionHandler.getSelectedFilterElement().getElement());
			return t.getFirst() + " - " + t.getSecond();
		}
		return "";
	}

	public boolean isFiltering(IElement element) {
		if (element != null) {
			IElement dimElement = getDimension().getElementByName(element.getName());
			if (dimElement != null) {
				IElement[] rootElements = dimension.getRootElements();
				return !(rootElements.length == 1 && rootElements[0].getName().equals(dimElement.getName()));
			}
			ITreeManager dynTree = getDynamicTree(element.getName());
			if (dynTree != null && ElementOperation.SUM.equals(element.getAggOperation())) {
				return !element.isVisible() || !dynTree.isCompleteDimension();
			}
		}
		return true;
	}

	public Boolean isFiltering() {
		ElementWrapper ew = selectionHandler.getSelectedFilterElement();
		return ew != null ? isFiltering(ew.getElement()) : false;
	}

	public Map<String, CellFormat> getMeasureFormats(CellFormat defaultFormat) {
		Map<String, CellFormat> result = new HashMap<>();
		if (managedDimension.isMeasuresDimension()) {
			IAttribute att = DimensionMetadataUtil.ATT_MEASUREFORMAT;
			for (IElement ie : getAllElements()) {
				String pattern = null;
				boolean done = false;
				IElement attributeHolder = ie;
				while (!done) {
					try {
						pattern = (String) attributeHolder.getAttributeValue(att);
					} catch (Exception e) {
						// no format attribute on this level: the next one
					}
					if (pattern != null)
						done = true;
					else {
						if (attributeHolder.getParents().length > 0)
							attributeHolder = attributeHolder.getParents()[0];
						else
							done = true;
					}
				}
				result.put(ie.getName(), pattern != null ? ViewFormats.getInstance().getCellFormat(pattern) : defaultFormat);
			}
		}
		return result;
	}

	public String getSelectedFilterElementName() {
		return selectionHandler.getSelectedFilterElement() != null ? selectionHandler.getSelectedFilterElement().getElement().getName() : "-- none --";
	}

	/** The selected filter element as the filter bar shows it (its attribute or label, see ElementLabel). */
	public String getSelectedFilterElementLabel() {
		ElementWrapper selected = selectionHandler.getSelectedFilterElement();
		return selected != null ? selected.toString(selectionHandler.getAttribute()) : "-- none --";
	}

	public int getMaxSelectionDepth() {
		int d = 0;
		for (ElementWrapper w : getSelectionHandler().getSelectedElementObjects()) {
			IElement e = getElementByName(w.getElement().getName()); // make sure to use OlapElements if available
			d = Math.max(d, PaloLibUtil.getElementDepth(e));
		}
		return d;
	}

	public List<DynamicDimension> splitSelection(int maxRows) {
		Integer minLevel = getSelectionHandler().getMinSelectionLevel() + 1;
		List<DynamicDimension> result = new ArrayList<>();
		String[] path = null;
		DynamicDimension d = null;
		for (ElementWrapper w : selectionHandler.getSelectedElementObjects()) {
			if (!Arrays.equals(path, Arrays.copyOfRange(w.getPath(), 0, minLevel))) {
				if (result.size() >= maxRows) {
					break;
				}
				path = Arrays.copyOfRange(w.getPath(), 0, minLevel);
				d = new DynamicDimension(this);
				d.selectionHandler.getSelectedElementObjects().clear();
				d.selectionHandler.getSelectedElementObjects().add(w);
				result.add(d);
			} else if (d != null) {
				d.selectionHandler.getSelectedElementObjects().add(w);
			}
		}
		return result;
	}

	public String toString() {
		return getName();
	}

	@Deprecated
	public String getAttributeName() {
		return selectionHandler.getAttributeName();
	}

	@Deprecated
	public IAttribute getAttribute() {
		return selectionHandler.getAttribute();
	}

	@Deprecated
	public ElementWrapper getSelectedElementObject(int index) {
		return selectionHandler.getSelectedElementObject(index);
	}

	@Deprecated
	public List<ElementWrapper> getSelectedElementObjects() {
		return selectionHandler.getSelectedElementObjects();
	}

	@Deprecated
	public ElementWrapper getSelectedFilterElement() {
		return selectionHandler.getSelectedFilterElement();
	}

	@Deprecated
	public int getElementIndex(IElement element) {
		return selectionHandler.getElementIndex(element);
	}

	@Deprecated
	public int getSelectedPathIndex(String path) {
		return selectionHandler.getSelectedPathIndex(path);
	}

	@Deprecated
	public void restoreElements() {
		selectionHandler.restoreElements();
	}

	@Deprecated
	public void setAttribute(IAttribute attribute) {
		selectionHandler.setAttribute(attribute);
	}

	@Deprecated
	public void backup() {
		selectionHandler.backup();
	}

	@Deprecated
	public List<ElementWrapper> getBackup() {
		return selectionHandler.getBackup();
	}

	@Deprecated
	public void updateElements(Set<String> elements, boolean withBackup) {
		selectionHandler.updateElements(elements, withBackup);
	}

	@Deprecated
	public IElement addSyntheticElement(String synElementName, List<INamedValue<Double>> children, boolean visible, boolean isTime, ElementOperation operation,
			String script) {
		return dynamicForrest.addSyntheticElement(synElementName, children, visible, isTime, operation, script);
	}

	@Deprecated
	public int removeSyntheticElement(IElement el) {
		return dynamicForrest.removeSyntheticElement(el);
	}

	@Deprecated
	public DimensionMetadataUtil.DimensionTypes getDimensionType() {
		return getManagedDimension().getDimensionType();
	}

	@Deprecated
	public boolean isTimeDimension() {
		return getManagedDimension().isTimeDimension();
	}

	@Deprecated
	public boolean isMeasuresDimension() {
		return getManagedDimension().isMeasuresDimension();
	}

	@Deprecated
	public boolean isCustomerDimension() {
		return getManagedDimension().isCustomerDimension();
	}

	@Deprecated
	public boolean isTenantDimension() {
		return getManagedDimension().isTenantDimension();
	}

	@Deprecated
	public String getSelectedAttribute() {
		return selectionHandler.getSelectedAttribute();
	}

	@Deprecated
	public void setSelectedAttribute(String selectedAttribute) {
		selectionHandler.setAttribute(getAttributeByName(selectedAttribute));
	}

	@Deprecated
	public TreeManager getSelectionTree() {
		return selectionHandler.getSelectionTree();
	}

	@Override
	public Long getId() {
		return managedDimension.getId();
	}

}

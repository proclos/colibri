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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;

/**
 * For backwards compatibility with old synthetic elements. To be reworked / removed
 * 
 * @author chris
 *
 */
public class DynamicForrest {

	private static final Logger log = LogManager.getLogger(DynamicForrest.class);

	private AtomicLong idGenerator = new AtomicLong(0);
	private IDimension dimension;
	private ElementSelectionHandler selectionHandler;
	private Map<String, CompletableFuture<ITreeManager>> dynamicForrest = new LinkedHashMap<>();
	/**
	 * Per tree name the future the tree was added with ({@link #addTreeManager}): a {@link LazyTreeFuture} starts only when
	 * the tree is asked for, and the composed future above does not start it by itself. Shared by the copies, as the trees.
	 */
	private Map<String, CompletableFuture<ITreeManager>> sources = new LinkedHashMap<>();
	/** Per dynamic element id its tree name, known without building the tree (layouts of version 1 refer by id). */
	private Map<Long, String> namesById = new HashMap<>();
	/**
	 * Trees calculated for this forest only, in place of the shared definition of the same name: the result of a ranking
	 * ({@link RankingResolver}), which depends on the data and the View's filters. The map of trees above is shared by the
	 * copies of a forest (the widgets of a dashboard with a common filter), this one is not.
	 */
	private Map<String, ITreeManager> calculated = new java.util.concurrent.ConcurrentHashMap<>(); // read by other dimensions' rankings in parallel
	private boolean dirty = false;
	private String prefix = DimensionMetadataUtil.SYNPREFIX;

	public DynamicForrest(IDimension dimension, AtomicLong idGGenerator, ElementSelectionHandler selectionHandler) {
		this.dimension = dimension;
		this.selectionHandler = selectionHandler;
		this.idGenerator = idGGenerator;
	}

	public DynamicForrest(DynamicForrest other) {
		this.idGenerator = other.idGenerator;
		this.dimension = other.dimension;
		this.selectionHandler = new ElementSelectionHandler(); // we have our own handler. this is the purpose of this method
		this.dynamicForrest = other.dynamicForrest;
		this.sources = other.sources;
		this.namesById = other.namesById;
		this.calculated = new java.util.concurrent.ConcurrentHashMap<>(other.calculated); // a snapshot: what this copy calculates stays its own
		this.prefix = other.prefix;
	}

	public IDimension getDimension() {
		return dimension;
	}

	public ITreeManager getTreeManagerInternal(String name) {
		ITreeManager own = calculated.get(name);
		if (own != null) {
			return own;
		}
		return getDefinitionTree(name);
	}

	/** The shared tree of this name, as built from the dynamic element, without what this forest calculated in its place. */
	public ITreeManager getDefinitionTree(String name) {
		CompletableFuture<ITreeManager> future = dynamicForrest.get(name);
		if (future != null) {
			LazyTreeFuture.start(sources.get(name)); // built now if not yet
			try {
				return future.get();
			} catch (ExecutionException ee) {
				log.error("Failed to calculate Dynamic Element: ", ee);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
			} catch (Exception e) {
				log.error("Unexpected error in Dynamic Element calculation:", e);
			}
		}
		return null;
	}

	public ITreeManager getTreeManager(String name) {
		CompletableFuture<ITreeManager> future = dynamicForrest.get(name);
		if (future == null && name != null && !calculated.containsKey(name)) {
			ITreeManager manager = new TreeManager(name, idGenerator);
			manager.setCompleteDimension(false);
			manager.addAttributes(dimension.getAttributes(), true);
			manager.addAttribute(DimensionMetadataUtil.ATT_TIMEINFO.getName(), ElementType.ELEMENT_STRING);
			manager.addAttribute(DimensionMetadataUtil.ATT_MEASUREFORMAT.getName(), ElementType.ELEMENT_STRING);
			manager.addAttribute(DimensionMetadataUtil.ATT_LABEL.getName(), ElementType.ELEMENT_STRING);
			future = CompletableFuture.completedFuture(manager);
			dynamicForrest.put(name, future);
			setDirty(true);
		}
		return getTreeManagerInternal(name);
	}

	/** Puts a tree calculated for this forest in place of the definition of the same name ({@link #calculated}). */
	public void setCalculated(String name, ITreeManager tree) {
		calculated.put(name, tree);
	}

	/** Whether the tree of this name is a ranking ({@link RankingDefinition}): its root's script is a ranking's configuration. */
	public boolean isRanking(String name) {
		if (name == null || !dynamicForrest.containsKey(name)) {
			return false;
		}
		ITreeManager definition = getDefinitionTree(name);
		IElement root = definition != null ? definition.getElementByName(name) : null;
		return root != null && RankingDefinition.isRanking(root.getScript());
	}

	public ElementSelectionHandler getSelectionHandler() {
		return selectionHandler;
	}

	public void setSelectionHandler(ElementSelectionHandler selectionHandler) {
		this.selectionHandler = selectionHandler;
	}

	private ITreeManager composeAsync(ITreeManager manager, boolean updateIds, boolean createCopy) {
		if (manager != null) {
			if (createCopy) {
				manager = manager.copyOf(manager.getElementsSet(), idGenerator);
			} else if (updateIds) {// give new ids from local generator
				for (ITreeElement e : manager.getElements()) {
					manager.mapElementId(e.getId(), idGenerator.decrementAndGet());
				}
			}
			manager.addAttributes(dimension.getAttributes(), true);

			// update selection in case we replace existing tree with new version of dynamic element
			IElement el = manager.getElementByName(manager.getName());
			if (el == null) {
				log.warn("Dynamic element {} not found in tree manager after composition. This should not happen.", manager.getName());
			} else {
				int existingIndex = getSelectionHandler().getElementIndex(el);
				if (existingIndex >= 0) {
					getSelectionHandler().getSelectedElementObject(existingIndex).setElement(el);
				}
			}
		}
		return manager;
	}

	public void addTreeManager(String name, CompletableFuture<ITreeManager> manager, boolean updateIds, boolean createCopy) {
		calculated.remove(name); // a new definition: what was calculated from the old one is gone
		sources.put(name, manager);
		dynamicForrest.put(name, manager.thenCompose(s -> CompletableFuture.supplyAsync(() -> composeAsync(s, updateIds, createCopy), Executor.getCpuPool())));
	}

	/** As {@link #addTreeManager(String, CompletableFuture, boolean, boolean)}, with the dynamic element's id for {@link #getTreeNameById}. */
	public void addTreeManager(String name, CompletableFuture<ITreeManager> manager, boolean updateIds, boolean createCopy, Long id) {
		addTreeManager(name, manager, updateIds, createCopy);
		if (id != null) {
			namesById.put(id, name);
		}
	}

	/** The tree name of the dynamic element with this id, without building its tree; null if unknown. */
	public String getTreeNameById(long id) {
		return namesById.get(id);
	}

	/** Every tree's future, every build started. */
	public Collection<CompletableFuture<ITreeManager>> getForrest() {
		sources.values().forEach(LazyTreeFuture::start);
		return dynamicForrest.values();
	}

	/**
	 * The trees built so far, without starting any: what an element id can belong to, since a dynamic element's element ids
	 * are made when its tree is built.
	 */
	public List<ITreeManager> getBuilt() {
		List<ITreeManager> result = new ArrayList<>();
		for (Map.Entry<String, CompletableFuture<ITreeManager>> e : dynamicForrest.entrySet()) {
			ITreeManager own = calculated.get(e.getKey());
			if (own != null) {
				result.add(own);
			} else if (e.getValue().isDone() && !e.getValue().isCompletedExceptionally()) {
				result.add(e.getValue().join());
			}
		}
		return result;
	}

	public ITreeElement addSyntheticElement(String synElementName, List<INamedValue<Double>> children, boolean visible, boolean isTime,
			ElementOperation operation, String script) {
		synElementName = synElementName.startsWith(getPrefix()) ? synElementName : getPrefix() + synElementName; // ensure correct syn prefix
		ITreeManager manager = getTreeManager(synElementName);
		ITreeElement base = manager.getElement(synElementName);
		if (base != null) {
			manager.removeElementSubtree(base, true);
			base.setValue(isTime ? ElementType.ELEMENT_DYNAMIC_TIME : ElementType.ELEMENT_DYNAMIC);
			manager.removeConsolidation(base); // remove base element consolidations
		} else {
			base = manager.addBaseElement(synElementName, isTime ? ElementType.ELEMENT_DYNAMIC_TIME : ElementType.ELEMENT_DYNAMIC);
		}
		manager.setAutoCommit(false);
		// the picked elements with all their descendants copied in one batch (elements, attributes, the links among them),
		// then the links to the picked ones: before 2026-11-26 one addSubtree per picked element, each collecting its
		// subtree's attributes element by element (plan dynamic-element-performance.md, Element Selection's copies)
		List<IElement> added = new ArrayList<>();
		List<Double> weights = new ArrayList<>();
		Set<IElement> elements = new LinkedHashSet<>();
		for (INamedValue<Double> s : children) {
			IElement ie = getDimension().getElementByName(s.getName());
			if (ie == null) {
				ie = getElementByName(s.getName());
			}
			if (ie != null) { // check if child exists for real in source dimension
				collectSubtree(ie, elements);
				added.add(ie);
				weights.add(s.getValue() != null ? s.getValue() : 1.0);
			}
		}
		if (elements.size() >= PRELOAD_ATTRIBUTES_FROM && getDimension().getAttributes().length > 0) {
			// one bulk read of the attribute values (fluxolap loads them lazily) instead of one per element
			getDimension().preloadAttributes(Arrays.asList(getDimension().getAttributes()));
		}
		manager.addElements(elements.toArray(IElement[]::new), true, true);
		for (int i = 0; i < added.size(); i++) {
			manager.addConsolidation(base, added.get(i), weights.get(i));
		}
		base.setVisible(visible);
		base.setOperation(operation);
		base.setScript(script);
		manager.commitConsolidations();
		manager.setAutoCommit(true);
		setDirty(true);
		return base;
	}

	/** From this many elements to copy, the dimension's attribute values are read in one go first. */
	static final int PRELOAD_ATTRIBUTES_FROM = 1000;

	/** The element and its descendants, each once, parents before their children. */
	private static void collectSubtree(IElement element, Set<IElement> into) {
		if (into.add(element)) {
			for (IElement child : element.getChildren()) {
				collectSubtree(child, into);
			}
		}
	}

	public int removeSyntheticElement(IElement el) {
		int index = -1;
		if (el != null) {
			dynamicForrest.remove(el.getName());
			sources.remove(el.getName());
			namesById.values().remove(el.getName());
			calculated.remove(el.getName());
			index = selectionHandler.getElementIndex(el);
			if (index >= 0) {
				selectionHandler.remove(index);
			}
			setDirty(true);
		}
		return index;
	}

	public void addAttributeValue(IElement element, IAttribute att, Object value) {
		ITreeManager manager = getTreeManager(element.getName());
		if (manager != null) {
			element = manager.getElementByName(element.getName());
			if (element != null && att != null) {
				manager.addAttributeValues(att, new IElement[] { element }, new Object[] { value });
			}
		}
	}

	public void setSelected(IElement el) {
		ElementWrapper wrapper = new ElementWrapper();
		wrapper.setElement(el);
		int index = selectionHandler.getElementIndex(el);
		if (index < 0) { // add to selection list if not present
			selectionHandler.getSelectedElementObjects().add(0, wrapper);
		} else {
			selectionHandler.getSelectedElementObjects().set(index, wrapper);
		}
		selectionHandler.setSelectedFilterElement(wrapper); // set as selected from List
	}

	public void renameElement(String oldName, String newName) {
		ITreeManager manager = getDefinitionTree(oldName); // the shared one; a tree calculated from it is dropped below
		if (manager != null) {
			manager.renameElement(oldName, newName); // first: it may be refused
			manager.rename(newName);
			dynamicForrest.remove(oldName);
			sources.remove(oldName);
			namesById.replaceAll((id, n) -> n.equals(oldName) ? newName : n);
			calculated.remove(oldName);
			dynamicForrest.put(newName, CompletableFuture.completedFuture(manager));
			setDirty(true);
		}
	}

	public IElement getElementByName(String name) {
		ITreeManager manager = getTreeManagerInternal(name);
		if (manager != null) {
			return manager.getElementByName(name);
		}
		return null;
	}

	public boolean isDirty() {
		return dirty;
	}

	public void clear() {
		dynamicForrest = new LinkedHashMap<String, CompletableFuture<ITreeManager>>();
		sources = new LinkedHashMap<>();
		namesById = new HashMap<>();
		calculated = new java.util.concurrent.ConcurrentHashMap<>();
		selectionHandler.getSelectedElementObjects().clear();
		setDirty(true);
	}

	public void setDirty(boolean dirty) {
		this.dirty = dirty;
	}

	public String getPrefix() {
		return prefix;
	}

	public void setPrefix(String prefix) {
		this.prefix = prefix;
	}

	public List<ITreeManager> getAll() {
		sources.values().forEach(LazyTreeFuture::start); // all at once, in parallel, before waiting for the first
		List<ITreeManager> result = new ArrayList<>();
		for (String s : dynamicForrest.keySet()) {
			ITreeManager m = getTreeManagerInternal(s);
			if (m != null) {
				result.add(m);
			}
		}
		return result;
	}

	public AtomicLong getIdGenerator() {
		return idGenerator;
	}

}

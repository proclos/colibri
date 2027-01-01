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

package com.proclos.etl.core.node.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.IcuCollationUtil;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.TypeConversionUtil;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimensionInfo;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.core.DimensionInfo;

public class TreeManager implements ITreeManager {

	public class TreeManagerInfo extends DimensionInfo {

		protected TreeManagerInfo() {
			super("-1", "-1", "-1", "-1", "-1", "-1", "-1");
		}

		public int getMaximumLevel() {
			return getLevelsCount();
		}

		public int getMaximumIndent() {
			return getLevelsCount();
		}

		public int getMaximumDepth() {
			return getLevelsCount();
		}

		public int getNumberOfElements() {
			return lookup.size();
		}

	}

	public class TreeManagerExporter implements ITreeExporter {
		private int bulkSize = 100000;
		private Iterator<Element> iterator;

		public TreeManagerExporter() {
			this.iterator = lookup.values().iterator();
		}

		public Element[] getNextBulk() {
			List<Element> result = new ArrayList<>(bulkSize > 0 ? bulkSize : lookup.size());
			if (this.iterator.hasNext()) {
				int count = 0;
				while (iterator.hasNext() && (count < bulkSize || bulkSize == -1)) {
					Element e = iterator.next();
					result.add(e);
					count++;
				}
				return result.toArray(new Element[result.size()]);
			} else {
				return new Element[] {};
			}
		}

		public boolean hasNext() {
			return iterator.hasNext();
		}

		public void reset() {
			this.iterator = lookup.values().iterator();
		}

		public void setBulkSize(int bulkSize) {
			this.bulkSize = bulkSize;
		}

		public Attribute[] getAttributes() {
			return TreeManager.this.getAttributes();
		}

	}

	private static enum SortMode {
		ELEMENT, POSITION, ATTRIBUTE
	}

	private record SortField(SortMode mode, Integer order, IAttribute attribute) {
	}

	public static class ElementSorter implements Comparator<IElement> {
		private boolean fallbackToId = true;
		private List<SortField> sortFields = new ArrayList<>();

		public ElementSorter(Map<String, Boolean> sortDefinition, boolean fallbackToId) {
			this.fallbackToId = fallbackToId;
			for (String field : sortDefinition.keySet()) {
				SortMode sortMode = null;
				IAttribute attribute = null;
				if (field.equals(NamingUtil.getElementnameElement())) {
					sortMode = SortMode.ELEMENT;
				} else if (field.equals(NamingUtil.getElementnamePosition())) {
					sortMode = SortMode.POSITION;
				} else {
					sortMode = SortMode.ATTRIBUTE;
					attribute = new Attribute(field, ElementType.ELEMENT_STRING);
				}
				Integer order = sortDefinition.get(field) ? -1 : 1;
				sortFields.add(new SortField(sortMode, order, attribute));
			}
		}

		public int compare(IElement element1, IElement element2) {
			for (SortField sortField : sortFields) {
				Integer order = sortField.order();
				Object o1 = null;
				Object o2 = null;
				switch (sortField.mode()) {
					case ELEMENT:
						o1 = element1.getName();
						o2 = element2.getName();
						break;
					case POSITION:
						o1 = element1.getPosition();
						o2 = element2.getPosition();
						break;
					case ATTRIBUTE:
						IAttribute attribute = sortField.attribute();
						o1 = element1.getAttributeValue(attribute);
						o2 = element2.getAttributeValue(attribute);
						if (fallbackToId) {
							if (o1 == null || o1.toString().isEmpty())
								o1 = element1.getName(); // fallback to element name on missing attribute
							if (o2 == null || o2.toString().isEmpty())
								o2 = element2.getName(); // fallback to element name on missing attribute
						}
						break;
				}
				int fieldResult = 0;
				if (o1 != null && o2 != null) {
					if (o1 instanceof Number n1 && o2 instanceof Number n2) {
						fieldResult = Double.compare(n1.doubleValue(), n2.doubleValue());
					} else if (o1 instanceof Number || o2 instanceof Number) {
						fieldResult = o1 instanceof Number ? -1 : 1; // numbers before texts: comparing them as texts contradicts the order of the numbers
					} else {
						fieldResult = o1.toString().compareToIgnoreCase(o2.toString());
					}
				} else {
					if (o1 == null)
						fieldResult = -1;
					if (o2 == null)
						fieldResult = 1;
					if (o1 == null && o2 == null)
						fieldResult = 0;
				}
				if (fieldResult != 0) // equal: the next field decides
					return fieldResult * order;
			}
			return 0;
		}
	}

	private String name;

	protected Map<String, Element> lookup = new LinkedHashMap<String, Element>();
	protected Map<Long, Element> lookupId = new HashMap<Long, Element>();
	private Map<String, Attribute> attributes = new LinkedHashMap<String, Attribute>();
	private Set<IConsolidation> consolidationBuffer = new LinkedHashSet<IConsolidation>();
	private Map<String, Map<IAttribute, Object>> attributeBuffer = new LinkedHashMap<String, Map<IAttribute, Object>>();
	private static final Logger log = LogManager.getLogger(TreeManager.class);
	private boolean autoCommit = true;
	private ConsolidationMode mode = ConsolidationMode.MULTIPLE;
	private AtomicLong idGenerator = new AtomicLong(0);
	private Set<Element> rootElements = new LinkedHashSet<>();
	private int openLevelsCount = 0;
	private ElementExpansion expansion;
	private DimensionType dimensionType = DimensionType.DIMENSION_NORMAL;
	private boolean completeDimension = true;
	private Collection<String> matches = null;
	private ITreeElement substitutedRoot = null;
	private Long id;

	public TreeManager(String name) {
		this.name = name;
	}

	public TreeManager(String name, AtomicLong idGenerator) {
		this.name = name;
		if (idGenerator != null) {
			this.idGenerator = idGenerator;
		}
	}

	public TreeManager(IDimension dimension) {
		this(dimension, true);
	}

	/** Element names are looked up case- and form-insensitively (ICU case folding and NFKC, trimmed). */
	@Override
	public String getKey(String name) {
		return IcuCollationUtil.sanitize(name);
	}

	public TreeManager copyOf(Collection<? extends IElement> elements, AtomicLong idGenerator) {
		long timestamp = System.currentTimeMillis();
		TreeManager copy = new TreeManager(this.getName());
		// clone all elements with identical id
		for (IElement e : elements) {
			Element cloneElement = this.copyElementInternal(e, e.getId());
			copy.lookup.put(cloneElement.getKey(), cloneElement);
			copy.lookupId.put(cloneElement.getId(), cloneElement);
		}
		copy.attributes.putAll(this.attributes);
		// clone consolidations - the fast way
		for (Element e : copy.lookup.values()) {
			Element orig = this.getElementById(e.getId());
			List<Element> cloneChildren = new ArrayList<Element>(orig.getChildren().length);
			List<Element> cloneParents = new ArrayList<Element>(orig.getChildren().length);
			Element[] children = orig.getChildren();
			Element[] parents = orig.getParents();
			for (int i = 0; i < children.length; i++) {
				Element c = copy.getElementById(children[i].getId());
				if (c != null) {
					cloneChildren.add(c);
				}
			}
			for (int i = 0; i < parents.length; i++) {
				Element p = copy.getElementById(parents[i].getId());
				if (p != null) {
					cloneParents.add(p);
				}
			}
			e.setChildren(cloneChildren.toArray(new Element[cloneChildren.size()]));
			e.setParents(cloneParents.toArray(new Element[cloneParents.size()]));
			e.setWeights(compactWeights(orig.getWeights())); // a copy: the links of one tree may change without the other
			if (cloneParents.isEmpty()) {
				copy.rootElements.add(e);
			}
			e.setAttributes(orig.getAttributes());
		}
		copy.mode = mode;
		copy.openLevelsCount = openLevelsCount;
		copy.dimensionType = dimensionType;
		copy.completeDimension = completeDimension;
		copy.matches = matches;
		copy.id = id;
		copy.substitutedRoot = substitutedRoot;
		copy.expansion = expansion;
		copy.idGenerator = idGenerator != null ? idGenerator : this.idGenerator;
		log.debug(getName() + ": Clone dimension done in " + (System.currentTimeMillis() - timestamp));
		return copy;
	}

	/**
	 * A tree manager with copies of these elements of any dimension (ids, keys and properties kept), the links among
	 * them with their weights, and the dimension's attributes with the elements' values. For dimensions that are not
	 * tree managers (a driver's dimension); a tree manager copies itself ({@link #copyOf(Collection, AtomicLong)}). The
	 * dimension's values are preloaded first, so a driver that loads them lazily does it once, not per element.
	 */
	public static TreeManager copyOf(IDimension source, Collection<? extends IElement> elements, AtomicLong idGenerator) {
		long timestamp = System.currentTimeMillis();
		TreeManager copy = new TreeManager(source.getName(), idGenerator);
		IAttribute[] sourceAttributes = source.getAttributes();
		if (elements != null && !elements.isEmpty() && sourceAttributes.length > 0) {
			source.preloadAttributes(Arrays.asList(sourceAttributes));
		}
		for (IAttribute a : sourceAttributes) {
			copy.addAttributeInternal(new Attribute(a));
		}
		List<IElement> originals = new ArrayList<>(elements == null ? 0 : elements.size());
		if (elements != null) {
			for (IElement e : elements) {
				IElement orig = source.getElementById(e.getId());
				orig = orig != null ? orig : e;
				Element clone = new Element(orig.getName(), orig.getType(), orig.getId());
				clone.setScript(orig.getScript());
				clone.setOperation(orig.getOperation());
				clone.setCaption(orig.getCaption());
				clone.setPosition(orig.getPosition());
				clone.setVisible(orig.isVisible());
				clone.setKey(orig.getKey());
				clone.setAttributes(orig.getAttributes());
				copy.lookup.put(clone.getKey(), clone);
				copy.lookupId.put(clone.getId(), clone);
				originals.add(orig);
			}
		}
		for (IElement orig : originals) {
			Element e = copy.lookupId.get(orig.getId());
			List<Element> children = new ArrayList<>(orig.getChildCount());
			for (IElement c : orig.getChildren()) {
				Element child = copy.lookupId.get(c.getId());
				if (child != null) {
					children.add(child);
				}
			}
			List<Element> parents = new ArrayList<>(orig.getParentCount());
			Map<Long, Double> weights = new HashMap<>();
			for (IElement p : orig.getParents()) {
				Element parent = copy.lookupId.get(p.getId());
				if (parent != null) {
					parents.add(parent);
					Double weight = orig.getWeight(p);
					if (weight == null || weight != 1.0) {
						weights.put(parent.getId(), weight);
					}
				}
			}
			e.setChildren(children.toArray(new Element[children.size()]));
			e.setParents(parents.toArray(new Element[parents.size()]));
			e.setWeights(weights.isEmpty() ? null : weights);
			if (parents.isEmpty()) {
				copy.rootElements.add(e);
			}
		}
		copy.dimensionType = source.getType();
		copy.id = source.getId();
		log.debug(source.getName() + ": copy of dimension done in " + (System.currentTimeMillis() - timestamp));
		return copy;
	}

	public TreeManager(IDimension dimension, boolean withAttributes) {
		this(dimension.getName());
		setAutoCommit(false);
		if (withAttributes) {
			IAttribute[] dimAttributes = dimension.getAttributes();
			for (IAttribute a : dimAttributes) {
				Attribute attribute = new Attribute(a);
				addAttributeInternal(attribute);
			}
		}
		// add elements and attributes
		for (IElement dimElement : dimension.getElements()) {
			provideElement(dimElement);
			if (withAttributes) {
				importAttributes(dimElement);
			}
			IElement[] dimChildren = dimElement.getChildren();
			for (int i = 0; i < dimChildren.length; i++) {
				IElement child = dimChildren[i];
				Double weight = child.getWeight(dimElement);
				addConsolidation(dimElement, child, weight);
			}
		}
		commitConsolidationsInternal();
		setAutoCommit(true);
	}

	@Override
	public String getName() {
		return name;
	}

	// Used as unique starting element for recursive tree calls as multiple root elements are allowed
	public Element getRoot() {
		Element element = new Element("_" + name + "_", ElementType.ELEMENT_CONSOLIDATED, 0l);
		element.setChildren(getRootElements());
		return element;
	}

	protected void addElementInternal(Element element) {
		if (element != null) {
			lookup.put(element.getKey(), element);
			lookupId.put(element.getId(), element);
			if (element.getParentCount() == 0) {
				rootElements.add(element);
			}
		}
	}

	protected void removeElementInternal(IElement element) {
		if (element != null) {
			lookup.remove(element.getKey());
			rootElements.remove(element);
			lookupId.remove(element.getId());
		}
	}

	protected void clearElementsInternal() {
		lookup.clear();
		rootElements.clear();
		lookupId.clear();
	}

	protected void addAttributeInternal(Attribute attribute) {
		attributes.put(attribute.getKey(), attribute);
	}

	protected void removeAttributeInternal(Attribute attribute) {
		attributes.remove(attribute.getKey());
	}

	protected Element copyElementInternal(IElement element, Long id) {
		Element result = provideElementInternal(element.getName(), element.getType(), id);
		result.setScript(element.getScript());
		result.setOperation(element.getOperation());
		result.setCaption(element.getCaption());
		result.setPosition(element.getPosition());
		result.setVisible(element.isVisible());
		result.setKey(element.getKey());
		return result;
	}

	public Element provideElement(IElement element) {
		Element result = lookup.get(element.getKey());
		if (result == null) {
			result = copyElementInternal(element, idGenerator.decrementAndGet());
			addElementInternal(result);
		}
		return result;
	}

	public Element provideElement(String name, ElementType type) throws JocException {
		return provideElement(name, type, idGenerator.decrementAndGet());
	}

	protected Element provideElement(String name, ElementType type, Long id) throws JocException {
		if (name.isEmpty()) {
			throw new JocException("Empty element name is not allowed.");
		}
		String key = getKey(name);
		Element result = lookup.get(key);
		if (result == null) {
			result = provideElementInternal(name, type, id);
			result.setKey(key);
			addElementInternal(result);
		}
		return result;
	}

	protected Element provideElementInternal(String name, ElementType type, Long id) {
		return new Element(name, type, id);
	}

	public Element getElement(String name) {
		return lookup.get(getKey(name));
	}

	private Element verifyElement(IElement element) throws JocException {
		Element internalElement = lookup.get(element.getKey());
		if (internalElement == null)
			throw new JocException("Element with name " + element.getName() + " not found in " + this.getClass().getName() + " " + getName());
		return internalElement;
	}

	private List<ITreeElement> getAncestors(IElement element) throws JocException {
		List<ITreeElement> result = new ArrayList<ITreeElement>();
		if (element.getParentCount() > 0)
			for (IElement p : element.getParents()) {
				Element e = lookup.get(p.getKey());
				if (e != null) {
					result.addAll(getAncestors(e));
					result.add(e);
				}
			}
		return result;
	}

	public List<ITreeElement> getAncestors(IElement element, boolean includeElement) throws JocException {
		if (element == null)
			element = getRoot();
		List<ITreeElement> result = new ArrayList<ITreeElement>();
		if (includeElement)
			result.add(verifyElement(element));
		result.addAll(getAncestors(element));
		return result;
	}

	private LinkedHashSet<ITreeElement> getDescendants(IElement element) throws JocException {
		LinkedHashSet<ITreeElement> result = new LinkedHashSet<ITreeElement>();
		collectDescendants(element, result);
		return result;
	}

	/** Every element once: in a tree with several parents per element the number of paths grows exponentially with the levels. */
	private void collectDescendants(IElement element, Set<ITreeElement> result) throws JocException {
		if (element.getChildCount() > 0)
			for (IElement c : element.getChildren()) {
				if (result.add(verifyElement(c)))
					collectDescendants(c, result);
			}
	}

	public List<ITreeElement> getDescendants(IElement element, boolean includeElement) throws JocException {
		if (element == null)
			element = getRoot();
		List<ITreeElement> result = new ArrayList<ITreeElement>();
		if (includeElement)
			result.add(verifyElement(element));
		result.addAll(getDescendants(element));
		return result;
	}

	public Element getChild(IElement element, String childName) throws JocException {
		if (element == null)
			return getElement(childName);
		return verifyElement(element).getChild(childName);
	}

	public Element getParent(IElement element, String parentName) throws JocException {
		if (element == null)
			return getElement(parentName);
		return verifyElement(element).getParent(parentName);
	}

	private boolean isCyclic(IConsolidation consolidation) {
		if (consolidation.getChild().getKey().equals(consolidation.getParent().getKey())) { // by key: they may come from different trees
			log.warn("Element " + consolidation.getChild().getName() + " cannot be consolidated under itself in source " + getName()
					+ ". The consolidation is ignored.");
			return true;
		}
		if (hasAncestor(consolidation.getParent(), consolidation.getChild().getKey(), new HashSet<>())) {
			log.warn("Failed to consolidate node " + consolidation.getChild().getName() + " with parent " + consolidation.getParent().getName()
					+ " due to a circular reference in source " + getName() + ".");
			return true;
		}
		return false;
	}

	/** Whether an element of this key is above the element; looks at each ancestor once, not once per path. */
	private boolean hasAncestor(IElement element, String key, Set<IElement> visited) {
		if (element.getParentCount() > 0)
			for (IElement p : element.getParents()) {
				Element e = lookup.get(p.getKey());
				if (e != null && visited.add(e) && (e.getKey().equals(key) || hasAncestor(e, key, visited)))
					return true;
			}
		return false;
	}

	private Element findElement(String name) throws JocException {
		Element elementColumn = getElement(name);
		if (elementColumn == null)
			throw new JocException("Element with name " + name + " not found in " + this.getClass().getName() + " " + getName());
		return elementColumn;
	}

	private Attribute findAttributeDefinition(String name) throws JocException {
		Attribute attributeColumn = getAttributeByName(name);
		if (attributeColumn == null) {
			throw new JocException("Attribute with name " + name + " not found in " + this.getClass().getName() + " " + getName());
		}
		return attributeColumn;
	}

	private Map<Long, Double> compactWeights(Map<Long, Double> weights) {
		if (weights == null || weights.isEmpty())
			return null;
		Map<Long, Double> compactWeights = new HashMap<Long, Double>(weights.size(), 1);
		compactWeights.putAll(weights);
		return compactWeights;
	}

	protected Map<String, Object> compactAttributes(Map<String, Object> values) {
		if (values != null && !values.isEmpty()) {
			return Map.ofEntries(values.entrySet().stream().filter(e -> e.getValue() != null).collect(Collectors.toList()).toArray(new Map.Entry[0]));
		}
		return null;
	}

	private void addAttributeToBuffer(IAttribute attribute, IElement element, Object value) {
		Map<IAttribute, Object> attributes = attributeBuffer.get(element.getKey());
		if (attributes == null) { // no attributes for element yet added
			attributes = new HashMap<IAttribute, Object>();
			attributeBuffer.put(element.getKey(), attributes);
			attributes.put(attribute, value);
		} else { // attributes for element already present. consider mode. NOTE: mode first is slower in this case
			switch (mode) {
				case FIRST: {
					if (!attributes.containsKey(attribute)) {
						attributes.put(attribute, value);
					}
					break;
				}
				default:
					attributes.put(attribute, value);
			}
		}
	}

	private void commitAttributeValuesInternal() throws JocException {
		INamedValue<Object> formatter = new NamedValue<>("format");
		for (String s : attributeBuffer.keySet()) {
			Element e = lookup.get(s);
			Map<String, Object> newValues = new HashMap<String, Object>();
			if (e.getAttributes() != null)
				newValues.putAll(e.getAttributes());
			for (Map.Entry<IAttribute, Object> a : attributeBuffer.get(s).entrySet()) {
				Object value = a.getValue();
				if (value != null) {
					if (value instanceof String) {
						formatter.setValue(value);
						newValues.put(a.getKey().getKey(), formatter.getValueAsString());
					} else {
						newValues.put(a.getKey().getKey(), a.getValue());
					}
				}
			}
			e.setAttributes(compactAttributes(newValues));
		}
		attributeBuffer.clear();
	}

	public void commitAttributeValues() throws JocException {
		if (isAutoCommit())
			log.warn("Explicit commit is called on TreeManager " + getName() + " but autocommit is still active.");
		commitAttributeValuesInternal();
	}

	public void addAttributeValue(IAttribute attribute, IElement element, Object value) throws JocException {
		Element e = verifyElement(element);
		addAttributeToBuffer(attribute, e, value);
		if (isAutoCommit())
			commitAttributeValuesInternal();
	}

	@Override
	public void addAttributeValues(IAttribute attribute, IElement[] elements, Object[] values) throws JocException, OlapException {
		if (elements.length != values.length)
			throw new JocException("Array elements and values have to be of same size.");
		for (int i = 0; i < elements.length; i++) {
			addAttributeToBuffer(attribute, verifyElement(elements[i]), values[i]);
		}
		if (isAutoCommit())
			commitAttributeValuesInternal();
	}

	@Override
	public void addAttributes(String[] names, ElementType[] types) throws JocException, OlapException {
		if (names.length != types.length)
			throw new JocException("Array names and types have to be of same size.");
		for (int i = 0; i < names.length; i++) {
			Attribute column = new Attribute(names[i]);
			column.setType(types[i]);
			attributes.put(column.getKey(), column);
		}
	}

	public void addAttributes(IAttribute[] attributes, boolean override) {
		if (attributes != null)
			for (IAttribute a : attributes) {
				addAttribute(a.getName(), a.getType(), override);
			}
	}

	private Attribute addAttribute(String name, ElementType type, boolean override) throws JocException {
		if (name.isEmpty()) {
			throw new JocException("Attribute name may not be empty.");
		}
		Attribute a = new Attribute(name, type);
		if (!override) {
			Attribute existing = attributes.get(a.getKey());
			if (existing != null && (!existing.getType().equals(a.getType()))) {
				log.warn("Incompatible attribute " + a.getName() + " already exists in tree. Using " + existing.getType().toString());
			}
		}
		this.attributes.put(a.getKey(), a);
		return a;
	}

	public Attribute addAttribute(String name, ElementType type) throws JocException {
		return addAttribute(name, type, false);
	}

	@Override
	public Element addBaseElement(String name, ElementType type) throws JocException, OlapException {
		return provideElement(name, type);
	}

	@Override
	public Element addBaseElement(String name, ElementType type, Long id) throws JocException, OlapException {
		return provideElement(name, type, id);
	}

	@Override
	public void addElements(String[] names, ElementType[] types) throws OlapException, JocException {
		if (names.length != types.length)
			throw new JocException("Array names and types have to be of same size.");
		for (int i = 0; i < names.length; i++) {
			provideElement(names[i], types[i]);
		}
	}

	private void importAttributes(IElement external) {
		Element e = lookup.get(external.getKey());
		if (e != null) {
			Map<String, Object> existing = external.getAttributes();
			if (existing != null) {
				e.setAttributes(existing);
			}
		}
	}

	public void addElements(IElement[] elements, boolean withConsolidations) {
		addElements(elements, withConsolidations, true);
	}

	public void addElements(IElement[] elements, boolean withConsolidations, boolean withAttributes) {
		boolean autocommit = isAutoCommit();
		setAutoCommit(false);
		Set<IElement> givenSet = new HashSet<IElement>();
		if (withConsolidations) {
			for (IElement e : elements) {
				givenSet.add(e);
			}
		}
		for (IElement dimElement : elements) {
			// add attributes
			Element internalElement = provideElement(dimElement);
			if (withAttributes) {
				internalElement.setAttributes(dimElement.getAttributes());
			}
			if (withConsolidations) {
				IElement[] dimChildren = dimElement.getChildren();
				for (int i = 0; i < dimChildren.length; i++) {
					IElement child = dimChildren[i];
					if (givenSet.contains(child)) {
						Double weight = child.getWeight(dimElement);
						addConsolidation(dimElement, child, weight);
					}
				}
			}
		}
		if (withConsolidations)
			commitConsolidationsInternal();
		setAutoCommit(autocommit);
	}

	public void retainElements(IElement[] toRetain) throws JocException {
		Map<Long, Element> elements = new LinkedHashMap<Long, Element>();
		List<IConsolidation> consolidations = new ArrayList<IConsolidation>();
		for (IElement r : toRetain) {
			Element e = getElementById(r.getId());
			if (e != null) {
				elements.put(e.getId(), e);
			}
		}
		for (Element e : elements.values()) {
			for (Element c : e.getChildren()) {
				if (elements.containsKey(c.getId())) {
					consolidations.add(new Consolidation(e, c, c.getWeight(e)));
				}
			}
		}
		clearElementsInternal();
		for (Element e : elements.values()) { // readd in order
			addElementInternal(e); // remove non root elements in consolidation update
		}
		updateConsolidations(consolidations.toArray(new IConsolidation[consolidations.size()]));
	}

	private Element mergeElement(Element element, Map<String, Object> newAttributeValues) {
		if (newAttributeValues == null)
			newAttributeValues = new HashMap<String, Object>();
		Map<String, Object> existingAttributes = element.getAttributes();
		if (existingAttributes == null) {
			element.setAttributes(newAttributeValues);
		} else {
			HashMap<String, Object> mergedAttributeValues = new HashMap<>(newAttributeValues);
			if (existingAttributes != null) {
				for (String key : existingAttributes.keySet()) {
					Object o = existingAttributes.get(key);
					if (o != null && !o.toString().isEmpty())
						mergedAttributeValues.put(key, o);
				}
			}
			element.setAttributes(compactAttributes(mergedAttributeValues));
		}
		return element;
	}

	public void addSubtree(IElement subTreeRoot, IConsolidation[] consolidations) throws JocException {
		// add elements and attributes
		if (subTreeRoot != null) {
			boolean autocommit = isAutoCommit();
			setAutoCommit(false);
			Element subTreeRootElement = provideElement(subTreeRoot);
			Map<String, Map<String, Object>> attributes = subTreeRoot.getSubTreeAttributes();
			Map<String, IElement[]> subTree = subTreeRoot.getSubTree();
			mergeElement(subTreeRootElement, attributes.get(subTreeRoot.getKey()));
			Set<IElement> processed = new HashSet<IElement>();

			for (IElement[] elements : subTree.values()) {
				if (elements != null)
					for (IElement e : elements) {
						if (!processed.contains(e)) {
							processed.add(e);
							Map<String, Object> newAttributeValues = attributes.get(e.getKey());
							mergeElement(provideElement(e), newAttributeValues);
						}
					}
			}

			for (String s : subTree.keySet()) {
				IElement[] children = subTree.get(s);
				if (children != null)
					for (IElement child : children) {
						IElement parent = null;
						for (IElement p : child.getParents()) {
							if (s.equals(p.getKey())) {
								parent = p;
								break;
							}
						}
						if (parent != null && child != null)
							addConsolidation(verifyElement(parent), verifyElement(child), child.getWeight(parent));
					}
			}
			addConsolidations(consolidations);
			commitConsolidationsInternal();
			setAutoCommit(autocommit);
		}
	}

	@Override
	public Attribute getAttributeByName(String name) throws OlapException, JocException {
		return attributes.get(getKey(name));
	}

	@Override
	public IDimensionInfo getDimensionInfo() throws OlapException {
		return new TreeManagerInfo();
	}

	@Deprecated
	public Element getElementByName(String name, boolean withAttributes) throws OlapException, JocException {
		// TODO: THIS IS FALLBACK FOR OLD SCRIPTS ONLY AND WILL BE REMOVED!
		return getElementByName(name);
	}

	@Override
	public Element getElementByName(String name) throws OlapException, JocException {
		return getElement(name);
	}

	@Override
	public Element[] getElements() throws OlapException, JocException {
		return lookup.values().toArray(new Element[lookup.values().size()]);
	}

	public Collection<Element> getElementsSet() {
		return lookup.values();
	}

	@Override
	public Long getId() {
		return id != null ? id : getName().hashCode();
	}

	@Override
	public Element[] getRootElements() throws OlapException, JocException {
		return rootElements.toArray(new Element[rootElements.size()]);
	}

	@Override
	public DimensionType getType() {
		return dimensionType;
	}

	public void setType(DimensionType dimensionType) {
		this.dimensionType = dimensionType;
	}

	@Override
	public IConsolidation newConsolidation(IElement parent, IElement child, double weight) {
		return new Consolidation(parent, child, weight);
	}

	@Override
	public void removeAttributeValues(IAttribute attribute, IElement[] elements) throws JocException, OlapException {
		commitAttributeValuesInternal();
		for (IElement element : elements) {
			Element e = verifyElement(element);
			if (e.getAttributes() != null) {
				Map<String, Object> existing = new HashMap<>(e.getAttributes());
				existing.remove(attribute.getKey());
				e.setAttributes(compactAttributes(existing));
			}
		}
	}

	@Deprecated
	public Object getAttributeValue(String name, String element, boolean verify) throws JocException {
		return getAttributeValue(new Attribute(name, ElementType.ELEMENT_STRING), findElement(element), verify);
	}

	@Override
	public Object getAttributeValue(IAttribute attribute, IElement element, boolean verify) throws JocException {
		IElement e = verifyElement(element);
		Object value = e.getAttributeValue(attribute);
		if (verify) {
			try {
				value = TypeConversionUtil.convertAttribute(attribute, e);
			} catch (NumberFormatException nfe) {
				log.warn("Attribute " + attribute.getName() + " of Element " + e.getName() + " is of type numeric, but the attribute value is not numeric: "
						+ value.toString() + "; therefore this value will be ignored.");
				// set value to null to ignore it
				return null;
			}
		}
		return value;
	}

	@Override
	public void removeAttributes(IAttribute[] attributes) throws OlapException, JocException {
		for (IAttribute attribute : attributes) {
			String key = attribute.getKey();
			this.attributes.remove(key);
			removeAttributeValues(attribute, lookup.values().toArray(new Element[lookup.size()]));
		}
	}

	public void removeConsolidation(IElement element) throws JocException {
		commitConsolidationsInternal();
		Element e = verifyElement(element);
		Element[] children = e.getChildren();
		e.setChildren(new Element[0]);
		for (Element c : children) {
			c.removeParent(e);
			if (c.getParentCount() == 0) {
				rootElements.add(c);
			}
		}
	}

	private void removeParentConsolidation(IElement element) throws JocException {
		commitConsolidationsInternal();
		Element e = verifyElement(element);
		Element[] parents = e.getParents();
		e.setParents(new Element[0]);
		for (Element c : parents) {
			c.removeChild(e);
		}
		rootElements.add(e); // element is now a root element
	}

	@Override
	public void removeConsolidations(IElement[] elements) throws OlapException, JocException {
		for (IElement element : elements) {
			Element e = verifyElement(element);
			removeConsolidation(e);
		}
	}

	public void removeConsolidations(IConsolidation[] consolidations) throws OlapException, JocException {
		Set<IConsolidation> existing = getConsolidationSet();
		existing.addAll(consolidationBuffer);
		for (IConsolidation c : consolidations) {
			existing.remove(c);
		}
		clearConsolidations();
		addConsolidationsInternal(existing);
	}

	public void clearConsolidations() {
		for (Element e : lookup.values()) {
			e.setParents(null);
			e.setChildren(null);
			e.setWeights(null);
			// every element is a root now: the roots keep their order, the others follow in element order
			rootElements.add(e);
		}
		consolidationBuffer.clear();
	}

	/** The renamed element is the last one from now on, as if it was removed and added. A name that another element has is refused. */
	public Element renameElement(String oldName, String newName) throws JocException {
		Element e = findElement(oldName);
		Element other = getElement(newName);
		if (other != null && other != e) {
			throw new JocException("Element " + oldName + " can't be renamed to " + newName + ": there is an element with this name.");
		}
		e.setName(newName);
		lookup.remove(getKey(oldName));
		lookup.put(getKey(newName), e);
		return e;
	}

	@Override
	public void removeElements(IElement[] elements) throws OlapException, JocException {
		for (IElement element : elements) {
			removeConsolidation(element);
			removeParentConsolidation(element);
			removeElementInternal(getElement(element.getName()));
		}
	}

	/** Removes what is only below this element, and the element itself unless kept. What is also below another element stays. */
	public void removeElementSubtree(IElement el, boolean keepElement) throws JocException {
		el = getElement(el.getName());
		if (el != null) {
			Set<IElement> reached = new HashSet<>();
			for (IElement e : getRootElements()) {
				collectWithout(e, el, reached);
			}
			if (keepElement) {
				reached.add(el);
			}
			List<IElement> toKeep = new ArrayList<>(reached.size());
			for (Element e : lookup.values()) { // in the order of this tree
				if (reached.contains(e)) {
					toKeep.add(e);
				}
			}
			retainElements(toKeep.toArray(new IElement[toKeep.size()]));
		}
	}

	private void collectWithout(IElement element, IElement excluded, Set<IElement> result) {
		if (element != excluded && result.add(element)) {
			for (IElement c : element.getChildren()) {
				collectWithout(c, excluded, result);
			}
		}
	}

	@Override
	public void rename(String name) throws OlapException, JocException {
		this.name = name;
	}

	private Set<IConsolidation> getConsolidationSet() {
		Set<IConsolidation> consolidations = new LinkedHashSet<IConsolidation>();
		for (Element e : lookup.values()) {
			for (IElement c : e.getChildren()) {
				if (getElement(c.getName()) != null)
					consolidations.add(new Consolidation(e, c, c.getWeight(e)));
			}
		}
		return consolidations;
	}

	/** Adds the links of the node and of everything below it, each element visited once. */
	private void collectConsolidations(IElement node, Set<ITreeElement> subtree, boolean unique, Set<IElement> visited, Set<IConsolidation> result) {
		if (!visited.add(node)) {
			return;
		}
		if (unique) {
			IElement[] parents = node.getParents();
			for (int i = node.getParentCount() - 1; i >= 0; i--) {
				IElement p = parents[i];
				if (subtree.isEmpty() || subtree.contains(p)) {
					result.add(new UniqueConsolidation(p, node, node.getWeight(p)));
				}
			}
			for (IElement c : node.getChildren()) {
				collectConsolidations(c, subtree, unique, visited, result);
			}
		} else {
			for (IElement c : node.getChildren()) {
				result.add(new Consolidation(node, c, c.getWeight(node)));
				collectConsolidations(c, subtree, unique, visited, result);
			}
		}
	}

	public Set<IConsolidation> getConsolidationSet(IElement node, boolean unique) {
		if (node == null) {
			Set<IConsolidation> result = new LinkedHashSet<IConsolidation>();
			Set<IElement> visited = new HashSet<>();
			for (IElement r : getRootElements()) {
				collectConsolidations(r, Set.of(), unique, visited, result);
			}
			return result;
		} else {
			HashSet<ITreeElement> descendants = getDescendants(node);
			descendants.add(verifyElement(node));
			Set<IConsolidation> result = new LinkedHashSet<IConsolidation>();
			collectConsolidations(node, descendants, unique, new HashSet<>(), result);
			return result;
		}
	}

	public IConsolidation[] getConsolidations() {
		Set<IConsolidation> consolidations = getConsolidationSet();
		return consolidations.toArray(new IConsolidation[consolidations.size()]);
	}

	public void addConsolidation(IElement parent, IElement child, Double weight) {
		IConsolidation c = null;
		switch (mode) {
			case MULTIPLE:
				c = new Consolidation(parent, child, weight);
				break;
			case FIRST:
				c = new UniqueConsolidation(parent, child, weight);
				break;
			case LAST: {
				c = new UniqueConsolidation(parent, child, weight);
				consolidationBuffer.remove(c); // ensure last wins
			}
		}
		consolidationBuffer.add(c);
		if (isAutoCommit())
			commitConsolidationsInternal();
	}

	public void addConsolidations(IConsolidation[] consolidations) {
		if (consolidations != null && consolidations.length > 0) {
			for (IConsolidation c : consolidations)
				consolidationBuffer.add(c);
		}
		if (isAutoCommit())
			commitConsolidationsInternal();
	}

	private void addConsolidationsInternal(Collection<IConsolidation> consolidations) {
		if (consolidations.size() > 0) {
			// linked: the elements are processed in the order of the consolidations, the same in every run
			Map<Element, Set<IConsolidation>> parentsLookup = new LinkedHashMap<Element, Set<IConsolidation>>();
			Map<Element, Set<IConsolidation>> childrenLookup = new LinkedHashMap<Element, Set<IConsolidation>>();
			// pre-process the new consolidations to be able to add all parents / children at once
			for (IConsolidation consolidation : consolidations) {
				Element child = (consolidation.getChild() != null) ? verifyElement(consolidation.getChild()) : null;
				Element parent = (consolidation.getParent() != null) ? verifyElement(consolidation.getParent()) : null;
				if (parent != null && child != null) {
					Set<IConsolidation> parents = parentsLookup.get(child);
					if (parents == null) {
						parents = new LinkedHashSet<IConsolidation>();
						parentsLookup.put(child, parents);
					}
					parents.add(consolidation);
					Set<IConsolidation> children = childrenLookup.get(parent);
					if (children == null) {
						children = new LinkedHashSet<IConsolidation>();
						childrenLookup.put(parent, children);
					}
					children.add(consolidation);
				}
			}
			for (Element e : parentsLookup.keySet()) { // first add all parent information and check cycles (which is dependent only on parents)
				Set<IConsolidation> parents = parentsLookup.get(e);
				if (parents != null) {
					Set<Element> newParents = new LinkedHashSet<Element>(e.getParentCount() + parents.size());
					Map<Long, Double> weights = e.getWeights();
					for (Element p : e.getParents()) {
						newParents.add(p);
					}
					for (IConsolidation consolidation : parents) {
						Element p = verifyElement(consolidation.getParent());
						if (isCyclic(consolidation) || !newParents.add(p)) { // remove consolidation, if it is cyclic or duplicate
							childrenLookup.get(p).remove(consolidation);
						} else {
							// we store explicit null values for dynamic purposes, but we do not store 1.0 values for efficiency
							if (consolidation.getWeight() == null || consolidation.getWeight() != 1.0)
								weights.put(p.getId(), consolidation.getWeight());
						}
					}
					e.setParents(newParents.toArray(new Element[newParents.size()]));
					e.setWeights(compactWeights(weights));
					if (!newParents.isEmpty()) {
						rootElements.remove(e); // no longer root level; not before: a rejected (cyclic) link leaves it a root
					}
				}
			}
			for (Element e : childrenLookup.keySet()) { // then add children info
				Set<IConsolidation> children = childrenLookup.get(e);
				if (children != null) {
					List<Element> newChildren = new ArrayList<Element>(e.getChildCount() + children.size());
					for (Element c : e.getChildren()) {
						newChildren.add(c);
					}
					for (IConsolidation consolidation : children) {
						newChildren.add(verifyElement(consolidation.getChild()));
					}
					e.setChildren(newChildren.toArray(new Element[newChildren.size()]));
				}
			}
		}
	}

	private void commitConsolidationsInternal() throws JocException {
		addConsolidationsInternal(consolidationBuffer);
		consolidationBuffer.clear();
	}

	public void commitConsolidations() throws JocException {
		if (isAutoCommit())
			log.warn("Explicit commit is called on TreeManager " + getName() + " but autocommit is still active.");
		commitConsolidationsInternal();
	}

	@Override
	public void updateConsolidations(IConsolidation[] consolidations) throws OlapException, JocException {
		clearConsolidations();
		addConsolidations(consolidations);
		commitConsolidationsInternal();
	}

	@Override
	public Attribute[] getAttributes() throws OlapException, JocException {
		return attributes.values().toArray(new Attribute[attributes.values().size()]);
	}

	@Override
	public Map<String, IElement[]> getChildrenMap() throws OlapException {
		HashMap<String, IElement[]> result = new HashMap<String, IElement[]>();
		for (IElement e : getElements()) {
			result.put(e.getKey(), e.getChildren());
		}
		return result;
	}

	@Override
	public Map<String, Map<IAttribute, Object>> getAttributesMap() throws OlapException {
		HashMap<String, Map<IAttribute, Object>> result = new HashMap<String, Map<IAttribute, Object>>();
		for (IElement e : getElements()) {
			HashMap<IAttribute, Object> attributes = new HashMap<IAttribute, Object>();
			for (IAttribute a : getAttributes()) {
				Object value = e.getAttributeValue(a);
				if (value != null)
					attributes.put(a, value);
			}
			if (!attributes.isEmpty())
				result.put(e.getKey(), attributes);
		}
		return result;
	}

	@Override
	public Map<String, Map<String, Double>> getWeightsMap() throws OlapException {
		HashMap<String, Map<String, Double>> result = new HashMap<String, Map<String, Double>>();
		for (IElement e : getElements()) {
			HashMap<String, Double> weights = new HashMap<String, Double>();
			for (IElement p : e.getParents()) {
				weights.put(p.getKey(), e.getWeight(p));
			}
			if (!weights.isEmpty())
				result.put(e.getKey(), weights);
		}
		return result;
	}

	public void clear() {
		for (Element e : lookup.values()) {
			e.setParents(null);
			e.setChildren(null);
			e.setAttributes(null);
			e.setWeights(null);
		}
		clearElementsInternal();
		attributes.clear();
	}

	// returns the maximal depth i.e. the length of the longest path for the tree
	public int getLevelsCount() {
		ITreeElement root = getRoot();
		return getLevelsCount(root);
	}

	public int getLevelsCount(ITreeElement element) {
		return getLevelsCount(element, new HashMap<>());
	}

	private int getLevelsCount(ITreeElement element, Map<ITreeElement, Integer> known) {
		Integer result = known.get(element);
		if (result == null) {
			result = 0;
			for (ITreeElement c : element.getChildren()) {
				result = Math.max(result, 1 + getLevelsCount(c, known));
			}
			known.put(element, result);
		}
		return result;
	}

	public List<ITreeElement> getElementsByAttribute(IAttribute attribute, String value) {
		List<ITreeElement> result = new ArrayList<ITreeElement>();
		for (Element e : lookup.values()) {
			Object attributeValue = getAttributeValue(attribute, e, false);
			if (attributeValue != null && attributeValue.equals(value)) {
				result.add(e);
			}
		}
		return result;
	}

	public void setAutoCommit(boolean autoCommit) {
		this.autoCommit = autoCommit;
	}

	public boolean isAutoCommit() {
		return autoCommit;
	}

	@Override
	public boolean hasConsolidatedElements() {
		return lookup.keySet().size() != rootElements.size();
	}

	@Override
	public Element[] getBasesElements() throws OlapException, JocException {
		List<Element> result = new ArrayList<Element>(lookup.size());
		for (Element e : lookup.values()) {
			if (e.getChildCount() == 0)
				result.add(e);
		}
		return result.toArray(new Element[result.size()]);
	}

	public int getBaseElementCount() {
		int result = 0;
		for (Element e : lookup.values()) {
			if (e.getChildCount() == 0)
				result++;
		}
		return result;
	}

	@Override
	public int removeAllConsolidations() {
		int result = 0;
		for (IElement e : lookup.values()) {
			if (e.getChildCount() > 0)
				result++;
		}
		clearConsolidations();
		commitConsolidationsInternal();
		return result;
	}

	public ITreeExporter getExporter() {
		return new TreeManagerExporter();
	}

	@Override
	public void appendElements(IElement[] elements) throws OlapException, JocException {
		for (IElement e : elements) {
			Element internal = provideElement(e);
			internal.setValue(e.getType());
		}
	}

	@Override
	public Element[] getElementsByName(String[] names) throws OlapException, JocException {
		Element[] result = new Element[names.length];
		for (int i = 0; i < names.length; i++) {
			result[i] = getElement(names[i]);
		}
		return result;
	}

	@Override
	public void moveElements(IElement[] elements, Integer[] positions) throws OlapException, JocException {
		if (elements.length != positions.length) {
			throw new JocException("elements lenght must be equal to length of positions.");
		}
		for (int i = 0; i < elements.length; i++) {
			findElement(elements[i].getName()).setPosition(positions[i]);
		}
		Map<String, Boolean> sortDef = new HashMap<>();
		sortDef.put(NamingUtil.getElementnamePosition(), false);
		sort(sortDef, true, true);
	}

	public void sort(Map<String, Boolean> sortDefinition, boolean sortPositions, boolean fallbackToId) {
		if (!sortDefinition.isEmpty()) {
			Set<String> checkSet = new HashSet<>(sortDefinition.keySet());
			for (String field : checkSet) {
				if (!field.equals(NamingUtil.getElementnameElement()) && !field.equals(NamingUtil.getElementnamePosition())
						&& attributes.get(getKey(field)) == null) {
					log.info("Sort input " + field + " is not a valid attribute. Ignoring.");
					sortDefinition.remove(field);
				}
			}
			Comparator<IElement> comparator = new ElementSorter(sortDefinition, fallbackToId);

			if (sortPositions) {
				// sort the element order (necessary for root element order)
				List<Element> elements = new ArrayList<Element>(lookup.values());
				Collections.sort(elements, comparator);
				lookup.clear();
				rootElements.clear();
				for (int i = 0; i < elements.size(); i++) {
					Element element = elements.get(i);
					element.setPosition(i);
					lookup.put(element.getKey(), element);
					if (element.getParentCount() == 0) {
						rootElements.add(element);
					}
				}
			} else { // sort root elements according to order criteria
				List<Element> rootList = new ArrayList<Element>(rootElements);
				rootList.sort(comparator);
				rootElements.clear();
				rootElements.addAll(rootList);
			}

			// sort the children
			for (Element e : lookup.values()) {
				if (e.getChildCount() > 1) {
					Element[] children = e.getChildren();
					Arrays.sort(children, comparator);
					e.setChildren(children);
				}
			}
		}

	}

	@Override
	public void setConsolidationMode(ConsolidationMode mode) {
		this.mode = mode;
	}

	@Override
	public Element getElementById(long id) throws OlapException, JocException {
		return lookupId.get(id);
	}

	public void setOpenLevelsCount(int openLevelsCount) {
		this.openLevelsCount = openLevelsCount;
	}

	@Override
	public int getOpenLevelsCount() {
		return openLevelsCount;
	}

	public boolean isCompleteDimension() {
		return completeDimension;
	}

	public void setCompleteDimension(boolean completeDimension) {
		this.completeDimension = completeDimension;
	}

	public boolean isLoaded() {
		return false;
	}

	public Collection<String> getMatches() {
		return matches;
	}

	public void setMatches(Collection<String> matches) {
		this.matches = matches;
	}

	public Set<String> getKeySet() {
		return lookup.keySet();
	}

	public Map<String, List<IElement>> getAttributeSearch(IAttribute attribute) {
		Map<String, List<IElement>> result = new HashMap<String, List<IElement>>();
		for (Element element : getElementsSet()) {
			if (element != null) {
				Object attributeValue = element.getAttributeValue(attribute);
				// Bucket key is always the String form -- attributeValue itself may be a
				// Double/Number for a numeric attribute. Looking a bucket up by the raw,
				// non-String attributeValue (as this used to) never matches the String key
				// it was inserted under, so every element silently got its own fresh,
				// one-entry bucket that immediately overwrote (Map#put) whatever bucket
				// already existed for that same value's String form -- for a numeric
				// attribute shared by N elements, only the last one processed survived in
				// the result. Confirmed via a real search this fed (TreeCondition, the
				// DynamicElement/DimensionFilter filter path): a filter condition on a
				// numeric attribute matched at most one element per distinct value.
				String key = (attributeValue == null || attributeValue.toString().trim().isEmpty()) ? "" // to be able to filter attributes using isEmpty
						: attributeValue.toString();
				List<IElement> elements = result.get(key);
				if (elements == null) {
					elements = new ArrayList<>();
					result.put(key, elements);
				}
				elements.add(element);
			}
		}
		return result;
	}

	@Override
	public void setId(Long id) {
		this.id = id;
	}

	public ITreeElement getSubstitutedRoot() {
		return substitutedRoot;
	}

	public void setSubstitutedRoot(ITreeElement substitutedRoot) {
		this.substitutedRoot = substitutedRoot;
	}

	@Override
	public ElementExpansion getExpansion() {
		return expansion;
	}

	@Override
	public void setExpansion(ElementExpansion expansion) {
		this.expansion = expansion;
	}

	public void mapElementId(Long oldId, Long newId) {
		Element e = lookupId.remove(oldId);
		if (e != null) {
			e.setId(newId);
			lookupId.put(newId, e);
		}
	}

	protected boolean containsElement(IElement element) {
		return lookup.containsKey(element.getKey());
	}

	public Row toRow(IElement element, Map<String, Object> externals) {
		Row result = new Row();
		result.setName(getName());
		Map<String, Object> attributes = new HashMap<>();
		for (IAttribute a : getAttributes()) {
			attributes.put(a.getName(), element.getAttributeValue(a));
		}
		attributes.putAll(externals);
		for (Map.Entry<String, Object> entry : attributes.entrySet()) {
			Column c = new Column(entry.getKey());
			c.setValue(entry.getValue());
			result.addColumn(c);
		}
		return result;
	}

}

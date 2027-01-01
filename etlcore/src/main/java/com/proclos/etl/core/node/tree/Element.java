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

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.util.IcuCollationUtil;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class Element extends NamedValue<ElementType> implements ITreeElement {

	private Element[] children;
	private Element[] parents;
	private Map<Long, Double> weights;
	private Map<String, Object> attributes;
	private long id;
	private boolean visible = true;
	private int position;
	private ElementOperation operation = ElementOperation.SUM;
	private String script;
	private String key;
	/** What is shown in place of the name, where the backend gave one (IElement.getCaption, XMLA); null: the name. */
	private String caption;

	@Override
	public String getCaption() {
		return caption != null ? caption : getName();
	}

	/** Sets the caption; the element's own name (or null) means none. */
	public void setCaption(String caption) {
		this.caption = caption == null || caption.equals(getName()) ? null : caption;
	}

	public Element(String name, ElementType type, Long id) {
		setName(name);
		setValue(type);
		this.id = id;
		this.position = id != null ? id.intValue() : 0;
	}

	@Deprecated
	public Object getAttributeValue(String name) throws JocException, OlapException {
		// delegates rather than reading the map directly, so subclasses resolving values lazily (FluxolapElement) are honored
		return getAttributeValue(new Attribute(name, ElementType.ELEMENT_STRING));
	}

	@Override
	public Object getAttributeValue(IAttribute attribute) throws JocException, OlapException {
		return (attributes != null) ? attributes.get(attribute.getKey()) : null;
	}

	public void setAttributeValue(IAttribute attribute, Object value) {
		// This is a copy on write. Do not use for mass data. Use TreeManager.addAttributeValue() instead.
		Map<String, Object> newAttributes = new ConcurrentHashMap<>();
		if (attributes != null) {
			newAttributes.putAll(attributes);
		}
		newAttributes.put(attribute.getKey(), value);
		attributes = newAttributes;
	}

	@Override
	public int getChildCount() throws OlapException, JocException {
		return (children != null) ? children.length : 0;
	}

	@Override
	public Element[] getChildren() throws OlapException, JocException {
		return (children != null) ? children : new Element[0];
	}

	protected Element getChild(String name) {
		if (children != null)
			for (Element c : children) {
				if (name.equals(c.getName()))
					return c;
			}
		return null;
	}

	protected void removeChild(Element child) {
		if (children != null && children.length > 0) {
			Element[] newChildren = new Element[children.length - 1];
			int j = 0;
			for (int i = 0; i < children.length; i++) {
				if (!children[i].equals(child)) {
					newChildren[j] = children[i];
					j++;
				}
			}
			children = null;
			setChildren(newChildren);
		}
	}

	public void setChildren(Element[] children) {
		this.children = children;
	}

	@Override
	public int getParentCount() throws OlapException, JocException {
		return (parents != null) ? parents.length : 0;
	}

	@Override
	public Element[] getParents() throws OlapException, JocException {
		return (parents != null) ? parents : new Element[0];
	}

	protected void setParents(Element[] parents) {
		this.parents = parents;
	}

	protected Element getParent(String name) {
		if (parents != null)
			for (Element p : parents) {
				if (name.equals(p.getName()))
					return p;
			}
		return null;
	}

	protected void removeParent(Element parent) {
		if (parents != null && parents.length > 0) {
			Element[] newParents = new Element[parents.length - 1];
			int j = 0;
			for (int i = 0; i < parents.length; i++) {
				if (!parents[i].equals(parent)) {
					newParents[j] = parents[i];
					j++;
				} else if (weights != null)
					weights.remove(parent.getId());
			}
			parents = null;
			setParents(newParents);
		}
	}

	@Override
	public Map<String, IElement[]> getSubTree() throws OlapException, JocException {
		Map<String, IElement[]> result = new HashMap<String, IElement[]>();
		collectSubTree(result);
		return result;
	}

	/** Every element once, not once per path to it. */
	private void collectSubTree(Map<String, IElement[]> result) {
		Element[] nonNullChildren = getChildren();
		if (result.putIfAbsent(getKey(), nonNullChildren) == null) {
			for (Element c : nonNullChildren) {
				c.collectSubTree(result);
			}
		}
	}

	@Override
	public Map<String, Object> getAttributes() {
		return attributes;
	}

	public void setAttributes(Map<String, Object> attributes) {
		this.attributes = attributes;
	}

	@Override
	public Map<String, Map<String, Object>> getSubTreeAttributes() throws OlapException, JocException {
		Map<String, Map<String, Object>> result = new HashMap<String, Map<String, Object>>();
		collectSubTreeAttributes(result);
		return result;
	}

	private void collectSubTreeAttributes(Map<String, Map<String, Object>> result) {
		Map<String, Object> attributes = getAttributes();
		if (result.putIfAbsent(getKey(), attributes != null ? attributes : new HashMap<String, Object>(0, 1)) == null) {
			for (Element c : getChildren()) {
				c.collectSubTreeAttributes(result);
			}
		}
	}

	// returns the base element type independent of consolidation
	public ElementType getValue() {
		return (super.getValue() != null) ? super.getValue() : ElementType.ELEMENT_NUMERIC;
	}

	@Override
	public ElementType getType() {
		if (super.getValue().isDynamic())
			return super.getValue();
		if (getChildCount() > 0)
			return ElementType.ELEMENT_CONSOLIDATED;
		if (getChildCount() == 0 && ElementType.ELEMENT_CONSOLIDATED.equals(super.getValue()))
			return ElementType.ELEMENT_NUMERIC;
		return getValue();
	}

	@Override
	public Double getWeight(IElement parent) throws OlapException, JocException {
		if (parent != null && weights != null && weights.containsKey(parent.getId())) {
			// NOTE: for memory efficiency we store only non 1 weights. This requires that the given element MUST be a parent to obtain correct results.
			return weights.get(parent.getId());
		}
		return 1.0;
	}

	protected Map<Long, Double> getWeights() {
		return (weights != null) ? weights : new HashMap<Long, Double>();
	}

	protected void setWeights(Map<Long, Double> weights) {
		this.weights = weights;
	}

	public Element copyOf() {
		Element e = new Element(getName(), getType(), getId());
		e.attributes = getAttributes();
		e.children = children;
		e.parents = parents;
		e.weights = weights != null ? new HashMap<>(weights) : null;
		e.position = position;
		e.operation = operation;
		e.visible = visible;
		e.script = script;
		e.caption = caption;
		return e;
	}

	@Override
	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public boolean isVisible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	@Override
	public int getPosition() {
		return position;
	}

	public void setPosition(int position) {
		this.position = position;
	}

	@Override
	public void setOperation(ElementOperation operation) {
		this.operation = operation;
	}

	@Override
	public ElementOperation getOperation() {
		return operation;
	}

	public ElementOperation getAggOperation() {
		ElementOperation op = getOperation();
		if (op == null) {
			return ElementOperation.SUM;
		}
		switch (op) {
			case LEAVES:
				return ElementOperation.SUM;
			default:
				return op;
		}
	}

	@Override
	public void setScript(String script) {
		this.script = script;
	}

	@Override
	public String getScript() {
		return script;
	}

	@Override
	public void invertChildrenOrder() {
		Collections.reverse(Arrays.asList(getChildren()));
	}

	@Override
	public String getKey() {
		if (key == null) {
			key = IcuCollationUtil.sanitize(getName());
		}
		return key;
	}

	public void setKey(String key) {
		this.key = key;
	}

	@Override
	public void setName(String name) {
		super.setName(name);
		key = null;
	}

}

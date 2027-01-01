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

package com.proclos.etl.components.extract;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class JsonNormalizer {

	public static final String defaultElementTarget = "_OrigName";
	public static final String defaultContentTarget = "_OrigContent";
	public static final String etlNameElementSource = ":element";
	public static final String etlNameContentSource = ":content";

	private static final Logger log = LogManager.getLogger(JsonNormalizer.class);

	private String elementTarget;
	private String contentTarget;
	private String etlElement;

	private class JsonArrayEntry implements Entry<String, JsonNode> {
		private int pos;
		private JsonNode node;

		private JsonArrayEntry(int pos, JsonNode node) {
			this.pos = pos;
			this.node = node;
		}

		@Override
		public String getKey() {
			return String.valueOf(pos);
		}

		@Override
		public JsonNode getValue() {
			return node;
		}

		@Override
		public JsonNode setValue(JsonNode value) {
			JsonNode old = node;
			this.node = value;
			return old;
		}

	}

	private class JsonIterator implements Iterator<Entry<String, JsonNode>> {

		private Iterator<Entry<String, JsonNode>> fieldIterator;
		private Iterator<JsonNode> elementIterator;
		private int arrayPos = 0;

		public JsonIterator(JsonNode node) {
			fieldIterator = node.fields();
			if (node.isArray()) {
				elementIterator = node.elements();
			}
		}

		@Override
		public boolean hasNext() {
			return (fieldIterator.hasNext() || (elementIterator != null && elementIterator.hasNext()));
		}

		@Override
		public Entry<String, JsonNode> next() {
			if (fieldIterator.hasNext()) {
				return fieldIterator.next();
			} else if (elementIterator != null && elementIterator.hasNext()) {
				JsonNode node = elementIterator.next();
				arrayPos++;
				return new JsonArrayEntry(arrayPos, node);
			} else {
				return null;
			}
		}

	}

	public JsonNormalizer() {
	}

	public void setElementTarget(String elementTarget) {
		this.elementTarget = elementTarget;
	}

	public String getElementTarget() {
		return elementTarget;
	}

	public void setContentTarget(String contentTarget) {
		this.contentTarget = contentTarget;
	}

	public String getContentTarget() {
		return contentTarget;
	}

	/*
	 * private boolean isActive() { return elementTarget != null || contentTarget != null || etlElement != null; }
	 */

	private int getNextLevelId(int level, Map<Integer, Integer> levelids) {
		Integer id = levelids.get(level);
		if (id == null) {
			id = 0;
		}
		id++;
		levelids.put(level, id);
		return id;
	}

	private String getNameSuffix(int level, int id) {
		return "L" + level + "N" + id;
	}

	private ITreeElement createETLElement(ITreeManager manager, Map.Entry<String, JsonNode> entry, int level, Map<Integer, Integer> levelids)
			throws ComponentRuntimeException {
		ITreeElement result = null;
		if (etlNameElementSource.equals(etlElement)) {
			result = manager.provideElement(entry.getKey(), ElementType.ELEMENT_NUMERIC);
		} else if (etlNameContentSource.equals(etlElement)) {
			String name = null;
			if (entry.getValue().isValueNode()) {
				name = getContent(entry.getValue());
			}
			if (name == null || name.isEmpty()) {
				name = entry.getKey() + getNameSuffix(level, getNextLevelId(level, levelids));
				log.warn("Node content is empty. Using internal unique name " + name + " instead.");
			}
			result = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
		} else {
			String nameSuffix = getNameSuffix(level, getNextLevelId(level, levelids));
			result = manager.provideElement(entry.getKey() + nameSuffix, ElementType.ELEMENT_NUMERIC);
		}
		return result;
	}

	private void addAttribute(ITreeManager manager, IElement element, String name, String value) {
		if (manager.getAttributeByName(name) == null) {
			manager.addAttribute(name, ElementType.ELEMENT_STRING);
		}
		manager.addAttributeValue(manager.getAttributeByName(name), element, value);
	}

	/** The text of a value, on one line; empty for null. */
	private static String getContent(JsonNode value) {
		return value.isNull() ? "" : value.asText().replaceAll("\\r\\n|\\r|\\n", " ").trim();
	}

	private ITreeElement createElement(ITreeManager manager, Map.Entry<String, JsonNode> entry, int level, Map<Integer, Integer> levelids)
			throws ComponentRuntimeException {
		String tagName = entry.getKey();
		ITreeElement result = createETLElement(manager, entry, level, levelids);
		if (elementTarget != null) {
			addAttribute(manager, result, elementTarget, tagName);
		}
		if (contentTarget != null && entry.getValue().isValueNode()) {
			addAttribute(manager, result, contentTarget, getContent(entry.getValue()));
		}
		JsonIterator nodes = new JsonIterator(entry.getValue());
		while (nodes.hasNext()) {
			Map.Entry<String, JsonNode> childEntry = (Map.Entry<String, JsonNode>) nodes.next();
			ITreeElement child = createElement(manager, childEntry, level + 1, levelids);
			manager.addConsolidation(result, child, 1.0);
		}
		return result;
	}

	public ITreeManager normalize(JsonNode document) throws ComponentRuntimeException {
		ITreeManager manager = new TreeManager("Normalizer");
		manager.setAutoCommit(false);
		Map<Integer, Integer> ids = new HashMap<Integer, Integer>();
		JsonIterator nodes = new JsonIterator(document);
		while (nodes.hasNext()) {
			Map.Entry<String, JsonNode> entry = (Map.Entry<String, JsonNode>) nodes.next();
			createElement(manager, entry, 0, ids);
		}
		manager.commitAttributeValues();
		manager.commitConsolidations();
		manager.setAutoCommit(true);
		return manager;
	}

	public String getEtlElement() {
		return etlElement;
	}

	public void setEtlElement(String etlElement) {
		this.etlElement = etlElement;
	}
}

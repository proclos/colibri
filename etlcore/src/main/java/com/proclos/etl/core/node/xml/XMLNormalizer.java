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

package com.proclos.etl.core.node.xml;

import java.util.HashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.Text;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class XMLNormalizer {

	public static final String defaultElementTarget = "_OrigName";
	public static final String defaultContentTarget = "_OrigContent";
	public static final String etlNameElementSource = ":element";
	public static final String etlNameContentSource = ":content";

	private static final Logger log = LogManager.getLogger(XMLNormalizer.class);

	private String elementTarget;
	private String contentTarget;
	private String etlElement;

	public XMLNormalizer() {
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

	/** The element's own text, in however many pieces (CDATA sections, around subelements); null if it is only white space. */
	private static String getContent(Element element) {
		StringBuilder result = new StringBuilder();
		NodeList children = element.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			if (children.item(i) instanceof Text t) {
				result.append(t.getData());
			}
		}
		String content = result.toString().strip();
		return content.isEmpty() ? null : content;
	}

	private ITreeElement createETLElement(ITreeManager manager, Element element, int level, Map<Integer, Integer> levelids) throws ComponentRuntimeException {
		ITreeElement result = null;
		if (etlNameElementSource.equals(etlElement)) {
			result = manager.provideElement(element.getTagName(), ElementType.ELEMENT_NUMERIC);
		} else if (etlNameContentSource.equals(etlElement)) {
			String name = getContent(element);
			if (name == null) {
				name = element.getTagName() + getNameSuffix(level, getNextLevelId(level, levelids));
				log.warn("Node content is empty. Using internal unique name " + name + " instead.");
			}
			result = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
		} else if (etlElement != null) {
			String attributeValue = element.getAttribute(etlElement);
			if (!StringUtils.isEmpty(attributeValue)) {
				result = manager.provideElement(attributeValue, ElementType.ELEMENT_NUMERIC);
			} else {
				String nameSuffix = getNameSuffix(level, getNextLevelId(level, levelids));
				result = manager.provideElement(element.getTagName() + nameSuffix, ElementType.ELEMENT_NUMERIC);
				log.warn("Attribute " + etlElement + " has empty value. Using internal unique name " + result.getName() + " instead.");
			}
		} else {
			String nameSuffix = getNameSuffix(level, getNextLevelId(level, levelids));
			result = manager.provideElement(element.getTagName() + nameSuffix, ElementType.ELEMENT_NUMERIC);
		}
		return result;
	}

	private void addAttribute(ITreeManager manager, IElement element, String name, String value) {
		if (manager.getAttributeByName(name) == null) {
			manager.addAttribute(name, ElementType.ELEMENT_STRING);
		}
		manager.addAttributeValue(manager.getAttributeByName(name), element, value);
	}

	private ITreeElement createElement(ITreeManager manager, Element element, int level, Map<Integer, Integer> levelids) throws ComponentRuntimeException {
		ITreeElement result = createETLElement(manager, element, level, levelids);
		NamedNodeMap attributes = element.getAttributes();
		for (int i = 0; i < attributes.getLength(); i++) {
			Node a = attributes.item(i);
			addAttribute(manager, result, a.getNodeName(), a.getNodeValue());
		}
		if (elementTarget != null && !(etlNameElementSource.equals(elementTarget) && etlNameElementSource.equals(etlElement))) { // else it is the name already
			addAttribute(manager, result, elementTarget, element.getTagName());
		}
		String content = contentTarget != null ? getContent(element) : null;
		if (content != null) {
			addAttribute(manager, result, contentTarget, content);
		}
		NodeList children = element.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			Node c = children.item(i);
			if (c instanceof Element) {
				ITreeElement child = createElement(manager, (Element) c, level + 1, levelids);
				manager.addConsolidation(result, child, 1.0);
			}
		}
		return result;
	}

	public ITreeManager normalize(Document document) throws ComponentRuntimeException {
		ITreeManager manager = new TreeManager("Normalizer");
		manager.setAutoCommit(false);
		Map<Integer, Integer> ids = new HashMap<Integer, Integer>();
		createElement(manager, document.getDocumentElement(), 0, ids);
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

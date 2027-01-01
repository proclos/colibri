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

import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.DOMException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.etl.core.util.XMLUtil;

public class XMLDeNormalizer {

	private static final Logger log = LogManager.getLogger(XMLDeNormalizer.class);

	private String elementSource;
	private String contentSource;
	private String etlElement;

	private Map<String, IAttribute> attributeCache = new HashMap<>();

	public XMLDeNormalizer() {
	}

	private IAttribute getAttribute(String name) throws ComponentRuntimeException {
		if (attributeCache.containsKey(name)) {
			return attributeCache.get(name);
		}
		IAttribute a = new Attribute(name, IElement.ElementType.ELEMENT_STRING);
		attributeCache.put(name, a);
		return a;
	}

	public void setElementSource(String elementSource) {
		this.elementSource = elementSource;
	}

	public String getElementSource() {
		return elementSource;
	}

	public void setContentSource(String contentSource) {
		this.contentSource = contentSource;
	}

	public String getContentSource() {
		return contentSource;
	}

	/*
	 * private boolean isActive() { return elementSource != null || contentSource != null || etlElement != null; }
	 */

	private String getAttribute(IElement e, IAttribute a) {
		Object o = e.getAttributeValue(a);
		return o == null ? null : o.toString();
	}

	private void createElement(Document document, Node parent, IDimension treeManager, IElement element, int level, Map<Integer, Integer> levelids)
			throws ComponentRuntimeException {
		String elementName = null;
		if (elementSource != null) {
			elementName = XMLNormalizer.etlNameElementSource.equals(elementSource) ? element.getName() : getAttribute(element, getAttribute(elementSource));
			if (StringUtils.isEmpty(elementName)) {
				log.warn("Element " + element.getName() + " has empty attribute " + elementSource + ". Ignoring it and its subelements.");
				if (parent == document) {
					throw new ComponentRuntimeException("Document root invalid. No single element exists in the resulting XML document.");
				}
				return;
			}
		} else {
			elementName = getAttribute(element, getAttribute(XMLNormalizer.defaultElementTarget));
			if (StringUtils.isEmpty(elementName)) {
				elementName = element.getName();
			}
		}
		Element result = null;
		try {
			result = document.createElement(elementName);
		} catch (DOMException e) {
			try {
				String cleanedName = elementName.replaceAll("[^A-Za-z0-9]", "");
				result = document.createElement(cleanedName);
				log.warn("Element name " + elementName + " is not a valid XML name. Cleaning it to " + cleanedName + " instead.");
			} catch (DOMException e1) {
				log.warn("Element name " + elementName + " is not a valid XML name. Ignoring it and its subelements.");
				if (parent == document) {
					throw new ComponentRuntimeException("Document root invalid. No single element exists in the resulting XML document.", e);
				}
				return;
			}
		}
		String content = null;
		if (contentSource != null) {
			content = XMLNormalizer.etlNameElementSource.equals(contentSource) ? element.getName() : getAttribute(element, getAttribute(contentSource));
		}
		if (content != null && !content.isEmpty()) {
			result.appendChild(document.createTextNode(content)); // escaped when the document is written
		}
		parent.appendChild(result);
		for (IAttribute a : treeManager.getAttributes()) {
			String name = a.getName();
			if (!name.equals(elementSource) && !name.equals(contentSource) && !name.equalsIgnoreCase(XMLNormalizer.defaultContentTarget)
					&& !name.equalsIgnoreCase(XMLNormalizer.defaultElementTarget)) {
				String value = getAttribute(element, a);
				if (!StringUtils.isEmpty(value)) {
					result.setAttribute(a.getName(), value);
				}
			}
		}
		if (etlElement != null) { // write to attribute target
			try {
				result.setAttribute(etlElement, element.getName());
			} catch (DOMException e) {
				throw new ComponentRuntimeException("'" + etlElement + "' is not a valid attribute name.", e);
			}
		}
		for (IElement c : element.getChildren()) {
			createElement(document, result, treeManager, c, level + 1, levelids);
		}
	}

	public Document denormalize(IDimension treeManager) throws ComponentRuntimeException {
		try {
			Map<Integer, Integer> ids = new HashMap<Integer, Integer>();
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			Document target = factory.newDocumentBuilder().newDocument();
			IElement[] rootElements = treeManager.getRootElements();
			if (rootElements.length == 0) {
				throw new ComponentRuntimeException("The tree has no elements, and an XML document needs one.");
			}
			Node documentRoot = target;
			if (rootElements.length > 1) { // single root node. consider it as unique document node AND regular element;
				documentRoot = target.createElement(treeManager.getName());
				target.appendChild(documentRoot);
				log.warn("Trying to build XML document with multiple root nodes. Generating it under new root node: " + treeManager.getName());
				for (IElement e : rootElements) {
					createElement(target, documentRoot, treeManager, e, 0, ids);
				}
			} else {
				createElement(target, target, treeManager, rootElements[0], 0, ids);
			}
			// parsed again: the names with a prefix get their namespaces, which XPath and XSLT look at
			StringWriter xml = new StringWriter();
			TransformerFactory.newInstance().newTransformer().transform(new DOMSource(target), new StreamResult(xml));
			return XMLUtil.dataDocumentFactory().newDocumentBuilder().parse(new InputSource(new StringReader(xml.toString())));
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public String getEtlElement() {
		return etlElement;
	}

	public void setEtlElement(String etlElement) {
		this.etlElement = etlElement;
	}

}

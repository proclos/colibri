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

package com.proclos.colibriweb.etl.documentation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

/**
 * Secrets in a component's XML, kept from the AI model: what an MCP tool returns goes to the model's provider, and a
 * connection may hold its password in plain text. {@link #hide} replaces the text of every secret by {@link #HIDDEN};
 * {@link #restore} puts the stored values back where the model returns {@link #HIDDEN}, at the same place (element path).
 * A secret is a leaf element named like one ({@code password}, {@code clientSecret}, {@code credentials}), one marked
 * {@code encrypted="true"}, or a leaf whose {@code name} attribute is named like one (a parameter or variable). Plan
 * ai-mcp-integration §6.1.
 */
public final class EtlSecrets {

	public static final String HIDDEN = "(hidden)";

	private EtlSecrets() {
	}

	public static boolean isSecret(Element e) {
		if (!e.getChildren().isEmpty()) {
			return false;
		}
		if (DocumentationBuilder.isSecretName(e.getName()) || "true".equalsIgnoreCase(e.getAttributeValue("encrypted"))) {
			return true;
		}
		String name = e.getAttributeValue("name");
		return name != null && DocumentationBuilder.isSecretName(name);
	}

	/** The XML with every secret's text replaced by {@link #HIDDEN} (an empty one stays empty); unparsable XML unchanged. */
	public static String hide(String xml) {
		if (xml == null || xml.isBlank()) {
			return xml;
		}
		Element root;
		try {
			root = XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			return xml;
		}
		List<Element> secrets = new ArrayList<>();
		collect(root, secrets);
		if (secrets.isEmpty()) {
			return xml;
		}
		for (Element s : secrets) {
			if (!s.getText().isBlank()) {
				s.setText(HIDDEN);
			}
		}
		return toString(root);
	}

	/**
	 * The XML with each {@link #HIDDEN} secret replaced by the stored one at the same place (its text and its
	 * {@code encrypted} attribute). {@code storedXml} null: no stored component. Throws {@link IllegalArgumentException}
	 * naming the places where no stored secret matches.
	 */
	public static String restore(String xml, String storedXml) {
		if (xml == null || !xml.contains(HIDDEN)) {
			return xml;
		}
		Element root;
		try {
			root = XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			return xml; // the validation reports it
		}
		Map<String, Element> stored = new HashMap<>();
		if (storedXml != null && !storedXml.isBlank()) {
			try {
				List<Element> list = new ArrayList<>();
				collect(XMLUtil.stringTojdom(storedXml), list);
				list.forEach(e -> stored.put(path(e), e));
			} catch (Exception e) {
				// nothing to restore from
			}
		}
		List<Element> secrets = new ArrayList<>();
		collect(root, secrets);
		List<String> missing = new ArrayList<>();
		for (Element s : secrets) {
			if (!HIDDEN.equals(s.getTextTrim())) {
				continue;
			}
			Element old = stored.get(path(s));
			if (old == null) {
				missing.add(path(s));
				continue;
			}
			s.setText(old.getText());
			if (old.getAttribute("encrypted") != null) {
				s.setAttribute("encrypted", old.getAttributeValue("encrypted"));
			} else {
				s.removeAttribute("encrypted");
			}
		}
		if (!missing.isEmpty()) {
			throw new IllegalArgumentException("No stored value for " + String.join(", ", missing) + ": a hidden secret can only be kept where the stored "
					+ "component has one at the same place. Leave the element out, or ask the user to enter the value in the ETL editor.");
		}
		return toString(root);
	}

	private static String toString(Element root) {
		try {
			return XMLUtil.jdomToString(root);
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void collect(Element e, List<Element> into) {
		if (isSecret(e)) {
			into.add(e);
		}
		for (Element c : e.getChildren()) {
			collect(c, into);
		}
	}

	/** The element's place below the root: names, a name attribute where there is one, the index among same siblings. */
	public static String path(Element e) {
		List<String> parts = new ArrayList<>();
		for (Element cur = e; cur.getParentElement() != null; cur = cur.getParentElement()) {
			String part = cur.getName();
			String name = cur.getAttributeValue("name");
			if (name != null) {
				part += "[@name='" + name + "']";
			}
			Element parent = cur.getParentElement();
			int index = 0;
			int count = 0;
			for (Element sibling : parent.getChildren(cur.getName())) {
				if (name == null || name.equals(sibling.getAttributeValue("name"))) {
					if (sibling == cur) {
						index = count;
					}
					count++;
				}
			}
			if (count > 1) {
				part += "[" + (index + 1) + "]";
			}
			parts.add(0, part);
		}
		return "/" + String.join("/", parts);
	}
}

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

package com.proclos.colibriweb.mcp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * A component type's XML as a compact outline, built from its XSD: every element and attribute with how often it may
 * occur, its type or allowed values, its default, whether it is hidden in the designer, and, from the component
 * reference ({@link OptionMeanings}), what it means. All the possibilities of the schema in a few lines, without the
 * schema's syntax; read_reference and component_types show it beside the reference's prose and example.
 */
final class SchemaOutline {

	private static final String XS = "http://www.w3.org/2001/XMLSchema";

	/** One line: an element, an attribute or the start of a choice, with its path below the root (segments, "@x" for an attribute). */
	record Line(int depth, String label, List<String> path, boolean attribute, String occurs, String type, String defaultValue, boolean hidden,
			boolean required, String sameAs) {
	}

	private final Map<String, Element> complexTypes = new HashMap<>();
	private final Map<String, Element> simpleTypes = new HashMap<>();
	private final Map<String, Element> groups = new HashMap<>();
	private final Map<String, Element> attributeGroups = new HashMap<>();
	private final Map<String, String> rendered = new HashMap<>();
	private final Map<String, Integer> renderedSize = new HashMap<>();
	/** A type used again is written out again up to this many lines, larger ones refer to the first place (the Calendar's levels). */
	private static final int COLLAPSE_FROM = 8;
	private final List<Line> lines = new ArrayList<>();

	private SchemaOutline(Document xsd) {
		for (Element e : children(xsd.getDocumentElement())) {
			String name = e.getAttribute("name");
			switch (e.getLocalName()) {
			case "complexType" -> complexTypes.put(name, e);
			case "simpleType" -> simpleTypes.put(name, e);
			case "group" -> groups.put(name, e);
			case "attributeGroup" -> attributeGroups.put(name, e);
			default -> {
			}
			}
		}
	}

	/** The lines of the schema's root element (the first global element: connection, extract, transform, function, load or job). */
	static List<Line> lines(Document xsd) {
		SchemaOutline o = new SchemaOutline(xsd);
		for (Element e : children(xsd.getDocumentElement())) {
			if ("element".equals(e.getLocalName())) {
				o.element(e, 0, List.of(), new HashSet<>(), true);
				break;
			}
		}
		return o.lines;
	}

	/** The outline as text, each line with its meaning from the reference where one is found. */
	static String render(List<Line> lines, OptionMeanings meanings) {
		StringBuilder out = new StringBuilder();
		for (Line l : lines) {
			out.append("  ".repeat(l.depth())).append(l.label());
			if (l.occurs() != null && !l.occurs().isEmpty()) {
				out.append(l.occurs());
			}
			if (l.required()) {
				out.append(" (required)");
			}
			if (l.type() != null && !l.type().isEmpty()) {
				out.append(" : ").append(l.type());
			}
			if (l.defaultValue() != null) {
				out.append(" = ").append(l.defaultValue());
			}
			if (l.hidden()) {
				out.append(" (hidden in the designer)");
			}
			if (l.sameAs() != null) {
				out.append(" (content as ").append(l.sameAs()).append(')');
			}
			OptionMeanings.Meaning m = meanings == null || l.path().isEmpty() ? null : meanings.find(l.path());
			if (m != null) {
				out.append(" — ").append(m.text());
				if (l.defaultValue() == null && m.defaultValue() != null && !m.defaultValue().isEmpty()) {
					out.append(" (default ").append(m.defaultValue()).append(')');
				}
			}
			out.append('\n');
		}
		return out.toString();
	}

	private void element(Element e, int depth, List<String> parentPath, Set<String> typesOnPath, boolean root) {
		Element decl = e;
		String name = e.getAttribute("name");
		if (name.isEmpty() && !e.getAttribute("ref").isEmpty()) {
			name = local(e.getAttribute("ref"));
		}
		List<String> path = root ? List.of() : append(parentPath, name);
		String occurs = root ? "" : occurs(e);
		boolean hidden = hidden(decl);
		String dflt = e.hasAttribute("default") ? e.getAttribute("default") : null;
		String typeName = local(e.getAttribute("type"));
		Element complex = typeName != null ? complexTypes.get(typeName) : child(e, "complexType");
		if (complex == null && typeName == null) {
			complex = child(e, "complexType");
		}
		if (complex == null) {
			String type = typeName != null ? simpleDescription(typeName) : inlineSimple(child(e, "simpleType"));
			lines.add(new Line(depth, name, path, false, occurs, type, dflt, hidden, false, null));
			return;
		}
		String text = textContent(complex);
		String key = typeName != null ? typeName : null;
		if (key != null && rendered.containsKey(key) && !typesOnPath.contains(key) && renderedSize.getOrDefault(key, 0) > COLLAPSE_FROM) {
			lines.add(new Line(depth, name, path, false, occurs, text, dflt, hidden, false, rendered.get(key)));
			return;
		}
		if (key != null && typesOnPath.contains(key)) {
			lines.add(new Line(depth, name, path, false, occurs, text, dflt, hidden, false, "its parent: nested again"));
			return;
		}
		lines.add(new Line(depth, name, path, false, occurs, text, dflt, hidden, false, null));
		if (key != null) {
			rendered.put(key, String.join("/", path.isEmpty() ? List.of(name) : path));
		}
		Set<String> onPath = new HashSet<>(typesOnPath);
		if (key != null) {
			onPath.add(key);
		}
		int before = lines.size();
		content(complex, depth + 1, path, onPath);
		if (key != null) {
			renderedSize.putIfAbsent(key, lines.size() - before);
		}
	}

	/** The particles and attributes of a complex type (or of a part of one). */
	private void content(Element node, int depth, List<String> path, Set<String> typesOnPath) {
		List<Element> attributes = new ArrayList<>();
		contentParts(node, depth, path, typesOnPath, attributes);
		// attributes first: they are on the element itself
		List<Line> attrLines = new ArrayList<>();
		for (Element a : attributes) {
			String name = !a.getAttribute("name").isEmpty() ? a.getAttribute("name") : local(a.getAttribute("ref"));
			if (name.equals("modified") || name.equals("modifiedBy")) {
				continue;
			}
			String type = a.hasAttribute("type") ? simpleDescription(local(a.getAttribute("type"))) : inlineSimple(child(a, "simpleType"));
			attrLines.add(new Line(depth, "@" + name, append(path, "@" + name), true, "", type, a.hasAttribute("default") ? a.getAttribute("default") : null,
					hidden(a), "required".equals(a.getAttribute("use")), null));
		}
		// insert the attribute lines before the element lines added for this node
		int insertAt = firstLineAt(depth, path);
		lines.addAll(insertAt, attrLines);
	}

	private int firstLineAt(int depth, List<String> path) {
		for (int i = lines.size() - 1; i >= 0; i--) {
			Line l = lines.get(i);
			if (l.depth() < depth) {
				return i + 1;
			}
		}
		return lines.size();
	}

	private void contentParts(Element node, int depth, List<String> path, Set<String> typesOnPath, List<Element> attributes) {
		for (Element c : children(node)) {
			switch (c.getLocalName()) {
			case "sequence", "all" -> contentParts(c, depth, path, typesOnPath, attributes);
			case "choice" -> {
				lines.add(new Line(depth, "one of" + occurs(c) + ":", List.of(), false, "", null, null, false, false, null));
				contentParts(c, depth + 1, path, typesOnPath, attributes);
			}
			case "complexContent", "simpleContent" -> {
				for (Element x : children(c)) {
					String base = local(x.getAttribute("base"));
					if (base != null && complexTypes.containsKey(base)) {
						contentParts(complexTypes.get(base), depth, path, typesOnPath, attributes);
					}
					contentParts(x, depth, path, typesOnPath, attributes);
				}
			}
			case "group" -> {
				Element g = groups.get(local(c.getAttribute("ref")));
				if (g != null) {
					contentParts(g, depth, path, typesOnPath, attributes);
				}
			}
			case "attributeGroup" -> {
				Element g = attributeGroups.get(local(c.getAttribute("ref")));
				if (g != null) {
					contentParts(g, depth, path, typesOnPath, attributes);
				}
			}
			case "attribute" -> attributes.add(c);
			case "element" -> element(c, depth, path, typesOnPath, false);
			case "any" -> lines.add(new Line(depth, "(any content)", List.of(), false, occurs(c), null, null, false, false, null));
			default -> {
			}
			}
		}
	}

	/** "text: <type>" for a complex type with simple content (a value with attributes), else null. */
	private String textContent(Element complex) {
		Element simple = child(complex, "simpleContent");
		if (simple == null) {
			return "mixed".equals(complex.getAttribute("mixed")) || "true".equals(complex.getAttribute("mixed")) ? "text" : null;
		}
		for (Element x : children(simple)) {
			String base = local(x.getAttribute("base"));
			if (base != null) {
				return "text " + simpleDescription(base);
			}
		}
		return "text";
	}

	private String simpleDescription(String typeName) {
		if (typeName == null) {
			return null;
		}
		Element st = simpleTypes.get(typeName);
		return st != null ? inlineSimple(st) : typeName;
	}

	private String inlineSimple(Element st) {
		if (st == null) {
			return null;
		}
		Element r = child(st, "restriction");
		if (r == null) {
			Element u = child(st, "union");
			return u != null ? "text" : "text";
		}
		List<String> values = new ArrayList<>();
		for (Element en : children(r)) {
			if ("enumeration".equals(en.getLocalName())) {
				values.add(en.getAttribute("value"));
			}
		}
		if (!values.isEmpty()) {
			return "{" + String.join("|", values) + "}";
		}
		String base = local(r.getAttribute("base"));
		return base != null ? simpleDescription(base) : "text";
	}

	private static String occurs(Element e) {
		String min = e.hasAttribute("minOccurs") ? e.getAttribute("minOccurs") : "1";
		String max = e.hasAttribute("maxOccurs") ? e.getAttribute("maxOccurs") : "1";
		if (min.equals("1") && max.equals("1")) {
			return "";
		}
		if (min.equals("0") && max.equals("1")) {
			return "?";
		}
		if (min.equals("0") && max.equals("unbounded")) {
			return "*";
		}
		if (min.equals("1") && max.equals("unbounded")) {
			return "+";
		}
		return "[" + min + ".." + ("unbounded".equals(max) ? "n" : max) + "]";
	}

	private static boolean hidden(Element e) {
		Element annotation = child(e, "annotation");
		if (annotation == null) {
			return false;
		}
		for (Element a : children(annotation)) {
			if ("appinfo".equals(a.getLocalName()) && a.getTextContent() != null && a.getTextContent().trim().equalsIgnoreCase("hidden")) {
				return true;
			}
		}
		return false;
	}

	private static String local(String qname) {
		if (qname == null || qname.isEmpty()) {
			return null;
		}
		int i = qname.indexOf(':');
		return i >= 0 ? qname.substring(i + 1) : qname;
	}

	private static List<String> append(List<String> path, String segment) {
		List<String> p = new ArrayList<>(path);
		p.add(segment);
		return List.copyOf(p);
	}

	private static Element child(Element e, String localName) {
		for (Element c : children(e)) {
			if (localName.equals(c.getLocalName())) {
				return c;
			}
		}
		return null;
	}

	private static List<Element> children(Element e) {
		List<Element> result = new ArrayList<>();
		for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof Element el && XS.equals(el.getNamespaceURI())) {
				result.add(el);
			}
		}
		return result;
	}
}

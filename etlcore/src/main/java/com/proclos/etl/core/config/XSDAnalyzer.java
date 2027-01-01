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

package com.proclos.etl.core.config;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.w3c.dom.Document;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.EntityResolver;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.XMLUtil;
import com.sun.xml.xsom.XSAttributeDecl;
import com.sun.xml.xsom.XSAttributeUse;
import com.sun.xml.xsom.XSComplexType;
import com.sun.xml.xsom.XSElementDecl;
import com.sun.xml.xsom.XSFacet;
import com.sun.xml.xsom.XSModelGroup;
import com.sun.xml.xsom.XSModelGroup.Compositor;
import com.sun.xml.xsom.XSParticle;
import com.sun.xml.xsom.XSRestrictionSimpleType;
import com.sun.xml.xsom.XSSchema;
import com.sun.xml.xsom.XSSchemaSet;
import com.sun.xml.xsom.XSSimpleType;
import com.sun.xml.xsom.XSTerm;
import com.sun.xml.xsom.XSType;
import com.sun.xml.xsom.parser.AnnotationContext;
import com.sun.xml.xsom.parser.AnnotationParser;
import com.sun.xml.xsom.parser.AnnotationParserFactory;
import com.sun.xml.xsom.parser.XSOMParser;

public class XSDAnalyzer {

	private ComplexType rootWrapperType = new ComplexType();
	private DOMObject rootWrapperValue = new DOMObject();
	private XSSchema schema;
	private static final Logger log = LogManager.getLogger(XSDAnalyzer.class);

	private class AnnotationFactory implements AnnotationParserFactory {
		@Override
		public AnnotationParser create() {
			return new XsdAnnotationParser();
		}
	}

	private class XsdAnnotationParser extends AnnotationParser {
		private StringBuilder documentation = new StringBuilder();

		@Override
		public ContentHandler getContentHandler(AnnotationContext context, String parentElementName, ErrorHandler handler, EntityResolver resolver) {
			return new ContentHandler() {
				private boolean parsingDocumentation = false;

				@Override
				public void characters(char[] ch, int start, int length) throws SAXException {
					if (parsingDocumentation) {
						documentation.append(ch, start, length);
					}
				}

				@Override
				public void endElement(String uri, String localName, String name) throws SAXException {
					if (localName.equals("appinfo")) {
						parsingDocumentation = false;
					}
				}

				@Override
				public void startElement(String uri, String localName, String name, Attributes atts) throws SAXException {
					if (localName.equals("appinfo")) {
						parsingDocumentation = true;
					}
				}

				@Override
				public void endDocument() throws SAXException {
				}

				@Override
				public void endPrefixMapping(String prefix) throws SAXException {
				}

				@Override
				public void ignorableWhitespace(char[] ch, int start, int length) throws SAXException {
				}

				@Override
				public void processingInstruction(String target, String data) throws SAXException {
				}

				@Override
				public void setDocumentLocator(Locator locator) {
				}

				@Override
				public void skippedEntity(String name) throws SAXException {
				}

				@Override
				public void startDocument() throws SAXException {
				}

				@Override
				public void startPrefixMapping(String prefix, String uri) throws SAXException {
				}
			};
		}

		@Override
		public Object getResult(Object existing) {
			return documentation.toString().trim();
		}
	}

	public class SimpleTypeRestriction {
		private String name;
		private List<String> enumeration = null;
		private Integer maxValue = null;
		private Integer minValue = null;
		private Integer length = null;
		private Integer maxLength = null;
		private Integer minLength = null;
		private String pattern = null;
		private Integer totalDigits = null;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public List<String> getEnumeration() {
			return enumeration;
		}

		public void setEnumeration(List<String> enumeration) {
			this.enumeration = enumeration;
		}

		public Integer getMaxValue() {
			return maxValue != null ? maxValue : 99999;
		}

		public void setMaxValue(Integer maxValue) {
			this.maxValue = maxValue;
		}

		public Integer getMinValue() {
			return minValue != null ? minValue : -99999;
		}

		public void setMinValue(Integer minValue) {
			this.minValue = minValue;
		}

		public Integer getLength() {
			return length;
		}

		public void setLength(Integer length) {
			this.length = length;
		}

		public Integer getMaxLength() {
			return maxLength;
		}

		public void setMaxLength(Integer maxLength) {
			this.maxLength = maxLength;
		}

		public Integer getMinLength() {
			return minLength;
		}

		public void setMinLength(Integer minLength) {
			this.minLength = minLength;
		}

		public String getPattern() {
			return pattern;
		}

		public void setPattern(String pattern) {
			this.pattern = pattern;
		}

		public Integer getTotalDigits() {
			return totalDigits;
		}

		public void setTotalDigits(Integer totalDigits) {
			this.totalDigits = totalDigits;
		}
	}

	public class SimpleType {
		protected String name;
		protected Object value;
		protected boolean required;
		protected SimpleTypeRestriction type;
		protected String defaultValue;
		protected String annotation = "";
		protected boolean visible = true;

		public String getDisplayName() {
			return (name != null && name.length() >= 2) ? name.substring(0, 1).toUpperCase() + name.substring(1) : name;
		}

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public Object getValue() {
			return value == null ? defaultValue : value;
		}

		public void setValue(Object value) {
			this.value = value;
		}

		public boolean isRequired() {
			return required;
		}

		public SimpleTypeRestriction getType() {
			return type;
		}

		public void setType(SimpleTypeRestriction type) {
			this.type = type;
		}

		public boolean isString() {
			return !isInteger() && !isEnum() && !isBoolean() && !isFloat();
		}

		public boolean isInteger() {
			return ("integer".equals(type.name) || "nonPositiveInteger".equals(type.name) || "negativeInteger".equals(type.name)
					|| "nonNegativeInteger".equals(type.name) || "positiveInteger".equals(type.name));
		}

		public boolean isFloat() {
			return ("float".equals(type.name) || "double".equals(type.name) || "decimal".equals(type.name));
		}

		public boolean isEnum() {
			return type.enumeration != null;
		}

		public boolean isBoolean() {
			return "boolean".equals(type.name) && (value == null || value.toString().equalsIgnoreCase("true") || value.toString().equalsIgnoreCase("false"));
		}

		public List<String> getEnumeration() {
			List<String> result = new ArrayList<String>(); // a copy: the type's values are shared by all its elements
			if (type.getEnumeration() != null) {
				result.addAll(type.getEnumeration());
			}
			if (value != null && !value.toString().isEmpty() && !result.contains(value)) {
				result.add(value.toString());
			}
			return result;
		}

		public String getAnnotation() {
			return annotation;
		}

		public String getTypeName() {
			return type.getName();
		}

		public String getDefaultValue() {
			return defaultValue;
		}

		public boolean isOptional() {
			return !isRequired();
		}
	}

	public class Attribute extends SimpleType implements Comparable<Attribute> {
		protected DOMObject owner;
		protected Integer position = 0;

		@Override
		public Attribute clone() {
			Attribute result = new Attribute();
			result.name = name;
			result.required = required;
			result.defaultValue = defaultValue;
			result.type = type;
			result.owner = owner;
			result.annotation = annotation;
			return result;
		}

		public DOMObject getOwner() {
			return owner;
		}

		@Override
		public int compareTo(Attribute o) {
			if (o != null) {
				return this.position.compareTo(o.position);
			}
			return -1;
		}
	}

	public class ComplexType implements Comparable<ComplexType> {
		protected String name = "";
		protected String typeName;
		protected int minOccurs = 0;
		protected int maxOccurs = Integer.MAX_VALUE;
		protected Map<String, ComplexType> children = new LinkedHashMap<String, ComplexType>();
		protected List<Attribute> attributes = new ArrayList<Attribute>();
		protected Compositor compositor = Compositor.ALL;
		protected SimpleTypeRestriction type;
		protected String annotation = "";
		protected boolean hasCustomHandle = false;
		protected List<ChoiceGroup> choiceGroups = new ArrayList<ChoiceGroup>();
		protected Integer position = 0;
		protected String targetNamespace;
		private XSType schemaType;

		public boolean isRequired() {
			return minOccurs > 0;
		}

		public boolean isSequence() {
			return compositor.equals(Compositor.SEQUENCE);// && children.size() == 1;
		}

		public boolean isChoice() {
			return compositor.equals(Compositor.CHOICE);
		}

		public boolean isAll() {
			return children.size() >= 0 && compositor.equals(Compositor.ALL);
		}

		public boolean hasChildren() {
			return children.size() > 0;
		}

		public List<Attribute> getAttributes() {
			return attributes;
		}

		public String getName() {
			return name;
		}

		public String getDisplayName() {
			if (name != null) {
				String displayName = name.replace("_", " ");
				// convert to upper case after spaces
				String[] tokens = displayName.split(" ");
				StringBuffer buffer = new StringBuffer();
				for (String t : tokens) {
					if (t.length() >= 2) {
						buffer.append(t.substring(0, 1).toUpperCase());
						buffer.append(t.substring(1));
						buffer.append(" ");
					} else {
						buffer.append(t + " ");
					}
				}
				return buffer.toString().trim();
			}
			return name;
		}

		public boolean isOptionalSingle() {
			return minOccurs == 0 && maxOccurs == 1;
		}

		public SimpleTypeRestriction getType() {
			return type;
		}

		public int getMinOccurs() {
			return minOccurs;
		}

		public int getMaxOccurs() {
			return maxOccurs;
		}

		public String getAnnotation() {
			return annotation;
		}

		public boolean hasCustomHandle() {
			return hasCustomHandle;
		}

		public Map<String, ComplexType> getChildren() {
			return children;
		}

		public boolean isValueHolder() {
			return type != null;
		}

		public SimpleType asSimpleField() {
			if (isValueHolder()) {
				SimpleType f = new SimpleType();
				f.name = "";
				f.type = type;
				f.required = isRequired();
				return f;
			}
			return null;
		}

		public String getTypeName() {
			return typeName;
		}

		@Override
		public int compareTo(ComplexType o) {
			if (o != null) {
				return this.position.compareTo(o.position);
			}
			return -1;
		}
	}

	public class ChoiceGroup {
		@SuppressWarnings("unused")
		private int minOccours = 0;
		private int maxOccours = 1;
		private List<List<ComplexType>> types = new ArrayList<List<ComplexType>>();
	}

	public class DOMObjectEditComponent {

		protected List<DOMObject> items;
		private Integer maxItems;
		@SuppressWarnings("unused")
		private Integer minItems;

		private ComplexType type;
		private DOMObject owner;

		public DOMObjectEditComponent(List<DOMObject> items, Integer minItems, Integer maxItems, ComplexType type, DOMObject owner) {
			if (maxItems == -1) {
				maxItems = Integer.MAX_VALUE;
			}
			this.items = items;
			this.maxItems = maxItems;
			this.minItems = minItems;
			this.type = type;
			this.owner = owner;
		}

		public DOMObject create() {
			DOMObject item = createNewItem();
			items.add(item);
			return item;
		}

		public void delete(DOMObject item) {
			items.remove(item);
		}

		protected DOMObject createNewItem() {
			DOMObject newItem = new DOMObject();
			newItem.setType(type);
			newItem.enabled = true;
			if (newItem.isBoolean()) {
				newItem.setValue(Boolean.TRUE);
			}
			initFields(newItem);
			return newItem;
		}

		protected boolean checkChoiceGroups() {
			for (ChoiceGroup cg : owner.type.choiceGroups) {
				int occurrences = 0;
				boolean typeContained = false;
				for (List<ComplexType> fl : cg.types) {
					if (fl.contains(type)) {
						typeContained = true;
						break;
					}
				}
				if (typeContained) {
					for (List<ComplexType> fl : cg.types) {
						for (ComplexType t : fl) {
							if (!fl.contains(type) && !owner.getChildrenOfType(t.name).isEmpty()) {
								occurrences += 1;
								break;
							}
						}
					}
					if (cg.maxOccours > 0 && occurrences >= cg.maxOccours) {
						return false;
					}
				}
			}
			return true;
		}

		public boolean canCreateNewItem() {
			return !type.hasCustomHandle && (maxItems == null || maxItems > items.size()) && checkChoiceGroups();
		}

	}

	public class DOMObject {
		protected ComplexType type;
		protected List<DOMObject> children = new ArrayList<DOMObject>();
		protected Map<String, Attribute> attributes = new LinkedHashMap<String, Attribute>();
		protected Boolean holdsConstantInput;
		protected String input;
		protected Object value;
		protected boolean enabled;
		protected DOMObject compactedValue;
		private Map<String, DOMObjectEditComponent> editorLookup = new LinkedHashMap<String, DOMObjectEditComponent>();

		public ComplexType getType() {
			return type;
		}

		public void setType(ComplexType type) {
			this.type = type;
		}

		public List<DOMObject> getChildren() {
			return children;
		}

		public Map<String, Attribute> getAttributes() {
			return attributes;
		}

		public List<Attribute> getAttributeList() {
			List<Attribute> result = new ArrayList<Attribute>();
			result.addAll(getAttributes().values());
			return result;
		}

		public DOMObjectEditComponent getEditComponent(ComplexType type) {
			if (type != null) {
				DOMObjectEditComponent editor = editorLookup.get(type.getName());
				if (editor == null) {
					List<DOMObject> toEdit = getChildrenOfType(type.getName());
					editor = new DOMObjectEditComponent(toEdit, type.minOccurs, type.maxOccurs, type, this);
					editorLookup.put(type.getName(), editor);
				}
				return editor;
			}
			return null;
		}

		public String getDisplayName() {
			return type.getDisplayName();
		}

		public String getName() {
			return type.name;
		}

		public List<ComplexType> getChildTypes() {
			List<ComplexType> result = new ArrayList<ComplexType>();
			for (ComplexType ct : type.children.values()) {
				result.add(ct);
			}
			Collections.sort(result);
			return result;
		}

		public List<DOMObject> getChildrenOfTypes() {
			List<DOMObject> result = new ArrayList<DOMObject>();
			for (DOMObject v : getChildren()) {
				if (type.children.containsKey(v.getName())) {
					result.add(v);
				}
			}
			return result;
		}

		public List<ComplexType> getChildTypesInverseOrder() {
			List<ComplexType> result = new ArrayList<ComplexType>();
			result.addAll(getChildTypes());
			Collections.reverse(result);
			return result;
		}

		public List<DOMObject> getChildrenOfType(String typeName) {
			List<DOMObject> result = new ArrayList<DOMObject>();
			for (DOMObject c : children) {
				if (c.type.name.equals(typeName)) {
					result.add(c);
				}
			}
			return result;
		}

		public DOMObject getChildOfType(String typeName) {
			List<DOMObject> list = getChildrenOfType(typeName);
			return list.isEmpty() ? null : list.get(0);
		}

		public Object getValue() {
			return value;
		}

		public void setValue(Object value) {
			this.value = value;
		}

		public boolean isEnabled() {
			return enabled || type.isRequired();
		}

		public void setEnabled(boolean enabled) {
			this.enabled = enabled;
			if (!type.isRequired() && enabled) {
				initFields(this);
			}
		}

		public boolean isValueHolder() {
			return type.type != null;
		}

		private SimpleType asSimpleField() {
			SimpleType f = new SimpleType() {
				@Override
				public void setValue(Object innerValue) {
					DOMObject.this.setValue(innerValue);
				}

				@Override
				public Object getValue() {
					return DOMObject.this.getValue();
				}
			};
			f.name = type.name;
			f.type = type.type;
			f.required = type.compositor.equals(Compositor.ALL) && type.isRequired();
			f.annotation = type.annotation;
			return f;
		}

		public List<DOMObject> getSortedChildren() {
			// order children by type occurrance
			List<DOMObject> orderedList = new ArrayList<DOMObject>();
			for (ComplexType type : getChildTypes()) {
				List<DOMObject> typeList = getChildrenOfType(type.getName());
				orderedList.addAll(typeList);
			}
			return orderedList;
		}

		public void init() {
			for (Attribute f : getAttributes().values()) {
				f.owner = this;
			}
			List<DOMObject> orderedList = getSortedChildren();
			children.removeAll(orderedList);
			children.addAll(orderedList); // types with custom handle are now in front followed by ordered Generic-UI managed children
		}

		public boolean isRequired() {
			return getType().isRequired();
		}

		public boolean isString() {
			return (isValueHolder() ? asSimpleField().isString() : false);
		}

		public boolean isInteger() {
			return (isValueHolder() ? asSimpleField().isInteger() : false);
		}

		public boolean isFloat() {
			return (isValueHolder() ? asSimpleField().isFloat() : false);
		}

		public boolean isEnum() {
			return (isValueHolder() ? asSimpleField().isEnum() : false);
		}

		public boolean isBoolean() {
			return (isValueHolder() ? asSimpleField().isBoolean() : false);
		}

		public String getAnnotation() {
			return getType().getAnnotation();
		}

		public String getTypeName() {
			return type.getName();
		}

	}

	public XSDAnalyzer(InputSource xsdDocument) throws Exception {
		XSOMParser parser = new XSOMParser(XMLUtil.getSAXFactory());
		parser.setAnnotationParser(new AnnotationFactory());
		parser.parse(xsdDocument);
		XSSchemaSet set = parser.getResult();
		if (set == null) {
			throw new Exception("Unknown parsing error.");
		}
		schema = set.getSchema(set.getSchemaSize() - 1);
		rootWrapperType.name = "_ROOT_";
		rootWrapperType.minOccurs = 1;
		rootWrapperType.maxOccurs = 1;
		rootWrapperType.compositor = Compositor.ALL;
		rootWrapperValue.setType(rootWrapperType);
		for (XSElementDecl rootElement : schema.getElementDecls().values()) {
			XSParticle p = rootElement.getType().isComplexType() ? rootElement.getType().asComplexType().getContentType().asParticle() : null;
			parseComplex(p, rootElement.getType(), rootElement, Compositor.ALL, rootWrapperType);
		}
	}

	/** Schemas may have limits beyond an int, or with decimals. */
	private static int intValue(XSFacet facet) {
		BigDecimal value = new BigDecimal(facet.getValue().value.trim());
		return value.max(BigDecimal.valueOf(Integer.MIN_VALUE + 1L)).min(BigDecimal.valueOf(Integer.MAX_VALUE - 1L)).intValue();
	}

	private SimpleTypeRestriction getRestriction(XSSimpleType xsSimpleType) {
		SimpleTypeRestriction t = new SimpleTypeRestriction();
		t.name = xsSimpleType.getName();
		XSRestrictionSimpleType restriction = xsSimpleType.asRestriction();
		if (restriction != null) {
			List<String> enumeration = new ArrayList<String>();
			Iterator<? extends XSFacet> i = restriction.getDeclaredFacets().iterator();
			while (i.hasNext()) {
				XSFacet facet = i.next();
				if (facet.getName().equals(XSFacet.FACET_ENUMERATION)) {
					enumeration.add(facet.getValue().value);
				}
				if (facet.getName().equals(XSFacet.FACET_MAXINCLUSIVE)) {
					t.maxValue = intValue(facet);
				}
				if (facet.getName().equals(XSFacet.FACET_MININCLUSIVE)) {
					t.minValue = intValue(facet);
				}
				if (facet.getName().equals(XSFacet.FACET_MAXEXCLUSIVE)) {
					t.maxValue = intValue(facet) - 1;
				}
				if (facet.getName().equals(XSFacet.FACET_MINEXCLUSIVE)) {
					t.minValue = intValue(facet) + 1;
				}
				if (facet.getName().equals(XSFacet.FACET_LENGTH)) {
					t.length = intValue(facet);
				}
				if (facet.getName().equals(XSFacet.FACET_MAXLENGTH)) {
					t.maxLength = intValue(facet);
				}
				if (facet.getName().equals(XSFacet.FACET_MINLENGTH)) {
					t.minLength = intValue(facet);
				}
				if (facet.getName().equals(XSFacet.FACET_PATTERN)) {
					t.pattern = facet.getValue().value;
				}
				if (facet.getName().equals(XSFacet.FACET_TOTALDIGITS)) {
					t.totalDigits = intValue(facet);
				}
			}
			if (enumeration.size() > 0) {
				t.enumeration = enumeration;
			}
		}
		return t;
	}

	private List<Attribute> getAttributes(XSComplexType xsComplexType) {
		List<Attribute> attributes = new ArrayList<Attribute>();
		if (xsComplexType != null) {
			Collection<? extends XSAttributeUse> c = xsComplexType.getAttributeUses();
			Iterator<? extends XSAttributeUse> i = c.iterator();
			while (i.hasNext()) {
				XSAttributeUse a = i.next();
				XSAttributeDecl attributeDecl = a.getDecl();
				SimpleTypeRestriction r = getRestriction(attributeDecl.getType());
				Attribute af = new Attribute();
				af.name = attributeDecl.getName();
				af.type = r;
				af.defaultValue = attributeDecl.getDefaultValue() != null ? attributeDecl.getDefaultValue().value : null;
				af.required = a.isRequired();
				af.position = a.getLocator().getLineNumber();
				if (attributeDecl.getAnnotation() != null) {
					af.annotation = attributeDecl.getAnnotation().getAnnotation().toString();
				}
				attributes.add(af);
			}
		}
		Collections.sort(attributes);
		return attributes;
	}

	/** A type without a name (written inside its element) is the same only where it is the same declaration. */
	private ComplexType findAnonymousType(ComplexType root, XSType type, Set<ComplexType> visited) {
		if (visited.add(root)) {
			for (ComplexType c : root.children.values()) {
				ComplexType found = type.equals(c.schemaType) ? c : findAnonymousType(c, type, visited);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private ComplexType findType(ComplexType root, String name, String typeName, Set<ComplexType> visited, LinkedList<ComplexType> path,
			List<List<ComplexType>> pathExcluded) {
		if (!visited.contains(root)) {
			visited.add(root);
			for (ComplexType c : root.children.values()) {
				if (c.name.equals(name) && typeName != null && typeName.equals(c.typeName) && !pathExcluded.contains(path)) {
					return c;
				}
				path.add(c);
				ComplexType f = findType(c, name, typeName, visited, path, pathExcluded);
				if (f != null) {
					return f;
				}
				path.removeLast();
			}
		}
		return null;
	}

	private List<List<ComplexType>> getAllPaths(String name, String typeName) {
		List<List<ComplexType>> result = new ArrayList<List<ComplexType>>();
		ComplexType type = rootWrapperType;
		while (type != null) {
			LinkedList<ComplexType> fieldPath = new LinkedList<ComplexType>();
			type = findType(rootWrapperType, name, typeName, new HashSet<ComplexType>(), fieldPath, result);
			if (type != null) {
				result.add(fieldPath);
			}
		}
		return result;
	}

	private String getPathString(List<ComplexType> path) {
		StringBuffer result = new StringBuffer();
		for (ComplexType f : path) {
			result.append("/" + f.getName());
		}
		return result.toString();
	}

	private ComplexType parseComplex(XSParticle tp, XSType type, XSElementDecl element, Compositor compositor, ComplexType parent) {
		String name = element.getName();
		ComplexType existing = type.getName() == null ? findAnonymousType(rootWrapperType, type, new HashSet<ComplexType>())
				: findType(rootWrapperType, name, type.getName(), new HashSet<ComplexType>(), new LinkedList<ComplexType>(), new ArrayList<List<ComplexType>>());
		ComplexType cf = new ComplexType();
		cf.typeName = type.getName();
		cf.schemaType = type;
		cf.name = name;
		cf.minOccurs = tp != null ? tp.getMinOccurs().intValue() : 0;
		cf.maxOccurs = tp != null ? tp.getMaxOccurs().intValue() : 1;
		cf.compositor = compositor;
		cf.position = element.getLocator().getLineNumber();
		cf.targetNamespace = element.getTargetNamespace();
		if (element.getAnnotation() != null) {
			cf.annotation = element.getAnnotation().getAnnotation().toString();
		}
		parent.children.put(cf.name, cf);
		if (existing == null) {
			if (type.isSimpleType()) {
				cf.type = getRestriction(type.asSimpleType());
			}
			if (type.isComplexType()) {
				if (type.asComplexType().getContentType().asSimpleType() != null) {
					cf.type = getRestriction(type.asComplexType().getContentType().asSimpleType());
				}
				cf.attributes = getAttributes(type.asComplexType());
				XSParticle particle = type.asComplexType().getContentType().asParticle();
				parseParticle(particle, 1, cf);
			}
			return cf;
		} else {
			cf.choiceGroups = existing.choiceGroups;
			cf.attributes = existing.attributes;
			cf.children = existing.children;
			cf.type = existing.type;
			return cf;
		}
	}

	private List<ComplexType> parseParticle(XSParticle particle, int level, ComplexType parent) {
		List<ComplexType> result = new ArrayList<ComplexType>();
		if (particle != null) {
			XSTerm term = particle.getTerm();
			if (term.isModelGroup() || term.isModelGroupDecl()) {
				XSModelGroup xsModelGroup = term.isModelGroup() ? term.asModelGroup() : term.asModelGroupDecl().getModelGroup();
				XSParticle[] particles = xsModelGroup.getChildren();
				ChoiceGroup choiceGroup = new ChoiceGroup();
				choiceGroup.minOccours = particle.getMinOccurs().intValue();
				choiceGroup.maxOccours = particle.getMaxOccurs().intValue();
				for (XSParticle p : particles) {
					XSTerm pterm = p.getTerm();
					if (pterm.isElementDecl()) { // xs:element inside complex type
						XSElementDecl e = pterm.asElementDecl();
						XSType elementType = pterm.asElementDecl().getType();
						ComplexType f = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, e,
								xsModelGroup.getCompositor(), parent);
						if (f != null) {
							result.add(f);
						}
					} else {
						List<ComplexType> nextResult = parseParticle(p, level, parent);
						result.addAll(nextResult);
						if (xsModelGroup.getCompositor().equals(Compositor.CHOICE)) {
							choiceGroup.types.add(nextResult);
						}
					}
				}
				if (!choiceGroup.types.isEmpty()) {
					parent.choiceGroups.add(choiceGroup);
				}
			}
		}
		return result;
	}

	public void parseRoot(XSType rootType) {
		if (rootType.isComplexType()) {
			XSParticle particle = rootType.asComplexType().getContentType().asParticle();
			parseParticle(particle, 0, rootWrapperType);
		}
	}

	public XSSchema getSchema() {
		return schema;
	}

	public ComplexType getRootComplexField() {
		return rootWrapperType;
	}

	public DOMObject getRootComplexFieldValue() {
		return rootWrapperValue;
	}

	public void applyComplexValues(DOMObject v, Element e) {
		v.enabled = true;
		if (v.getType().getAttributes() != null) {
			for (Attribute f : v.getType().attributes) {
				Attribute vf = f.clone();
				vf.setValue(e.getAttributeValue(f.name));
				v.attributes.put(f.name, vf);
			}
		}
		v.value = e.getTextTrim();
		for (Element c : e.getChildren()) {
			DOMObject child = new DOMObject();
			ComplexType type = v.getType().children.get(c.getName());
			if (type != null) {
				child.setType(type);
				v.children.add(child);
				applyComplexValues(child, c);
			}
		}
		v.init();
	}

	public String applyValues(Element root) {
		StringBuffer buffer = new StringBuffer();
		for (Element e : root.getChildren()) {
			if (rootWrapperType.children.keySet().contains(e.getName())) {
				DOMObject value = new DOMObject();
				value.setType(rootWrapperType.children.get(e.getName()));
				rootWrapperValue.getChildren().add(value);
				applyComplexValues(value, e);
			}
			XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true));
			buffer.append(outputter.outputString(e) + "\n");
		}
		return buffer.toString();
	}

	private void initFields(DOMObject v) {
		if (v.getType().getAttributes() != null) {
			for (Attribute f : v.getType().attributes) {
				if (!v.attributes.containsKey(f.name)) {
					v.attributes.put(f.name, f.clone());
				}
			}
		}
		for (ComplexType t : v.getType().children.values()) {
			if (t.isRequired()) {
				DOMObject cv = checkComplexValueByType(v.children, t, v);
				if (cv != null) {
					cv.enabled = true;
				}
			}
		}
		v.init();
	}

	private DOMObject checkComplexValueByType(List<DOMObject> list, ComplexType type, DOMObject parent) {
		for (DOMObject v : list) {
			if (v.type.equals(type)) {
				return v;
			}
		}
		// create if not found
		DOMObject v = null;
		// use editor component, which in turn invokes initComplexFields for children
		if (parent.getEditComponent(type).canCreateNewItem()) {
			v = parent.getEditComponent(type).create();
			v.setType(type);
			list.add(v);
			v.enabled = type.isRequired();
		}
		return v;
	}

	public void initFields() {
		for (String key : rootWrapperType.children.keySet()) {
			ComplexType f = rootWrapperType.children.get(key);
			if (f.isRequired()) { // create required fields
				DOMObject v = checkComplexValueByType(rootWrapperValue.children, f, rootWrapperValue);
				if (v != null && v.isEnabled()) {
					initFields(v);
				}
			}
		}
	}

	protected org.w3c.dom.Element generateXML(DOMObject value, Document document) {
		org.w3c.dom.Element element = value.getType().targetNamespace.isEmpty() ? document.createElement(value.getName())
				: document.createElementNS(value.getType().targetNamespace, value.getName());
		if (value.isValueHolder() && value.getValue() != null) {
			element.setTextContent(value.getValue().toString());
		}
		for (XSDAnalyzer.Attribute af : value.getType().getAttributes()) {
			Object attrValue = value.getAttributes().get(af.getName()).getValue();
			if (attrValue != null && !attrValue.toString().isEmpty()) {
				element.setAttribute(af.getName(), attrValue.toString());
			}
		}
		for (XSDAnalyzer.DOMObject v : value.getChildren()) {
			if (v.isEnabled()) {
				element.appendChild(generateXML(v, document));
			}
		}
		return element;
	}

	public Document generateDocument() throws ComponentRuntimeException {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			DocumentBuilder builder = factory.newDocumentBuilder();
			Document document = builder.newDocument();
			for (XSDAnalyzer.DOMObject v : getRootComplexFieldValue().getChildren()) {
				if (v.isEnabled()) {
					document.appendChild(generateXML(v, document));
				}
			}
			return document;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public Map<ComplexType, List<SimpleType>> getMetadata(ComplexType field, Map<ComplexType, List<SimpleType>> map) {
		if (!map.containsKey(field)) {
			List<SimpleType> list = new ArrayList<SimpleType>();
			map.put(field, list);
			for (Attribute a : field.getAttributes()) {
				list.add(a);
			}
			if (field.isValueHolder()) {
				list.add(field.asSimpleField());
			}
			for (ComplexType c : field.getChildren().values()) {
				getMetadata(c, map);
			}
		}
		return map;
	}

	public Map<ComplexType, List<SimpleType>> getMetadata() {
		return getMetadata(rootWrapperType, new LinkedHashMap<ComplexType, List<SimpleType>>());
	}

	private String toXPath(List<ComplexType> path) {
		StringBuffer buffer = new StringBuffer();
		for (ComplexType t : path) {
			buffer.append("/" + t.getName());
		}
		return buffer.toString();
	}

	public List<DOMSearch> buildFieldSearch(Row row, List<XSDColumnConfiguration> configs, String root) throws ComponentRuntimeException {
		List<DOMSearch> fields = new ArrayList<DOMSearch>();
		for (XSDColumnConfiguration c : configs) {
			ComplexType type = null;
			String attribute = c.getAttribute(); // the configuration stays as it is: the load may run again
			LinkedList<ComplexType> fieldPath = new LinkedList<ComplexType>();
			if (c.getXpath() == null) { // build from type / name
				List<List<ComplexType>> allPaths = getAllPaths(c.getName(), c.getType());
				List<List<ComplexType>> matchPaths = new ArrayList<List<ComplexType>>();
				if (root != null) {
					for (List<ComplexType> path : allPaths) {
						if ((toXPath(path) + "/").startsWith(root.endsWith("/") ? root : root + "/")) {
							matchPaths.add(path);
						}
					}
				} else {
					matchPaths.addAll(allPaths);
				}
				if (matchPaths.size() > 1) {
					StringBuffer message = new StringBuffer("Column specification is ambigous and may be resolved to ");
					for (List<ComplexType> path : allPaths) {
						message.append(getPathString(path) + "/" + c.getName());
						if (allPaths.indexOf(path) < allPaths.size() - 1) {
							message.append(" or ");
						}
					}
					message.append(". First path is used. Consider using an absolute xpath expression for disambiguation.");
					log.warn(message);
				}
				if (matchPaths.isEmpty()) {
					throw new ComponentRuntimeException(
							"Cannot find schema type " + c.getType() + " used by element " + c.getName() + (root != null ? " below " + root + "." : "."));
				}
				// the first path below the root, not the first of the whole schema
				fieldPath = new LinkedList<ComplexType>(matchPaths.get(0));
				type = (fieldPath.isEmpty() ? rootWrapperType : fieldPath.getLast()).children.get(c.getName());
			} else { // build from absolute simplified xpath
				// add root for absolute path
				String xpath = root != null ? XMLUtil.joinPath(root, c.getXpath()) : c.getXpath();
				// remove attribute if exists
				int apos = xpath.lastIndexOf("@");
				if (apos > 0) {
					attribute = xpath.substring(apos + 1);
					xpath = xpath.substring(0, apos - 1);
				}
				// parse xpath
				String[] pathElements = xpath.split("/");
				ComplexType parent = rootWrapperType;
				for (String pathElement : pathElements) {
					if (!pathElement.isEmpty()) {
						ComplexType child = parent.getChildren().get(pathElement);
						if (child != null) {
							fieldPath.add(child);
							parent = child;
						} else {
							throw new ComponentRuntimeException("Path element " + pathElement + " is not valid with respect to xsd in xpath expression " + xpath);
						}
					}
				}
				if (fieldPath.size() == 0) {
					throw new ComponentRuntimeException("Xpath expression must not be empty!");
				}
				type = fieldPath.removeLast();
			}

			DOMSearch fs = new DOMSearch();
			fs.path = fieldPath;
			fs.field = type;
			fs.attribute = attribute;
			fs.isContantInput = c.isConstantInput();
			fs.generateAlways = c.isAlwaysGenerate();
			fs.config = c;
			fs.rootDepth = root == null ? 0 : (int) Arrays.stream(root.split("/")).filter(e -> !e.isEmpty()).count();
			if (!c.isConstantInput()) {
				fs.column = row.getColumn(c.getInput());
			} else {
				fs.constantValue = c.getInput();
			}
			if (fs.column == null && !c.isConstantInput()) {
				throw new ComponentRuntimeException("Column " + c.getInput() + " cannot be found in source data.");
			}
			fields.add(fs);
		}
		Collections.sort(fields, new DOMSearchComparator());
		return fields;
	}

	public void buildFromRow(Row row, List<DOMSearch> fields) throws ComponentRuntimeException {
		Set<DOMObject> ofRow = new HashSet<>(); // the elements below the root this row has made
		for (DOMSearch fs : fields) {
			if (fs.config.isSkipped(fs.getValue())) {
				continue;
			}
			DOMObject cv = rootWrapperValue;
			List<DOMObject> hierarchy = new ArrayList<DOMObject>();
			for (ComplexType f : fs.path) {
				hierarchy.add(cv);
				boolean top = fs.generateAlways && hierarchy.size() - 1 == fs.rootDepth;
				List<DOMObject> children = top ? cv.getChildrenOfType(f.getName()).stream().filter(ofRow::contains).toList() : cv.getChildrenOfType(f.getName());
				DOMObject child = children.isEmpty() ? null : children.get(children.size() - 1);
				if (child == null && cv.getEditComponent(f).canCreateNewItem()) {
					child = cv.getEditComponent(f).create();
					cv.children.add(child);
					if (top) {
						ofRow.add(child);
					}
				}
				cv = child;
				if (child == null) {
					throw new ComponentRuntimeException("Cannot create element " + f.getName() + " of type " + f.getTypeName() + ".");
				}
			}
			boolean top = fs.generateAlways && hierarchy.size() == fs.rootDepth;
			List<DOMObject> children = top ? cv.getChildrenOfType(fs.field.getName()).stream().filter(ofRow::contains).toList() : cv.getChildrenOfType(fs.field.getName());
			DOMObject target = null;
			for (int i = children.size() - 1; i >= 0; i--) {
				DOMObject child = children.get(i);
				if (fs.attribute != null) {
					Attribute af = child.getAttributes().get(fs.attribute);
					if (af == null) {
						throw new ComponentRuntimeException(
								"Attribute " + fs.attribute + " is not present in element " + child.getName() + " of type " + child.getTypeName() + ".");
					}
					if (af.getValue() == null || af.getValue().toString().isEmpty() || (af.getValue().equals(fs.getValue()))) {
						target = child;
						break;
					}
				} else {
					if (child.getValue() == null || child.getValue().toString().isEmpty() || (child.getValue().equals(fs.getValue()))) {
						target = child;
						break;
					}
				}
			}
			if (target == null) {
				if (cv.getEditComponent(fs.field).canCreateNewItem()) {
					target = cv.getEditComponent(fs.field).create();
					cv.children.add(target);
					if (top) {
						ofRow.add(target);
					}
				} else { // we cannot create a new item here, go up the hierarchy
					int pos = hierarchy.size();
					int start = pos;
					for (int i = pos - 1; i >= 0; i--) {
						DOMObject parent = hierarchy.get(i);
						if (parent.getEditComponent(fs.path.get(i)).canCreateNewItem()) {
							start = i;
							break;
						}
					}
					DOMObject parent = hierarchy.get(start);
					for (int i = start; i < pos; i++) { // create a new children as deep in the hierarchy is possible
						List<DOMObject> existingChildren = (start == i ? new ArrayList<DOMObject>() : parent.getChildrenOfType(fs.path.get(i).getName()));
						if (existingChildren.isEmpty()) {
							DOMObject child = parent.getEditComponent(fs.path.get(i)).create();
							parent.children.add(child);
							parent = child;
							target = child;
						} else { // we created the ancestor. reuse existing autocreated child
							parent = existingChildren.get(0);
							target = parent;
						}
					}
				}
			}
			if (target != null) {
				if (fs.attribute != null) {
					Attribute af = target.getAttributes().get(fs.attribute);
					if (af != null) {
						af.setValue(fs.getValue());
					} else {
						throw new ComponentRuntimeException(
								"Attribute " + fs.attribute + " is not present in element " + target.getName() + " of type " + target.getTypeName() + ".");
					}
				} else {
					target.setValue(fs.getValue());
				}
			} else {
				throw new ComponentRuntimeException("Cannot create element " + fs.field.getName() + " of type " + fs.field.getTypeName() + ".");
			}
		}
	}

	public class DOMSearch {
		public String attribute;
		public List<ComplexType> path;
		public ComplexType field;
		public IColumn column;
		public boolean isContantInput;
		public String constantValue;
		public boolean generateAlways;
		public XSDColumnConfiguration config;
		public int rootDepth;

		public Object getValue() {
			if (isContantInput) {
				return constantValue;
			}
			return column.getValue();
		}
	}

	private class DOMSearchComparator implements Comparator<DOMSearch> {

		@Override
		public int compare(DOMSearch fs1, DOMSearch fs2) {
			return Integer.valueOf(fs1.path.size()).compareTo(Integer.valueOf(fs2.path.size()));
		}
	}

}

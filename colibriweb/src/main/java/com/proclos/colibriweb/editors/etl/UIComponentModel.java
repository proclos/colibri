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

package com.proclos.colibriweb.editors.etl;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.xml.transform.Result;
import javax.xml.transform.Source;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.TransformerFactoryConfigurationError;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.commons.text.StringEscapeUtils;
import org.jdom2.Text;
import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.primefaces.model.menu.DefaultMenuItem;
import org.primefaces.model.menu.DefaultMenuModel;
import org.primefaces.model.menu.DefaultSubMenu;
import org.primefaces.model.menu.MenuModel;
import org.w3c.dom.Document;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.EntityResolver;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.etl.components.connection.OLAPConnection;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.util.EncryptionUtil;
import com.proclos.etl.core.util.StoredSecrets;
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

/**
 * provide
 * 
 * @author chris
 *
 */
public class UIComponentModel {

	private static final Logger log = LogManager.getLogger(UIComponentModel.class);

	/**
	 * the custom resource resolver to be used to resolved included / referenced xsds (common structures)
	 */

	public class MyResolver implements EntityResolver {

		private Class<?> implementingClass;

		public MyResolver(Class<?> implementingClass) {
			this.implementingClass = implementingClass;
		}

		@Override
		public InputSource resolveEntity(String publicId, String systemId) {
			return new InputSource(implementingClass.getClassLoader().getResourceAsStream(systemId));
		}
	}

	/**
	 * the annotation factory for parser creation to be passed to XSOM
	 * 
	 * @author chris
	 *
	 */
	private class AnnotationFactory implements AnnotationParserFactory {
		@Override
		public AnnotationParser create() {
			return new XsdAnnotationParser();
		}
	}

	/**
	 * the annotation parser to be used by xsom to manufacture annotations
	 * 
	 * @author chris
	 *
	 */
	private class XsdAnnotationParser extends AnnotationParser {

		private final AnnotationHandler annotation = new AnnotationHandler();

		@Override
		public ContentHandler getContentHandler(AnnotationContext context, String parentElementName, ErrorHandler handler, EntityResolver resolver) {
			return new ContentHandler() {
				private boolean parsingDocumentation = false;
				private boolean parsingAppinfo = false;

				@Override
				public void characters(char[] ch, int start, int length) throws SAXException {
					if (parsingDocumentation) {
						annotation.documentation.append(ch, start, length);
					}
					if (parsingAppinfo) {
						annotation.appinfo.append(ch, start, length);
					}
				}

				@Override
				public void endDocument() throws SAXException {
				}

				@Override
				public void endElement(String uri, String localName, String name) throws SAXException {

					if (parsingDocumentation) { // inline docu html
						annotation.documentation.append("</" + localName + ">");
					}
					if (localName.equals("documentation")) {
						parsingDocumentation = false;
					}

					if (localName.equals("appinfo")) {
						parsingAppinfo = false;
					}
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
				public void startElement(String uri, String localName, String name, Attributes atts) throws SAXException {
					if (parsingDocumentation) { // inline docu html
						annotation.documentation.append("<" + localName + ">");
					}
					if (localName.equals("documentation")) {
						parsingDocumentation = true;
					}
					if (localName.equals("appinfo")) {
						parsingAppinfo = true;
					}
				}

				@Override
				public void startPrefixMapping(String prefix, String uri) throws SAXException {
				}
			};
		}

		@Override
		public AnnotationHandler getResult(Object existing) {
			return annotation;
		}
	}

	/**
	 * the representation of an xsd annotation to be returned by xsom
	 * 
	 * @author chris
	 *
	 */
	private class AnnotationHandler {
		private StringBuilder appinfo = new StringBuilder();
		private StringBuilder documentation = new StringBuilder();

		public String getAppinfo() {
			return appinfo.toString();
		}

		public String getDocumenttation() {
			return documentation.toString();
		}
	}

	/**
	 * representation of a supported xsd simple type
	 * 
	 * @author chris
	 *
	 */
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

		private UIComponentController controller;

		public UIComponentController getController() {
			return controller;
		}

		public void setController(UIComponentController controller) {
			this.controller = controller;
		}

		public List<String> getEnumeration() {
			return enumeration;
		}

		public Integer getLength() {
			return length;
		}

		public Integer getMaxLength() {
			return maxLength;
		}

		public Integer getMaxValue() {
			return maxValue != null ? maxValue : 99999;
		}

		public Integer getMinLength() {
			return minLength;
		}

		public Integer getMinValue() {
			return minValue != null ? minValue : -99999;
		}

		public String getName() {
			return name;
		}

		public String getPattern() {
			return pattern;
		}

		public Integer getTotalDigits() {
			return totalDigits;
		}

		public void setEnumeration(List<String> enumeration) {
			this.enumeration = enumeration;
		}

		public void setLength(Integer length) {
			this.length = length;
		}

		public void setMaxLength(Integer maxLength) {
			this.maxLength = maxLength;
		}

		public void setMaxValue(Integer maxValue) {
			this.maxValue = maxValue;
		}

		public void setMinLength(Integer minLength) {
			this.minLength = minLength;
		}

		public void setMinValue(Integer minValue) {
			this.minValue = minValue;
		}

		public void setName(String name) {
			this.name = name;
		}

		public void setPattern(String pattern) {
			this.pattern = pattern;
		}

		public void setTotalDigits(Integer totalDigits) {
			this.totalDigits = totalDigits;
		}
	}

	/**
	 * representation of a choice group
	 * 
	 * @author chris
	 *
	 */
	public class ChoiceGroup {
		@SuppressWarnings("unused")
		private int minOccours = 0;
		private int maxOccours = 1;
		private List<List<ComplexType>> types = new ArrayList<List<ComplexType>>();
	}

	/**
	 * representation of a xsd simple type (typed content)
	 * 
	 * @author chris
	 *
	 */
	public class SimpleType implements IUIFieldTypeInfo, Comparable<SimpleType> {
		protected String name;
		protected boolean required;
		protected SimpleTypeRestriction type;
		protected String defaultValue;
		protected String annotation = "";
		protected String documentation;
		protected Integer position = 0;
		protected boolean hasCustomHandle = false;

		public SimpleTypeRestriction getUIType() {
			return type;
		}

		@Override
		public String getAnnotation() {
			return annotation;
		}

		@Override
		public String getConnectionCategory() {
			if (!isConnectionField()) {
				return ":NONE";
			}
			if (annotation.endsWith(".all")) {
				return ":ALL";
			}
			if (annotation.startsWith("connection.interface;")) {
				return annotation.split(";")[1];
			}
			return ":MODULE";
		}

		@Override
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

		public String getDocumentation() {
			return documentation;
		}

		@Override
		public String getName() {
			return name;
		}

		@Override
		public String getScriptType() {
			if (annotation.startsWith("script.")) {
				String type = annotation.substring(annotation.indexOf(".") + 1);
				if (type.equalsIgnoreCase("xml")) {
					return "text/xml";
				}
				return "text/x-" + annotation.substring(annotation.indexOf(".") + 1);
			}
			// HEURISTIC FALLBACKS
			if ("jobscript".equalsIgnoreCase(name) || "script".equalsIgnoreCase(name)) {
				return "text/x-groovy";
			}
			if ("query".equalsIgnoreCase(name) && hasConnection() && IRelationalConnection.class.isAssignableFrom(getConnectionInterface())) {
				return "text/x-sql";
			}
			return null;
		}

		public boolean isXMLEncoded() {
			return isScript() && "text/xml".equals(getScriptType());
		}

		@Override
		public String getSourceCategory() {
			if (!isSourceField()) {
				return ":NONE";
			}
			if (annotation.endsWith(".all")) {
				return ":ALL";
			}
			if (annotation.endsWith(".local")) {
				return ":LOCAL";
			}
			if (annotation.endsWith(".tree")) {
				return ":TREE";
			}
			if (annotation.endsWith(".table")) {
				return ":TABLE";
			}
			if (annotation.endsWith(".loop")) {
				return ":LOOP";
			}
			return ":MODULE";
		}

		public SimpleTypeRestriction getType() {
			return type;
		}

		@Override
		public String getTypeName() {
			return type.getName();
		}

		@Override
		public boolean isBoolean() {
			return type.name.equals("boolean");
		}

		@Override
		public boolean isConnectionField() {
			return "connection".equals(name) || annotation.startsWith("connection");
		}

		@Override
		public boolean isEnum() {
			return type.enumeration != null;
		}

		@Override
		public boolean isFloat() {
			return (type.name.equals("float") || type.name.equals("double") || type.name.equals("decimal"));
		}

		@Override
		public boolean isInputField() {
			return annotation.startsWith("input");
		}

		@Override
		public boolean isInteger() {
			return (type.name.equals("integer") || type.name.equals("nonPositiveInteger") || type.name.equals("negativeInteger")
					|| type.name.equals("nonNegativeInteger") || type.name.equals("positiveInteger"));
		}

		@Override
		public boolean isMetadataField() {
			return annotation.startsWith("metadata");
		}

		@Override
		public boolean isNormalField() {
			return !isMetadataField() && !isInputField() && !isSourceField() && !isConnectionField() && !isProjectField();
		}

		@Override
		public boolean isProjectField() {
			return annotation.startsWith("project");
		}

		@Override
		public boolean isRequired() {
			return required;
		}

		@Override
		public boolean isScript() {
			return getScriptType() != null;
		}

		@Override
		public boolean isSourceField() {
			return "source".equals(name) || annotation.startsWith("source");
		}

		@Override
		public boolean isFunctionField() {
			return "function".equals(name) || annotation.startsWith("function");
		}

		@Override
		public boolean isString() {
			return !isInteger() && !isEnum() && !isBoolean() && !isFloat();
		}

		@Override
		public boolean isVisible() {
			return !annotation.equals("hidden");
		}

		public void setName(String name) {
			this.name = name;
		}

		public void setType(SimpleTypeRestriction type) {
			this.type = type;
		}

		@Override
		public boolean isFileSelector() {
			return getAnnotation().startsWith("filelist:");
		}

		@Override
		public boolean isFileListening() {
			return false;
		}

		@Override
		public String toString() {
			return getName();
		}

		@Override
		public boolean hasCustomHandle() {
			return hasCustomHandle || isFunctionField();
		}

		@Override
		public int compareTo(SimpleType o) {
			if (o != null) {
				return this.position.compareTo(o.position);
			}
			return -1;
		}

	}

	/**
	 * representation of an xsd complex type (having children and / or attributes)
	 * 
	 * @author chris
	 *
	 */
	public class ComplexType extends SimpleType {
		protected String typeName;
		protected int minOccurs = 0;
		protected int maxOccurs = Integer.MAX_VALUE;
		protected Map<String, ComplexType> children = new LinkedHashMap<String, ComplexType>();
		protected List<ComplexType> attributes = new ArrayList<ComplexType>();
		protected Compositor compositor = Compositor.ALL;
		protected List<ChoiceGroup> choiceGroups = new ArrayList<ChoiceGroup>();

		public List<ComplexType> getAttributes() {
			return attributes;
		}

		public Map<String, ComplexType> getChildren() {
			return children;
		}

		public int getMaxOccurs() {
			return maxOccurs;
		}

		public int getMinOccurs() {
			return minOccurs;
		}

		public boolean hasChildren() {
			return children.size() > 0;
		}

		public boolean isAll() {
			return children.size() >= 0 && compositor.equals(Compositor.ALL);
		}

		public boolean isChoice() {
			return compositor.equals(Compositor.CHOICE);
		}

		public boolean isExpanded() {
			return isRequired() || annotation.equals("expanded");
		}

		public boolean isOptionalSingle() {
			return minOccurs == 0 && maxOccurs == 1;
		}

		@Override
		public boolean isRequired() {
			return super.isRequired() || minOccurs > 0;
		}

		public boolean isSequence() {
			return compositor.equals(Compositor.SEQUENCE);// && children.size() == 1;
		}

	}

	/**
	 * representation of a concrete UI-editor content fragment representable as a valid XML snippet
	 * 
	 * @author chris
	 *
	 */
	public class UIFieldValue extends SelectOneMenuListSelector<String> implements IUIField, IFieldProxy {
		protected ComplexType type;
		protected List<UIFieldValue> children = new ArrayList<UIFieldValue>();
		protected Map<String, UIFieldValue> attributes = new LinkedHashMap<String, UIFieldValue>();
		protected Boolean holdsConstantInput;
		protected String input;
		protected Object value;
		protected boolean enabled;
		private Map<String, IEditComponent<? extends IFieldProxy>> editorLookup = new LinkedHashMap<>();
		private UIFieldValue parent;
		private boolean visible = true;
		private Function<IUIField, Boolean> attributeFilter;
		private MenuModel optionMenu = null;
		private Long id = null;
		/** where the value was read from by applyValues: the element, and for an attribute its name */
		private Element xmlElement;
		private String xmlAttribute;

		public UIFieldValue() {
		};

		public Element getXmlElement() {
			return xmlElement;
		}

		public String getXmlAttribute() {
			return xmlAttribute;
		}

		@Override
		public void resetMenu() {
			optionMenu = null;
		}

		public boolean isAttribute() {
			if (parent != null) {
				return parent.attributes.containsKey(getTypeName());
			}
			return false;
		}

		public SimpleTypeRestriction getUIType() {
			return type.type;
		}

		public void clearEditors() {
			editorLookup.clear();
		}

		public void deleteChild(UIFieldValue toDelete) {
			children.remove(toDelete);
			toDelete.setEnabled(false);
			IEditComponent<? extends IFieldProxy> editor = getEditComponent(toDelete.getType());
			if (editor != null) {
				Integer index = null;
				for (int i = 0; i < editor.getItems().size(); i++) {
					IFieldProxy p = editor.getItems().get(i);
					if (toDelete.equals(p.getField())) {
						index = i;
						break;
					}
				}
				if (index != null) {
					editor.delete(index);
				}
			}
		}

		public void encrypt() {
			if (isEncryptable() && value != null) {
				try {
					value = EncryptionUtil.encrypt(value.toString());
					setEncrypted(true);
				} catch (Exception e) {
					log.error("Value not encrypted: " + Errors.describe(e), e);
				}
			}
		}

		@Override
		public String getAnnotation() {
			return getType().getAnnotation();
		}

		public List<IFieldProxy> getAttributeList() {
			List<IFieldProxy> result = new ArrayList<IFieldProxy>();
			for (IFieldProxy f : getAttributes().values()) {
				if (attributeFilter != null) {
					if (attributeFilter.apply(f.getField())) {
						result.add(f);
					}
				} else {
					result.add(f);
				}
			}
			return result;
		}

		public Map<String, UIFieldValue> getAttributes() {
			return attributes;
		}

		public UIFieldValue getChildOfType(String typeName) {
			List<UIFieldValue> list = getChildrenOfType(typeName);
			return list.isEmpty() ? null : list.get(0);
		}

		public List<UIFieldValue> getChildren() {
			return children;
		}

		public List<UIFieldValue> getChildrenOfType(String typeName) {
			List<UIFieldValue> result = new ArrayList<UIFieldValue>();
			for (UIFieldValue c : children) {
				if (c.type.name.equals(typeName)) {
					result.add(c);
				}
			}
			return result;
		}

		public List<UIFieldValue> getChildrenOfTypes() {
			List<UIFieldValue> result = new ArrayList<UIFieldValue>();
			for (UIFieldValue v : getChildren()) {
				if (type.children.containsKey(v.getName())) {
					result.add(v);
				}
			}
			return result;
		}

		public List<ComplexType> getChildTypes() {
			List<ComplexType> result = new ArrayList<ComplexType>();
			for (ComplexType ct : type.children.values()) {
				if (ct.isVisible() && getEditComponent(ct).canCreateNewItem()) {
					result.add(ct);
				}
			}
			Collections.sort(result);
			return result;
		}

		public List<ComplexType> getChildTypes(Long start, Long size) {
			List<ComplexType> result = new ArrayList<ComplexType>();
			long index = 0;
			for (ComplexType ct : getChildTypes()) {
				if (ct.isVisible() && getEditComponent(ct).canCreateNewItem()) {
					if (index >= start) {
						result.add(ct);
					}
					index++;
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

		@Override
		public String getConnectionCategory() {
			return type.getConnectionCategory();
		}

		@Override
		public String getDisplayName() {
			return type.getDisplayName();
		}

		public IEditComponent<? extends IFieldProxy> getEditComponent(ComplexType type) {
			if (type != null) {
				if (getController() != null) { // delegation special editors
					if (type.isConnectionField() && type.hasCustomHandle()) {
						return getController().getEditor().getConnectionEditComponent();
					} else if (type.isSourceField() && type.hasCustomHandle()) {
						return getController().getEditor().getSourcesEditComponent();
					} else if (type.isFunctionField() && type.hasCustomHandle()) {
						return getController().getEditor().getFunctionEditComponent();
					}
				}
				// internal default editors
				IEditComponent<? extends IFieldProxy> editor = editorLookup.get(type.getName());
				if (editor == null) {
					List<UIFieldValue> toEdit = getChildrenOfType(type.getName());
					editor = new ComplexFieldEditComponent(toEdit, type.minOccurs, type.maxOccurs, type, this);
					editorLookup.put(type.getName(), editor);
				}
				return editor;
			}
			return null;
		}

		public Object getFileListening() {
			UIFieldValue location = getParent() != null ? getParent().getChildOfType("location") : null;
			if (location != null && location.getAnnotation().equalsIgnoreCase("filelist:" + getName())) {
				try (IFileLocation handler = FileLocationManager.getHandler(FileLocation.valueOf(location.getValue().toString().toUpperCase()), null)) {
					if (!handler.authRequired()) {
						return location.getValue();
					}
				} catch (Exception e) {
					// not a listening file location
				}
			}
			return "NONE";
		}

		public Boolean getHoldsConstantInput() {
			if (holdsConstantInput == null) {
				if (mayHoldConstantInput()) {
					holdsConstantInput = attributes.get("constant").getValue() != null;
				} else {
					holdsConstantInput = false;
				}
			}
			return holdsConstantInput;
		}

		public Long getId() {
			if (id == null) {
				id = getController().getIdGenerator().decrementAndGet();
			}
			return id;
		}

		public String getInput() {
			if (input == null && (isInputField() || isSourceField() || isMetadataField() || isConnectionField())
					&& Boolean.FALSE.equals(getHoldsConstantInput())) {
				String attribute = isMetadataField() ? "name" : "nameref";
				if (attributes.get(attribute) != null) {
					Object name = attributes.get(attribute).getValue();
					input = (name == null ? "" : name.toString());
				} else {
					Object v = getInternalValue();
					return v != null ? v.toString() : null;
				}
			}
			return input;
		}

		@Override
		public String getName() {
			return getTypeName();
		}

		public UIFieldValue getParent() {
			return parent;
		}

		@Override
		public String getScriptType() {
			return type.getScriptType();
		}

		public boolean isXMLEncoded() {
			return type.isXMLEncoded();
		}

		public List<UIFieldValue> getSortedChildren() {
			// order children by type occurrance
			List<UIFieldValue> orderedList = new ArrayList<UIFieldValue>();
			for (ComplexType type : getChildTypes()) {
				List<UIFieldValue> typeList = getChildrenOfType(type.getName());
				orderedList.addAll(typeList);
			}
			return orderedList;
		}

		@Override
		public String getSourceCategory() {
			return type.getSourceCategory();
		}

		public ComplexType getType() {
			return type;
		}

		@Override
		public String getTypeName() {
			return type.name;
		}

		private Object getInternalValue() {
			if (value == null) {
				return type.defaultValue;
			} else {
				return value;
			}
		}

		@Override
		public Object getValue() {
			if (isAttributeValue()) {
				return getInput();
			} else {
				return getInternalValue();
			}
		}

		public List<UIFieldValue> getVisibleAttributes() {
			List<UIFieldValue> result = new ArrayList<UIFieldValue>();
			for (UIFieldValue f : getAttributes().values()) {
				if (f.isVisible()) {
					result.add(f);
				}
			}
			return result;
		}

		public String getStringValue() {
			Object value = getValue();
			return value != null ? value.toString() : "";
		}

		// --------------------------------------------------------------

		// --------------------------------------------------------------

		public void init() {
			for (UIFieldValue f : getAttributes().values()) {
				f.parent = this;
				f.setSelectionInternal(f.getValue() != null ? f.getValue().toString() : null);
			}
			if (isMetadataField()) {
				UIFieldValue attribute = getAttributes().get("name");
				if (attribute != null) {
					attribute.visible = false;
				}
			}
			if (isInputField() || isSourceField() || isConnectionField()) {
				UIFieldValue attribute = getAttributes().get("nameref");
				if (attribute != null) {
					attribute.visible = false;
				}
				attribute = getAttributes().get("constant");
				if (attribute != null) {
					attribute.visible = false;
				}
			}
			if (isEncryptable()) {
				UIFieldValue attribute = getAttributes().get("encrypted");
				if (attribute != null) {
					attribute.visible = false;
				}
			}
			List<UIFieldValue> orderedList = getSortedChildren();
			children.removeAll(orderedList);
			children.addAll(orderedList); // types with custom handle are now in front followed by ordered Generic-UImanaged children
			setSelectionInternal(getValue() != null ? getValue().toString() : null);
		}

		private boolean isAttributeValue() {
			String attribute = isMetadataField() ? "name" : "nameref";
			return !isValueHolder() && attributes.containsKey(attribute);
		}

		@Override
		public boolean isBoolean() {
			return (isValueHolder() ? type.isBoolean() : false);
		}

		public boolean isCompactable() {
			if (!type.hasCustomHandle()) {
				List<ComplexType> childTypes = new ArrayList<>(type.children.values());
				if (children.size() == 0 && childTypes.size() == 0) {
					if ((isValueHolder() && attributes.size() == 0 && !isScript()) || isAttributeValue() || attributes.size() == 1) {// value holder and no attributes, simple attribute dropdown or
																																		// single attribute
						return true;
					}
				}
			}
			return false;
		}

		@Override
		public boolean isConnectionField() {
			return type.isConnectionField();
		}

		public boolean isEnabled() {
			return enabled || type.isRequired();
		}

		@Override
		public boolean isEncryptable() {
			return isValueHolder() && getAttributes().containsKey("encrypted");
		}

		public boolean isEncrypted() {
			IUIField attribute = getAttributes().get("encrypted");
			if (attribute != null) {
				Object value = getAttributes().get("encrypted").getValue();
				return value == null ? false : Boolean.valueOf(value.toString());
			}
			return false;
		}

		@Override
		public boolean isEnum() {
			return (isValueHolder() ? type.isEnum() : false);
		}

		public boolean isExpanded() {
			return isRequired() || getAnnotation().equals("expanded");
		}

		@Override
		public boolean isFileListening() {
			return !"NONE".equals(getFileListening());
		}

		@Override
		public boolean isFileSelector() {
			return getAnnotation().startsWith("filelist:");
		}

		@Override
		public boolean isFloat() {
			return (isValueHolder() ? type.isFloat() : false);
		}

		@Override
		public boolean isInputField() {
			return !isMetadataField() && (type.isInputField() || "input".equals(type.name));
		}

		@Override
		public boolean isInteger() {
			return (isValueHolder() ? type.isInteger() : false);
		}

		@Override
		public boolean isMetadataField() {
			return getAnnotation().startsWith("metadata");
		}

		@Override
		public boolean isNormalField() {
			return !isMetadataField() && !isInputField() && !isSourceField() && !isConnectionField() && !isProjectField() && !isFileSelector()
					&& !isFunctionField();
		}

		@Override
		public boolean isProjectField() {
			return getAnnotation().startsWith("project");
		}

		@Override
		public boolean isRequired() {
			if (getParent() != null && getParent().getType() != null && getParent().getType().isSequence()) {
				return getType().isRequired() && getParent().getChildrenOfType(getTypeName()).size() <= getParent().getType().getMinOccurs();
			}
			return getType().isRequired(); // parent ALL
		}

		@Override
		public boolean isScript() {
			return (isValueHolder() ? type.isScript() : false);
		}

		@Override
		public boolean isSourceField() {
			return type.isSourceField();
		}

		@Override
		public boolean isString() {
			return (isValueHolder() ? type.isString() : false);
		}

		public boolean isValueHolder() {
			return type.type != null;
		}

		@Override
		public boolean isVisible() {
			return type.isVisible() && visible;
		}

		public boolean mayHoldConstantInput() {
			return (isInputField() && attributes.containsKey("constant"));
		}

		public void moveDown(UIFieldValue toMove) {
			int index = children.indexOf(toMove);
			if (index >= 0 && index < children.size() - 1) {
				Collections.swap(children, index, index + 1);
			}
		}

		public void moveUp(UIFieldValue toMove) {
			int index = children.indexOf(toMove);
			if (index > 0) {
				Collections.swap(children, index, index - 1);
			}
		}

		public void setEnabled(boolean enabled) {
			this.enabled = enabled;
			if (!type.isRequired() && enabled) {
				initFields(this, false);
			}
		}

		public void setEncrypted(boolean encrypted) {
			getAttributes().get("encrypted").setValue(String.valueOf(encrypted));
		}

		public void setHoldsConstantInput(Boolean holdsConstantInput) {
			this.holdsConstantInput = holdsConstantInput;
			if (holdsConstantInput) {
				if (attributes.containsKey("nameref")) {
					attributes.get("nameref").value = null;
				}
			} else {
				if (attributes.containsKey("constant")) {
					attributes.get("constant").value = null;
				}
			}
		}

		public void setInput(String input) {
			this.input = input;
			String attribute = isMetadataField() ? "name" : "nameref";
			if (attributes.containsKey(attribute) && input != null) {
				attributes.get(attribute).value = input;
			} else {
				value = input;
			}
		}

		public void setParent(UIFieldValue parent) {
			this.parent = parent;
		}

		public void setType(ComplexType type) {
			this.type = type;
		}

		@Override
		public void setValue(Object value) {
			if (isAttributeValue() && value != null) {
				setInput(value.toString());
			} else {
				this.value = value;
				this.input = value != null ? value.toString() : null;
			}
		}

		/** A password or client secret: always stored encrypted and never shown ({@link StoredSecrets}). */
		public boolean isSecret() {
			return isEncryptable() && StoredSecrets.isSecret(getName());
		}

		/** Whether there is a stored value the editor doesn't show. */
		public boolean isValueHidden() {
			return value != null && !value.toString().isBlank() && (isEncrypted() || isSecret() && !StoredSecrets.isReference(value.toString()));
		}

		/** An encryptable field's value for its input: empty for a hidden one. */
		public String getSecretInput() {
			return value == null || isValueHidden() ? "" : value.toString();
		}

		/** A new value; left empty, a hidden one stays. */
		public void setSecretInput(String input) {
			boolean empty = input == null || input.isBlank();
			if (empty && isValueHidden()) {
				return;
			}
			boolean encrypt = !empty && !StoredSecrets.isReference(input) && (isSecret() || isEncrypted());
			setValue(empty ? null : input);
			setEncrypted(false);
			if (encrypt) {
				encrypt();
			}
		}

		/** Removes the value. */
		public void clearSecret() {
			setValue(null);
			setEncrypted(false);
		}

		/** Encrypts the value, or removes an encrypted one: it is never decrypted for display. */
		public void toggleEncryption() {
			if (isEncryptable()) {
				if (!isEncrypted()) {
					encrypt();
				} else {
					clearSecret();
				}
			}
		}

		@Override
		public String toString() {
			return getName() + "-" + getValue();
		}

		@Override
		public void resetFilter() {
			if (isInputField()) {
				List<ComponentOutput> list = getController().getInputList(this);
				setSelectionRoot(list.stream().map(co -> co.getName()).collect(Collectors.toList()));
			} else if (isMetadataField()) {
				List<String> list = getController().getMetadataList(this);
				setSelectionRoot(list);
			} else if (isSourceField()) {
				List<Component> list = getController().getSources(getSourceCategory());
				setSelectionRoot(list.stream().map(co -> co.getName()).collect(Collectors.toList()));
			} else if (isConnectionField()) {
				List<Component> list = getController().getConnections(getConnectionCategory());
				setSelectionRoot(list.stream().map(co -> co.getName()).collect(Collectors.toList()));
			} else if (isFileListening()) {
				List<String> list = getController().getFileList(getFileListening().toString());
				setSelectionRoot(list);
			} else if (isEnum()) {
				List<String> list = getUIType().getEnumeration();
				setSelectionRoot(list);
			} else if (isFileSelector()) {
				List<String> list = new ArrayList<>();
				for (FileLocation l : FileLocation.values()) {
					list.add(l.name());
				}
				Collections.sort(list);
				setSelectionRoot(list);
			} else if (isProjectField()) {
				getController().initExternalProjectSelection(this);
			}
			setSelectionInternal(getValue() != null ? getValue().toString() : null);
		}

		@Override
		public List<String> getSelectionRoot() {
			if (super.getSelectionRoot() == null || super.getSelectionRoot().isEmpty()) { // init?
				resetFilter();
			}
			return super.getSelectionRoot();
		}

		public List<UIFieldValue> getDescendents() {
			List<UIFieldValue> list = new ArrayList<>();
			list.addAll(getChildren());
			for (UIFieldValue child : getChildren()) {
				list.addAll(child.getDescendents());
			}
			return list;
		}

		public void resetDescendents() {
			for (UIFieldValue v : getDescendents()) {
				v.setSelectionRoot(null);// reset potentially dependent selections
			}
		}

		@Override
		protected void selectionApplied(String selection) {
			setValue(selection);
			super.selectionApplied(selection);
			if (getParent() != null) {
				for (UIFieldValue v : getParent().getChildren()) {
					if (!v.equals(this)) {
						v.resetFilter(); // reset potentially dependent selections
						for (UIFieldValue c : v.getDescendents()) {
							c.resetFilter(); // reset potentially dependent selections
						}
					}
				}
			}
			resetDescendents(); // reset potentially dependent selections
			if (isAttribute() && parent.getSelectCallback() != null) {
				parent.getSelectCallback().run();
			}
		}

		@Override
		public UIFieldValue getField() {
			return this;
		}

		@Override
		public boolean hasCustomHandle() {
			return getType().hasCustomHandle();
		}

		@Override
		public boolean isFunctionField() {
			return getType().isFunctionField();
		}

		@Override
		public void setAttributeFilter(Function<IUIField, Boolean> filter) {
			attributeFilter = filter;
		}

		public void setVisible(boolean visible) {
			this.visible = visible;
		}

		@Override
		public UIFieldValue getRoot() {
			UIFieldValue field = this;
			while (field.getParent() != null) {
				field = field.getParent();
			}
			return field;
		}

		@Override
		public String getDescription() {
			if (isValueHidden()) {
				return "\u2022\u2022\u2022\u2022\u2022\u2022";
			} else if (!getStringValue().isEmpty()) {
				return getValue().toString();
			} else if (getAttributes().get("name") != null) {
				return getAttributes().get("name").getStringValue();
			} else if (getHoldsConstantInput()) {
				return "'" + getAttributes().get("constant").getStringValue() + "'";
			} else if (attributes.size() == 1) {
				return attributes.values().iterator().next().getStringValue();
			}
			return "";
		}

		@Override
		public Integer getLevel() {
			int level = 1;
			UIFieldValue field = this;
			while (field.getParent() != null) {
				level++;
				field = field.getParent();
			}
			return level;
		}

		public UIComponentController getController() {
			return controller;
		}

		public List<String> completeText(String query) {
			String queryLowerCase = query.toLowerCase();
			List<String> list = getSelectionRoot();
			return list.stream().filter(t -> t != null && t.toLowerCase().startsWith(queryLowerCase)).collect(Collectors.toList());
		}

		public MenuModel getOptionMenu(int numberOfItems) {
			if (optionMenu == null) {
				optionMenu = new DefaultMenuModel();
				DefaultSubMenu subMenu = null;
				List<ComplexType> types = getChildTypes();
				int index = 0;
				for (ComplexType t : types) {
					if (index < numberOfItems || types.size() == numberOfItems + 1) {
						DefaultMenuItem item = DefaultMenuItem.builder().value("Add " + t.getDisplayName())
								.command("#{data.proxy.field.getController().createUI(data.proxy.field,data.proxy.field.childTypes.get(" + index + "))}")
								.icon("pi pi-pen-to-square").update("").process("@this").build();
						optionMenu.getElements().add(item);
					} else {
						if (index == numberOfItems) {
							subMenu = DefaultSubMenu.builder().icon("pi pi-pen-to-square").label("more..").build();
							optionMenu.getElements().add(0, subMenu);
						}
						if (index >= numberOfItems && subMenu != null) {
							DefaultMenuItem item = DefaultMenuItem.builder().value("Add " + t.getDisplayName())
									.command("#{data.proxy.field.getController().createUI(data.proxy.field,data.proxy.field.childTypes.get(" + index + "))}")
									.icon("pi pi-pen-to-square").update("").process("@this").build();
							subMenu.getElements().add(item);
						}
					}
					index++;
				}
			}
			return optionMenu;
		}

	}

	/**
	 * an edit component for typed UIFieldValues respecting constraints of the type
	 * 
	 * @author chris
	 *
	 */
	public class ComplexFieldEditComponent extends EditComponent<UIFieldValue> {

		private ComplexType type;
		private UIFieldValue owner;

		public ComplexFieldEditComponent(List<UIFieldValue> items, Integer minItems, Integer maxItems, ComplexType type, UIFieldValue owner) {
			super(items, UIFieldValue.class, minItems, maxItems == -1 ? Integer.MAX_VALUE : maxItems);
			this.type = type;
			this.owner = owner;
		}

		@Override
		protected void listChanged() {
			super.listChanged();
			owner.resetMenu();
		}

		@Override
		public boolean canCreateNewItem() {
			return !type.hasCustomHandle && super.canCreateNewItem() && checkChoiceGroups();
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

		@Override
		protected UIFieldValue createNewItem() {
			UIFieldValue newItem = new UIFieldValue();
			newItem.setParent(owner);
			owner.getChildren().add(newItem);
			newItem.setType(type);
			newItem.enabled = true;
			if (newItem.isBoolean()) {
				newItem.setValue(Boolean.TRUE);
			}
			initFields(newItem, true);
			return newItem;
		}

	}

	private Class<?> implementingClass;

	private boolean hasConnection;

	private boolean connectionRequired;

	private boolean hasFunctions;

	private Class<?> connectionInterface;

	private int maxSources = 0;

	private int minSources = 0;

	private boolean treeSourceRequired;

	private boolean simpleSourceElement = false;

	private ComplexType rootWrapperType = new ComplexType();

	private UIFieldValue rootWrapperValue = new UIFieldValue();
	/** the XML the values were read from by applyValues, after its conversion to the current format */
	private Element appliedRoot;

	private XSSchema schema;

	private UIComponentController controller;

	/**
	 * Constructor: build a UI model for an ETL-component given by its implementing class and the type (connection, extract, ...) used to define the root element in the XSD
	 * (convention)
	 * 
	 * @param implementingClass
	 * @param componentType
	 * @param external
	 * @throws Exception
	 */
	public UIComponentModel(Class<?> implementingClass, String componentType, boolean external) throws Exception {
		this.implementingClass = implementingClass;
		XSOMParser parser = new XSOMParser(javax.xml.parsers.SAXParserFactory.newInstance());
		parser.setEntityResolver(new MyResolver(implementingClass));
		parser.setAnnotationParser(new AnnotationFactory());
		parser.parse(getSchemaDocumentInput(implementingClass, external));
		XSSchemaSet set = parser.getResult();
		schema = set.getSchema(1);
		XSElementDecl rootElement = schema.getElementDecl(componentType);
		XSType rootType = rootElement.getType();
		rootWrapperType.name = rootType.getName();
		rootWrapperType.minOccurs = 1;
		rootWrapperType.maxOccurs = 1;
		rootWrapperType.compositor = Compositor.ALL;
		if (rootElement.getAnnotation() != null) {
			AnnotationHandler ah = (AnnotationHandler) rootElement.getAnnotation().getAnnotation();
			rootWrapperType.documentation = ah.getDocumenttation();
		}
		rootWrapperValue.setType(rootWrapperType);
		parseRoot(rootType);
	}

	public UIComponentController getController() {
		return controller;
	}

	public void setController(UIComponentController controller) {
		this.controller = controller;
	}

	protected void applyComplexValues(UIFieldValue v, Element e) {
		v.enabled = true;
		v.xmlElement = e;
		if (v.getType().getAttributes() != null) {
			for (ComplexType f : v.getType().attributes) {
				UIFieldValue vf = new UIFieldValue();
				vf.setType(f);
				vf.xmlElement = e;
				vf.xmlAttribute = f.name;
				vf.setValue(e.getAttributeValue(f.name));
				v.attributes.put(f.name, vf);
			}
		}
		if (v.isXMLEncoded()) {
			v.value = StringEscapeUtils.unescapeXml(e.getTextTrim());
		} else {
			v.value = e.getTextTrim();
		}
		for (Element c : e.getChildren()) {
			UIFieldValue child = new UIFieldValue();
			ComplexType type = v.getType().children.get(c.getName());
			if (type != null) {
				child.setType(type);
				child.setParent(v);
				v.children.add(child);
				applyComplexValues(child, c);
			}
		}
		v.init();
	}

	/**
	 * init the model with a given XML snippet
	 * 
	 * @param root
	 *            xml snippet
	 * @return xml string outcome containing only valid parts
	 */
	public String applyValues(Element root) {
		try { // xml conversion via component configurator
			IComponent component = (IComponent) implementingClass.getDeclaredConstructor().newInstance();
			IConfigurator configurator = component.getConfigurator();
			root = configurator.convertXml(root);
		} catch (Exception e) {
			log.debug("Component XML not converted: " + Errors.describe(e));
		}
		appliedRoot = root;
		StringBuffer buffer = new StringBuffer();
		for (Element e : root.getChildren()) {
			if (rootWrapperType.children.keySet().contains(e.getName())) {
				UIFieldValue value = new UIFieldValue();
				value.setType(rootWrapperType.children.get(e.getName()));
				value.setParent(rootWrapperValue);
				rootWrapperValue.getChildren().add(value);
				applyComplexValues(value, e);
			}
			XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true));
			buffer.append(outputter.outputString(e) + "\n");
		}
		return buffer.toString();
	}

	private List<UIFieldValue> checkComplexValueByType(List<UIFieldValue> list, ComplexType type, UIFieldValue parent) {
		List<UIFieldValue> result = new ArrayList<>();
		// ensure the minimum needed fields
		int needed = Math.max(1, type.getMinOccurs());
		for (UIFieldValue v : list) {
			if (v.type.equals(type)) {
				result.add(v);
			}
		}
		while (result.size() < needed) {
			// create if not found
			UIFieldValue v = null;
			// use editor component, which in turn invokes initComplexFields for children
			if (parent.getEditComponent(type).canCreateNewItem()) {
				v = parent.getEditComponent(type).create().getField();
				if (v == null) {
					break;
				}
				v.setType(type);
				if (!list.contains(v)) { // in case for editors with different lists. TODO: remove
					list.add(v);
				}
				// if any autocreated descendant is expanded we are enabled too
				v.enabled = type.isExpanded() || anyDescendantEnabled(v);
			}
			result.add(v);
		}
		return result;
	}

	private void checkTreeSourceRequired(ComplexType f) {
		// functions do not require tree sources by default and have no format attribute
		treeSourceRequired = !IFunction.class.isAssignableFrom(implementingClass);
		for (SimpleType a : f.getAttributes()) {
			if (a.getName().equals("format")) {
				treeSourceRequired = f.getAnnotation().equals("source.tree");
				break;
			}
		}
	}

	public UIFieldValue createConnection() {
		ComplexType f = getRootComplexField().children.get(ITypes.Components.connection.toString());
		UIFieldValue existing = getConnection();
		if (f != null && existing == null) {
			IEditComponent<UIFieldValue> editor = new ComplexFieldEditComponent(getRootComplexFieldValue().getChildrenOfType(f.getName()), 0, Integer.MAX_VALUE,
					f, getRootComplexFieldValue());
			existing = editor.create().getField();
		}
		if (existing != null) {
			existing.setEnabled(true);
		}
		return existing;
	}

	private UIFieldValue getOrCreateSourceWrapper(String wrapperName) {
		UIFieldValue sources = getRootComplexFieldValue().getChildOfType(wrapperName);
		ComplexType f = getRootComplexField().getChildren().get(wrapperName);
		if (sources == null && f != null) { // no sources field yet created but creation possible -> create it
			sources = getRootComplexFieldValue().getEditComponent(f).create().getField();
		}
		return sources;
	}

	private UIFieldValue getOrCreateSource(UIFieldValue wrapper, String name) {
		ComplexType f = wrapper.getType().getChildren().get(name);
		UIFieldValue existing = getSource("");
		if (f != null && existing == null) {
			IEditComponent<UIFieldValue> editor = new ComplexFieldEditComponent(wrapper.getChildrenOfType(f.getName()), 0, Integer.MAX_VALUE, f, wrapper);
			existing = editor.create().getField();
			if (existing != null) {
				existing.setEnabled(true);
			}
		}
		return existing;
	}

	public UIFieldValue createSource() {
		if (IJob.class.isAssignableFrom(implementingClass)) {
			UIFieldValue existing = getOrCreateSourceWrapper(ITypes.Executions);
			return getOrCreateSource(existing, ITypes.getComponentName(ITypes.Executions));
		} else if (hasSimpleSourceElement()) {
			return getOrCreateSource(rootWrapperValue, ITypes.getComponentName(ITypes.Sources));
		} else {
			UIFieldValue existing = getOrCreateSourceWrapper(ITypes.Sources);
			return getOrCreateSource(existing, ITypes.getComponentName(ITypes.Sources));
		}
	}

	private UIFieldValue findExternalProject(UIFieldValue node) {
		if (node.isProjectField()) {
			return node;
		}
		for (UIFieldValue c : node.getChildren()) {
			UIFieldValue p = findExternalProject(c);
			if (p != null) {
				return p;
			}
		}
		return null;
	}

	private ComplexType findType(ComplexType root, String name, String typeName, Set<ComplexType> visited) {
		if (!visited.contains(root)) {
			visited.add(root);
			for (ComplexType c : root.children.values()) {
				if (c.name.equals(name) && c.typeName.equals(typeName)) {
					return c;
				}
				ComplexType f = findType(c, name, typeName, visited);
				if (f != null) {
					return f;
				}
			}
		}
		return null;
	}

	private List<ComplexType> getAttributes(XSComplexType xsComplexType) {
		List<ComplexType> attributes = new ArrayList<ComplexType>();
		if (xsComplexType != null) {
			Collection<? extends XSAttributeUse> c = xsComplexType.getAttributeUses();
			Iterator<? extends XSAttributeUse> i = c.iterator();
			while (i.hasNext()) {
				XSAttributeUse a = i.next();
				XSAttributeDecl attributeDecl = a.getDecl();
				SimpleTypeRestriction r = getRestriction(attributeDecl.getType());
				ComplexType af = new ComplexType();
				af.name = attributeDecl.getName();
				af.type = r;
				af.defaultValue = attributeDecl.getDefaultValue() != null ? attributeDecl.getDefaultValue().value : null;
				af.required = a.isRequired();
				af.position = a.getLocator().getLineNumber();
				if (attributeDecl.getAnnotation() != null) {
					AnnotationHandler ah = (AnnotationHandler) attributeDecl.getAnnotation().getAnnotation();
					af.annotation = ah.getAppinfo();
					af.documentation = ah.getDocumenttation();
				}
				attributes.add(af);
			}
		}
		Collections.sort(attributes);
		return attributes;
	}

	public UIFieldValue getConnection() {
		return getRootComplexFieldValue().getChildOfType(ITypes.Components.connection.toString());
	}

	public Class<?> getConnectionInterface() {
		return connectionInterface;
	}

	public UIFieldValue getExternalProject() {
		return findExternalProject(rootWrapperValue);
	}

	public int getMaxSources() {
		return maxSources == -1 ? Integer.MAX_VALUE : maxSources;
	}

	private String getMethodName(ITypes.Components component) {
		return "get" + component.toString().substring(0, 1).toUpperCase() + component.toString().substring(1);
	}

	public int getMinSources() {
		return minSources;
	}

	public ComplexType getRootComplexField() {
		return rootWrapperType;
	}

	public UIFieldValue getRootComplexFieldValue() {
		return rootWrapperValue;
	}

	public XSSchema getSchema() {
		return schema;
	}

	private InputStream getSchemaDocumentInput(Class<?> implementingClass, boolean external)
			throws IOException, SAXException, TransformerConfigurationException, TransformerException, TransformerFactoryConfigurationError {
		// Delegate to backend to use the includes
		Document doc = ConfigValidator.getInstance().getSchemaDocument(implementingClass, external);
		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Source xmlSource = new DOMSource(doc);
		Result outputTarget = new StreamResult(outputStream);
		TransformerFactory.newInstance().newTransformer().transform(xmlSource, outputTarget);
		InputStream is = new ByteArrayInputStream(outputStream.toByteArray());
		return is;
	}

	private UIFieldValue getSourceByIndex(String wrapperName, int index) {
		UIFieldValue wrapper = getRootComplexFieldValue().getChildOfType(wrapperName);
		if (wrapper != null) {
			List<UIFieldValue> list = wrapper.getChildrenOfType(ITypes.getComponentName(wrapperName));
			if (index >= 0 && index < list.size()) {
				return list.get(index);
			}
		}
		return null;
	}

	// if we can have multiple sources with same name, we need to get by index of
	// edit-component
	public UIFieldValue getSource(Integer index) {
		if (IJob.class.isAssignableFrom(implementingClass)) {
			return getSourceByIndex(ITypes.Executions, index);
		} else if (hasSimpleSourceElement()) {
			return getRootComplexFieldValue().getChildOfType("source");
		} else {
			return getSourceByIndex(ITypes.Sources, index);
		}
	}

	private UIFieldValue getSourceByName(String wrapperName, String name) {
		UIFieldValue sources = getRootComplexFieldValue().getChildOfType(wrapperName);
		if (sources != null) {
			for (UIFieldValue v : sources.getChildrenOfType(ITypes.getComponentName(wrapperName))) {
				if (v.getInput().equals(name)) {
					return v;
				}
			}
		}
		return null;
	}

	public UIFieldValue getSource(String name) {
		if (IJob.class.isAssignableFrom(implementingClass)) {
			return getSourceByName(ITypes.Executions, name);
		} else if (hasSimpleSourceElement()) {
			return getRootComplexFieldValue().getChildOfType("source");
		} else {
			return getSourceByName(ITypes.Sources, name);
		}
	}

	private List<UIFieldValue> getSourcesFromWrapper(String wrapperName) {
		List<UIFieldValue> result = new ArrayList<UIFieldValue>();
		UIFieldValue sources = getRootComplexFieldValue().getChildOfType(wrapperName);
		if (sources != null) {
			result.addAll(sources.getChildrenOfType(ITypes.getComponentName(wrapperName)));
		}
		return result;
	}

	public List<UIFieldValue> getSources() {
		if (IJob.class.isAssignableFrom(implementingClass)) {
			return getSourcesFromWrapper(ITypes.Executions);
		} else if (hasSimpleSourceElement()) {
			UIFieldValue v = getRootComplexFieldValue().getChildOfType("source");
			return v != null ? Arrays.asList(v) : new ArrayList<UIFieldValue>();
		} else {
			return getSourcesFromWrapper(ITypes.Sources);
		}
	}

	public UIFieldValue getUIFieldValueRoot() {
		UIFieldValue result = new UIFieldValue();
		result.type = getRootComplexField();
		result.enabled = true;
		result.children = getRootComplexFieldValue().children; // take children list, since we create new elements into
																// this list
		result.type = new ComplexType();
		result.type.choiceGroups.addAll(getRootComplexField().choiceGroups);
		for (String s : getRootComplexField().children.keySet()) { // filter children by available types, simple types
																	// first
			ComplexType t = getRootComplexField().children.get(s);
			if (t.getType() != null) {
				result.type.children.put(t.name, t);
			}
		}
		for (String s : getRootComplexField().children.keySet()) { // filter children by available types, now the
																	// complex types
			ComplexType t = getRootComplexField().children.get(s);
			if (t.getType() == null) {
				result.type.children.put(t.name, t);
			}
		}
		return result;
	}

	public boolean hasConnection() {
		return hasConnection;
	}

	public boolean hasFunctions() {
		return hasFunctions;
	}

	public boolean hasSimpleSourceElement() {
		return simpleSourceElement;
	}

	/**
	 * inits the model with all required parts and expands sections necessary to be edited by UI
	 */
	public void initModel(boolean expand) {
		for (String key : rootWrapperType.children.keySet()) {
			ComplexType f = rootWrapperType.children.get(key);
			boolean criterion = expand ? f.isExpanded() : f.isRequired();
			if (criterion) { // create required fields
				List<UIFieldValue> fields = checkComplexValueByType(rootWrapperValue.children, f, rootWrapperValue);
				for (UIFieldValue v : fields) {
					if (v != null && v.isEnabled()) {
						initFields(v, expand);
					}
				}
			}
		}
	}

	private boolean anyDescendantEnabled(UIFieldValue v) {
		for (UIFieldValue c : v.getChildren()) {
			if (c.isEnabled() || anyDescendantEnabled(c)) {
				return true;
			}
		}
		return false;
	}

	public void initFields(UIFieldValue v, boolean expand) {
		if (v.getType().getAttributes() != null) {
			for (ComplexType f : v.getType().attributes) {
				if (!v.attributes.containsKey(f.name)) {
					UIFieldValue a = new UIFieldValue();
					a.setType(f);
					v.attributes.put(f.name, a);
				}
			}
		}
		for (ComplexType t : v.getType().children.values()) {
			boolean criterion = expand ? t.isExpanded() : t.isRequired();
			if (criterion) {
				List<UIFieldValue> fields = checkComplexValueByType(v.children, t, v);
				for (UIFieldValue cv : fields) {
					cv.enabled = true;
				}
			}
		}
		v.init();
	}

	protected boolean isXMLGenerationEnabled(UIComponentModel.UIFieldValue v) {
		// ignore disabled and empty optional simple value fields
		return v.isEnabled() && (!(!v.isRequired() && v.getAttributeList().isEmpty() && v.isValueHolder() && v.getValue() == null));
	}

	protected Element generateField(UIComponentModel.UIFieldValue value) {
		Element element = new Element(value.getName());
		if (value.isValueHolder() && value.getValue() != null) {
			if (value.isScript()) {
				String s = value.isXMLEncoded() ? StringEscapeUtils.escapeXml10(value.getValue().toString()) : value.getValue().toString();
				Text script = XMLUtil.cdata(s);
				element.addContent(script);
			} else {
				element.setText(value.getValue().toString());
				if (value.isEncrypted()) {
					element.setAttribute("encrypted", "true");
				}
			}
		}
		for (SimpleType af : value.getType().getAttributes()) {
			Object attrValue = value.getAttributes().get(af.getName()).getValue();
			if (attrValue != null && !attrValue.toString().isEmpty()) {
				element.setAttribute(af.getName(), attrValue.toString());
			}
		}
		for (UIComponentModel.UIFieldValue v : value.getChildren()) {
			if (isXMLGenerationEnabled(v)) {
				element.addContent(generateField(v));
			}
		}
		return element;
	}

	/**
	 * generates the XML representation from this model
	 * 
	 * @return
	 * @throws Exception
	 */
	public List<Element> generateModelXML() throws Exception {
		List<Element> elements = new ArrayList<Element>();
		for (UIComponentModel.UIFieldValue v : getRootComplexFieldValue().getChildren()) {
			if (isXMLGenerationEnabled(v)) {
				elements.add(generateField(v));
			}
		}
		return elements;
	}

	public boolean isConnectionRequired() {
		return connectionRequired;
	}

	public void setConnectionRequired(boolean connectionRequired) {
		this.connectionRequired = connectionRequired;
	}

	private boolean isEncryptableField(XSComplexType type, String name) {
		if (type != null && type.getContentType().asSimpleType() != null) {
			for (SimpleType f : getAttributes(type)) {
				if (f.name.equals("encrypted")) {
					return true;
				}
			}
		}
		return false;
	}

	public boolean isTreeSourceRequired() {
		return treeSourceRequired;
	}

	// --------------------------------------
	// here starts xsom type parsing voodoo
	// --------------------------------------
	/**
	 * The type's name, or for an inline (anonymous) type the name of its nearest named base type: an inline
	 * {@code <simpleType><restriction base="string">} with an enumeration is a {@code string}. The type checks
	 * ({@code isBoolean}, {@code isFloat}, ...) compare the name; before 2026-12-16 an anonymous type gave null there and
	 * the editor did not open the component.
	 */
	static String namedType(XSSimpleType type) {
		XSSimpleType t = type;
		while (t != null && t.getName() == null) {
			t = t.getSimpleBaseType();
		}
		return t != null ? t.getName() : "string";
	}

	private SimpleTypeRestriction getRestriction(XSSimpleType xsSimpleType) {
		SimpleTypeRestriction t = new SimpleTypeRestriction();
		t.name = namedType(xsSimpleType);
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
					t.maxValue = Integer.parseInt(facet.getValue().value);
				}
				if (facet.getName().equals(XSFacet.FACET_MININCLUSIVE)) {
					t.minValue = Integer.parseInt(facet.getValue().value);
				}
				if (facet.getName().equals(XSFacet.FACET_MAXEXCLUSIVE)) {
					t.maxValue = Integer.parseInt(facet.getValue().value) - 1;
				}
				if (facet.getName().equals(XSFacet.FACET_MINEXCLUSIVE)) {
					t.minValue = Integer.parseInt(facet.getValue().value) + 1;
				}
				if (facet.getName().equals(XSFacet.FACET_LENGTH)) {
					t.length = Integer.parseInt(facet.getValue().value);
				}
				if (facet.getName().equals(XSFacet.FACET_MAXLENGTH)) {
					t.maxLength = Integer.parseInt(facet.getValue().value);
				}
				if (facet.getName().equals(XSFacet.FACET_MINLENGTH)) {
					t.minLength = Integer.parseInt(facet.getValue().value);
				}
				if (facet.getName().equals(XSFacet.FACET_PATTERN)) {
					t.pattern = facet.getValue().value;
				}
				if (facet.getName().equals(XSFacet.FACET_TOTALDIGITS)) {
					t.totalDigits = Integer.parseInt(facet.getValue().value);
				}
			}
			if (enumeration.size() > 0) {
				t.enumeration = enumeration;
			}
		}
		return t;
	}

	private ComplexType parseComplex(XSParticle tp, XSType type, XSElementDecl element, Compositor compositor, ComplexType parent) {
		String name = element.getName();
		ComplexType existing = findType(rootWrapperType, name, type.getName(), new HashSet<ComplexType>());
		ComplexType cf = new ComplexType();
		cf.typeName = type.getName();
		cf.name = name;
		cf.minOccurs = compositor.equals(Compositor.CHOICE) ? 0 : tp.getMinOccurs().intValue();
		cf.maxOccurs = tp.getMaxOccurs().intValue();
		cf.compositor = compositor;
		cf.position = element.getLocator().getLineNumber();
		if (element.getAnnotation() != null) {
			AnnotationHandler ah = (AnnotationHandler) element.getAnnotation().getAnnotation();
			cf.annotation = ah.getAppinfo();
			cf.documentation = ah.getDocumenttation();
		}
		parent.children.put(cf.name, cf);
		if (existing == null) {
			if (type.isSimpleType()) {
				cf.type = getRestriction(type.asSimpleType());
				cf.defaultValue = (element.getDefaultValue() != null ? element.getDefaultValue().value : null);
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

	private ComplexType parseElement(XSParticle p, int level, XSModelGroup xsModelGroup, XSParticle particle, ComplexType parent) {
		XSTerm pterm = p.getTerm();
		ComplexType result = null;
		if (pterm.isElementDecl()) { // xs:element inside complex type
			XSElementDecl element = pterm.asElementDecl();
			XSType elementType = pterm.asElementDecl().getType();
			if (ITypes.Components.connection.toString().equals(element.getName())) {
				try {
					Method method = implementingClass.getMethod(getMethodName(ITypes.Components.connection), new Class<?>[] {});
					connectionInterface = method.getReturnType();
					hasConnection = true;
					connectionRequired = p.getMinOccurs().intValue() > 0;
				} catch (Exception e) {
					log.debug("Connection type of the field not known: " + Errors.describe(e));
				}
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
				result.hasCustomHandle = true;
			} else if (ITypes.Sources.equals(element.getName())) {
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
				ComplexType source = result.getChildren().get("source");
				checkTreeSourceRequired(source);
				minSources = source.getMinOccurs();
				maxSources = source.getMaxOccurs();
				source.hasCustomHandle = true;
			} else if (ITypes.Sources.startsWith(element.getName())) {
				minSources = p.getMinOccurs().intValue();
				maxSources = 1;
				simpleSourceElement = true;
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
				result.hasCustomHandle = true;
				checkTreeSourceRequired(result);
			} else if (ITypes.Executions.equals(element.getName())) {
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
				result.getChildren().values().stream().forEach(t -> t.hasCustomHandle = true);
				ComplexType execution = result.getChildren().get(ITypes.getComponentName(ITypes.Executions));
				minSources = execution.getMinOccurs();
				maxSources = execution.getMaxOccurs();
			} else if ("comment".equals(element.getName())) {
				// allow comments only for function. other components handle then by themselves
				if (IFunction.class.isAssignableFrom(implementingClass)) {
					result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element,
							xsModelGroup.getCompositor(), parent);
					result.hasCustomHandle = true;
				}
			} else if (ITypes.Functions.equals(element.getName())) {
				hasFunctions = true;
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
				ComplexType function = result.getChildren().get(ITypes.getComponentName(ITypes.Functions));
				function.hasCustomHandle = true;
			} else if (ITypes.getComponentName(ITypes.Functions).equals(element.getName())) {
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
				result.hasCustomHandle = true;
			} else if (elementType.asSimpleType() != null || isEncryptableField(elementType.asComplexType(), element.getName())) {
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
			} else if (elementType.asComplexType() != null) {
				result = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, element, xsModelGroup.getCompositor(),
						parent);
			}
		}
		return result;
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
						if (level > 0) {
							XSElementDecl e = pterm.asElementDecl();
							XSType elementType = pterm.asElementDecl().getType();
							ComplexType f = parseComplex(xsModelGroup.getCompositor().equals(Compositor.CHOICE) ? particle : p, elementType, e,
									xsModelGroup.getCompositor(), parent);
							if (f != null) {
								result.add(f);
							}
						} else {
							ComplexType f = parseElement(p, level, xsModelGroup, particle, parent);
							if (f != null) {
								result.add(f);
							}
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

	public Element getAppliedRoot() {
		return appliedRoot;
	}

	public List<IUIField> getAllComponentNameAttributes(ITypes.Managers type) {
		List<IUIField> result = new ArrayList<IUIField>();
		for (UIComponentModel.UIFieldValue field : getRootComplexFieldValue().getChildren()) {
			for (UIComponentModel.UIFieldValue f : getComponentFieldInputs(field, null, type)) {
				if (f.getAttributes().containsKey("nameref")) {
					result.add(f.getAttributes().get("nameref"));
				} else {
					result.add(f);
				}
			}
		}
		return result;
	}

	public List<UIComponentModel.UIFieldValue> getComponentFieldInputs(UIComponentModel.UIFieldValue field, String defaultValue, ITypes.Managers type) {
		List<UIComponentModel.UIFieldValue> result = new ArrayList<UIComponentModel.UIFieldValue>();
		boolean isMatch = false;
		switch (type) {
			case connections:
				isMatch = field.isConnectionField();
				break;
			case sources:
				isMatch = field.isSourceField();
				break;
			case projects:
				isMatch = field.isProjectField();
				break;
			default:
				isMatch = field.isInputField(); // TODO check if we need this
		}
		if (isMatch) {
			Object input = field.getValue();
			String fieldName = (input != null && !input.toString().isEmpty()) ? input.toString() : defaultValue;
			if (fieldName != null) {
				field.setValue(fieldName);
				result.add(field);
			}
		}
		for (UIComponentModel.UIFieldValue childField : field.getChildren()) {
			result.addAll(getComponentFieldInputs(childField, defaultValue, type));
		}
		return result;
	}

	public Set<IUIField> getComponentScripts() {
		Set<IUIField> result = new HashSet<IUIField>();
		for (UIComponentModel.UIFieldValue sf : getRootComplexFieldValue().getChildren()) {
			result.addAll(getComponentScripts(sf));
		}
		return result;
	}

	protected Set<IUIField> getComponentScripts(UIComponentModel.UIFieldValue field) {
		Set<IUIField> result = new HashSet<IUIField>();
		if (field.isScript() && field.getValue() != null) {
			result.add(field);
		}
		for (UIComponentModel.UIFieldValue f : field.getChildren()) {
			result.addAll(getComponentScripts(f));
		}
		return result;
	}
}

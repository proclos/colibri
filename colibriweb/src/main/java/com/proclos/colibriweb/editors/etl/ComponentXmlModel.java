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

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import org.apache.commons.text.StringEscapeUtils;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Function;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.scriptapi.APIExtender;
import com.proclos.etl.core.scriptapi.APIExtender.ScriptDependenciesDescriptor;
import com.proclos.etl.core.scriptapi.APIExtender.ScriptDependenciesResult;
import com.proclos.etl.core.util.XMLUtil;

/**
 * The references of a stored component to other components, found without an editor and changed in place in the
 * component's XML. Used where a component is renamed outside its editor (the REST API). Which fields are
 * references is decided by the component model, as in the component editor; the editor uses the static part.
 * <p>
 * The XML is not generated from the model: outside an editor the model does not hold everything a stored
 * component has. Only the values of the references are changed; if the stored XML is in an older format, the
 * result is its conversion to the current one.
 */
public class ComponentXmlModel {

	private record Part(UIComponentModel model, Locator locator) {
	}

	private final Element xml;
	/** the component's model, and for a transform one per function, as in the transform editor */
	private final List<Part> parts = new ArrayList<>();

	public ComponentXmlModel(Component component) throws Exception {
		Element stored = XMLUtil.stringTojdom(component.getComponentXML());
		boolean external = Boolean.parseBoolean(stored.getAttributeValue("external"));
		UIComponentModel model = createModel(component.getType(), component.getdType(), external);
		model.applyValues(stored);
		xml = model.getAppliedRoot();
		parts.add(new Part(model, component.getLocator()));
		Element functionsXML = xml.getChild(ITypes.Functions);
		if (model.hasFunctions() && component instanceof Transform && functionsXML != null) {
			List<Element> functionElements = new ArrayList<>(functionsXML.getChildren());
			for (Element functionElement : functionElements) {
				String type = functionElement.getAttributeValue("type");
				if (type == null) {
					continue;
				}
				Function f = new Function();
				f.setName(functionElement.getAttributeValue("name"));
				f.setType(type);
				f.setTransform((Transform) component);
				UIComponentModel functionModel = createModel(type, f.getdType(), false);
				functionModel.applyValues(functionElement);
				Element applied = functionModel.getAppliedRoot();
				if (applied != functionElement) { // converted to the current format
					functionsXML.setContent(functionsXML.indexOf(functionElement), applied.detach());
				}
				parts.add(new Part(functionModel, f.getLocator()));
			}
		}
	}

	private static UIComponentModel createModel(String type, int dType, boolean external) throws Exception {
		ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(type, ETLLocatorUtil.getManagerName(dType, false));
		if (d == null) {
			throw new IllegalArgumentException("Unknown component type " + type);
		}
		return new UIComponentModel(ComponentFactory.loadClass(d.getClassName()), ETLLocatorUtil.getComponentTypeName(dType), external);
	}

	/**
	 * Points the references to a renamed component to its new name, in the XML.
	 *
	 * @return true if something was changed
	 * @throws IllegalStateException if a reference cannot be changed in the XML
	 */
	public boolean renameReference(Locator oldLocator, String newName) {
		boolean changed = false;
		for (Part part : parts) {
			changed |= renameReference(part.model(), oldLocator, part.locator(), newName, message -> {
				throw new IllegalStateException(message);
			}, true);
		}
		return changed;
	}

	/** The component's XML, with the references changed so far. */
	public Element getXml() {
		return xml;
	}

	/**
	 * Points the references of a component model to a renamed component to its new name: the fields that name a
	 * connection (if a connection was renamed) or a source, and the calls in scripts.
	 *
	 * @param dependantLocator the component the model belongs to
	 * @return true if something was changed
	 */
	public static boolean renameReference(UIComponentModel model, Locator oldLocator, Locator dependantLocator, String newName,
			Consumer<String> errorHandler) {
		return renameReference(model, oldLocator, dependantLocator, newName, errorHandler, false);
	}

	private static boolean renameReference(UIComponentModel model, Locator oldLocator, Locator dependantLocator, String newName,
			Consumer<String> errorHandler, boolean inXml) {
		boolean changed = false;
		ITypes.Managers fields = ITypes.Connections.equals(oldLocator.getManager()) ? ITypes.Managers.connections : ITypes.Managers.sources;
		for (IUIField sf : model.getAllComponentNameAttributes(fields)) {
			if (sf.getValue() != null && sf.getValue().equals(oldLocator.getName())) {
				if (inXml) {
					renameInXml((UIComponentModel.UIFieldValue) sf, oldLocator.getName(), newName);
				}
				sf.setValue(newName);
				changed = true;
			}
		}
		for (IUIField scriptField : model.getComponentScripts()) {
			String script = scriptField.getValue().toString();
			String updated = renameInScript(oldLocator, dependantLocator, newName, script, errorHandler);
			if (!updated.equals(script)) {
				if (inXml) {
					UIComponentModel.UIFieldValue field = (UIComponentModel.UIFieldValue) scriptField;
					field.getXmlElement().setContent(XMLUtil.cdata(field.isXMLEncoded() ? StringEscapeUtils.escapeXml10(updated) : updated));
				}
				scriptField.setValue(updated);
				changed = true;
			}
		}
		return changed;
	}

	/** the name is the value of the attribute the field was read from, or the element's text or its nameref */
	private static void renameInXml(UIComponentModel.UIFieldValue field, String oldName, String newName) {
		Element element = field.getXmlElement();
		if (element != null && field.getXmlAttribute() != null && oldName.equals(element.getAttributeValue(field.getXmlAttribute()))) {
			element.setAttribute(field.getXmlAttribute(), newName);
		} else if (element != null && element.getChildren().isEmpty() && oldName.equals(element.getTextTrim())) {
			element.setText(newName);
		} else if (element != null && oldName.equals(element.getAttributeValue("nameref"))) {
			element.setAttribute("nameref", newName);
		} else {
			throw new IllegalStateException("Reference to " + oldName + " not found in the XML of field " + field.getName());
		}
	}

	private static String renameInScript(Locator referenceLocator, Locator dependantLocator, String newName, String script, Consumer<String> errorHandler) {
		try {
			IComponent component = ConfigManager.getInstance().getComponent(dependantLocator, IContext.defaultName);
			ScriptDependenciesResult result = APIExtender.getInstance().getGuessedDependencies(component, Arrays.asList(new String[] { script }));
			for (ScriptDependenciesDescriptor d : result.descriptors) {
				if (d.component.getLocator().toString().equalsIgnoreCase(referenceLocator.toString())) {
					String origString = d.methodString + buildParameterString(d.parameters) + ")";
					d.parameters[d.scan.position] = "\"" + newName + "\"";
					String replaceString = d.methodString + buildParameterString(d.parameters) + ")";
					script = script.replace(origString, replaceString);
				}
			}
		} catch (Exception e) {
			errorHandler.accept("Error renaming dependency in script: " + Errors.describe(e));
		}
		return script;
	}

	private static String buildParameterString(String[] parameters) {
		StringBuffer result = new StringBuffer();
		if (parameters != null) {
			for (int i = 0; i < parameters.length - 1; i++) {
				result.append(parameters[i] + ",");
			}
			result.append(parameters[parameters.length - 1]);
		}
		return result.toString();
	}

}

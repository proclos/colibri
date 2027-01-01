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

package com.proclos.colibriweb.modules.etl;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.colibriweb.system.config.ScopeProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jdom2.Element;
import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.editors.etl.EditComponent;
import com.proclos.colibriweb.editors.etl.FunctionProxy;
import com.proclos.colibriweb.editors.etl.IEditComponent;
import com.proclos.colibriweb.editors.etl.IFieldProxy;
import com.proclos.colibriweb.editors.etl.UIComponentModel;
import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Function;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("transformModule")
@ViewScoped
public class TransformModule extends ComponentModule<Transform> {

	private static final Logger log = LogManager.getLogger(TransformModule.class);

	@Inject
	Instance<TransformEditor> editorProvider;

	@Inject
	Instance<TransformList> listProvider;

	protected TransformEditor editor;
	protected TransformList list;

	@Dependent
	protected static class TransformList extends ComponentList<Transform> {

		@Override
		public Class<Transform> getEntityClass() {
			return Transform.class;
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.TRANSFORM;
		}

	}

	@Dependent
	protected static class TransformEditor extends ETLComponentEditor<Transform> {

		private class FunctionEditComponent extends EditComponent<FunctionProxy> {
			private Transform instance;

			public FunctionEditComponent(List<FunctionProxy> items, Integer minItems, Integer maxItems, Transform instance) {
				super(items, FunctionProxy.class, minItems, maxItems);
				this.setMayMove(true);
				this.instance = instance;
			}

			@Override
			public FunctionProxy create() {
				// --- check function name ---
				String newName = null;
				Set<String> names = new HashSet<String>();
				for (Function existing : instance.getFunctions()) {
					names.add(existing.getName());
				}
				for (int i = instance.getFunctions().size() + 1;; i++) {
					if (!names.contains("Function" + i)) {
						newName = "Function" + i;
						break;
					}
				}
				FunctionProxy item = super.create();
				createFunction(item, null, newName);
				return item;
			}

			protected Function createFunction(FunctionProxy item, String type, String newName) {
				Function function = new Function();
				function.setTransform(instance);
				instance.getFunctions().add(function);
				item.setFunction(function);
				List<TypeSelectItem> types = getAvailableTypes(function);
				if (type == null) {
					type = types.get(0).getValue().toString();
				}
				function.setType(type);
				UIFieldValue functionsField = analyzer.getUIFieldValueRoot().getChildOfType(ITypes.Functions);
				UIComponentModel functionAnalyzer = getFunctionAnalyzer(function, null);
				function.setFunctionField(functionAnalyzer.getRootComplexFieldValue());
				// adapt root field
				function.getFunctionField().getType().setName(ITypes.getComponentName(ITypes.Functions));
				function.getFunctionField().getType().getAttributes()
						.addAll(functionsField.getType().getChildren().get(ITypes.getComponentName(ITypes.Functions)).getAttributes());
				function.getFunctionField().setParent(functionsField);
				function.setAnalyzer(functionAnalyzer);
				functionsField.getChildren().add(function.getFunctionField());
				functionAnalyzer.initFields(function.getFunctionField(), true); // auto create needed root attributes
				item.setSelectionRoot(types.stream().map(t -> t.getValue().toString()).collect(Collectors.toList()));
				item.setSelection(type);
				item.init(function.getFunctionField(), () -> functionTypeChanged(item));
				function.setInEdit(true);
				function.setType(item.getSelection()); // apply initial selection to field via function
				function.setName(newName);
				return function;
			}

			public void functionTypeChanged(FunctionProxy item) {
				FunctionProxy newItem = createBefore(item);
				String type = item.getSelection();
				Function function = item.getFunction();
				createFunction(newItem, type, function.getName());
				getComponentController().create(item.getField().getParent(), newItem.getField());
				// sync inputs if possible for usability
				UIFieldValue oldInputsField = item.getField().getChildOfType("inputs");
				UIFieldValue newInputsField = newItem.getField().getChildOfType("inputs");
				int index = 0;
				if (oldInputsField != null && newInputsField != null) {
					for (UIFieldValue input : oldInputsField.getChildren()) {
						List<UIFieldValue> existingNewInputs = newInputsField.getChildrenOfType(input.getType().getName());
						UIFieldValue newInput = null;
						if (existingNewInputs.size() > index) {
							newInput = existingNewInputs.get(index);
						} else if (newInputsField.getEditComponent(input.getType()).canCreateNewItem()) {
							newInput = getComponentController().create(newInputsField, input.getType());
						}
						if (newInput != null) {
							newInput.setSelection(input.getSelection());
						}
						index++;
					}
				}
				getComponentController().delete(item.getField());
				PrimeFaces.current().ajax().update(getComponentController().getFullUpdate());
			}

			@Override
			public void delete(int index) {
				FunctionProxy item = getItems().get(index);
				super.delete(index);
				if (item != null) {
					item.getField().getParent().deleteChild(item.getField());
					instance.getFunctions().remove(item.getFunction());
				}
			}

			@Override
			public void moveUp(FunctionProxy item) {
				super.moveUp(item);
				UIComponentModel.UIFieldValue v = item.getField();
				v.getParent().moveUp(v);
			}

			@Override
			public void moveDown(FunctionProxy item) {
				super.moveDown(item);
				UIComponentModel.UIFieldValue v = item.getField();
				v.getParent().moveDown(v);
			}
		}

		private FunctionEditComponent functionEditComponent;

		@Override
		protected void processExtraComponents() {
			try {
				if (getAnalyzer().hasFunctions()) { // rebuild functions from xml
					getEntity().getFunctions().clear();
					List<FunctionProxy> list = new ArrayList<FunctionProxy>();
					functionEditComponent = new FunctionEditComponent(list, 0, Integer.MAX_VALUE, getEntity());
					UIComponentModel.UIFieldValue functionsField = getAnalyzer().getRootComplexFieldValue().getChildOfType(ITypes.Functions);
					Element functionsXML = XMLUtil.stringTojdom(getEntity().getComponentXML()).getChild(ITypes.Functions);
					if (functionsField != null && functionsXML != null) {
						List<UIComponentModel.UIFieldValue> functionFieldList = functionsField.getChildrenOfType(ITypes.getComponentName(ITypes.Functions));
						functionsField.getChildren().clear(); // we will readd full function info later
						functionsField.clearEditors(); // use proper FunctionProxyEditor from now on.
						for (int i = 0; i < functionFieldList.size(); i++) {
							UIComponentModel.UIFieldValue functionField = functionFieldList.get(i);
							if (functionField.isEnabled()) {
								Element functionXML = functionsXML.getChildren().get(i);
								Function f = new Function(); // create function with transform info, but use XML to generate fields...
								f.setName(functionField.getAttributes().get("name").getStringValue());
								f.setType(functionField.getAttributes().get("type").getStringValue());
								f.setTransform(getEntity());
								UIComponentModel functionAnalyzer = getFunctionAnalyzer(f, functionXML);
								f.setAnalyzer(functionAnalyzer);
								f.setFunctionField(functionAnalyzer.getRootComplexFieldValue());
								// function root field reconfigure
								f.getFunctionField().getType().setName(ITypes.getComponentName(ITypes.Functions));
								f.getFunctionField().getType().getAttributes().addAll(functionField.getType().getAttributes());
								f.getFunctionField().getAttributes().putAll(functionField.getAttributes()); // readd root attributes name and type
								f.getFunctionField().setParent(functionsField);
								getEntity().getFunctions().add(f);
								// remap to transform
								functionsField.getChildren().add(f.getFunctionField());
								// init proxy
								FunctionProxy p = new FunctionProxy(f,
										getAvailableTypes(f).stream().map(t -> t.getValue().toString()).collect(Collectors.toList()));
								p.init(f.getFunctionField(), () -> functionEditComponent.functionTypeChanged(p));
								list.add(p);
							}
						}
					}
				}
			} catch (Exception e) {
				error("Transform functions not completely read", e);
			}
		}

		@Override
		public IEditComponent<? extends IFieldProxy> getFunctionEditComponent() {
			return functionEditComponent;
		}

		// ---------------------------------------------------------------------

		@Override
		protected String getUniqueNameExpression() {
			return "(dType = " + ComponentTypes.EXTRACT + " or dType = " + ComponentTypes.TRANSFORM + ")";
		}

		private UIComponentModel getFunctionAnalyzer(Function f, Element xml) {
			UIComponentModel analyzer = f.getAnalyzer(); // try reuse
			try {
				if (analyzer == null) {
					if (f.getType() == null) {
						f.setType(getAvailableTypes(f).get(0).getValue().toString());
					}
					ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(f.getType(),
							ETLLocatorUtil.getManagerName(f.getdType(), false));
					analyzer = new UIComponentModel(ComponentFactory.loadClass(d.getClassName()),
							ETLLocatorUtil.getComponentTypeName(f.getdType()), false);
					analyzer.setController(componentController);
					if (xml != null) {
						f.setCode(analyzer.applyValues(xml));
					}
					analyzer.initModel(f.getCode() == null);
				}
			} catch (Exception e) {
				error(Messages.message("etl.update.failed"), e);
			}
			return analyzer;
		}

		public void validateFunctionName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
			Object oldValue = ((UIInput) component).getValue();
			String name = (String) obj;
			if (name != null) {
				name = name.toLowerCase().trim();
				checkInvalidCharacters(name);
			}
			if (oldValue != null) {
				oldValue = oldValue.toString().toLowerCase().trim();
			}
			Set<String> names = new HashSet<String>();
			for (Function f : getEntity().getFunctions()) {
				names.add(f.getName().toLowerCase());
			}
			names.remove(oldValue);
			names.add(name);
			if (names.size() < getEntity().getFunctions().size()) {
				throw new ValidatorException(createErrorMessage("Name already in use"));
			}

		}

		@Override
		protected void copyToEntity(Transform entity) {
			getEntity().copyOf(entity);
		}

		@Override
		public void setNewInstanceProperties() {
			super.setNewInstanceProperties();
			getInstance().setComponentXML("<transform/>");
		}

		@Override
		public List<ComponentOutput> getComponentTypedInputList() {
			List<ComponentOutput> inputs = super.getComponentTypedInputList();
			if (!inputs.isEmpty()) {
				Set<String> names = new HashSet<String>();
				for (ComponentOutput o : inputs) {
					names.add(o.getName());
				}
				for (Function f : getEntity().getFunctions()) {
					if (!names.contains(f.getName())) {
						ComponentOutput fo = new ComponentOutput();
						fo.setName(f.getName());
						String type = f.getOutputType();
						fo.setType(type);
						fo.setComponent(getEntity());
						inputs.add(fo);
					}
				}
				Collections.sort(inputs);
			}
			return inputs;
		}

		@Override
		public void updateDependencyNames(Locator oldLocator, Locator newLocator) {
			updateDependencyNames(getEntity(), oldLocator, newLocator);
			for (Function f : getEntity().getFunctions()) {
				updateDependencyNames(f, oldLocator, newLocator);
			}
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.TRANSFORM;
		}

		@Override
		public Class<Transform> getEntityClass() {
			return Transform.class;
		}

		@Override
		protected Transform provideShadowEntity(Transform entity) {
			return entity.shallowCopyOf(new Transform());
		}

		@Override
		protected void resetEditor() {
			functionEditComponent = null;
		}

		@Override
		public boolean hasPreviewPanel() {
			return true;
		}

		@Override
		public boolean hasMetadataPanel() {
			return false;
		}

		@Override
		public boolean isExecutable() {
			return false;
		}
	}

	@Override
	public ETLComponentEditor<Transform> getEditor() {
		if (editor == null) {
			editor = provideEditor();
		}
		return editor;
	}

	@Override
	public IModuleList<Transform> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), this.getClass());
	}

	@Override
	@PostConstruct
	public void init() {
		getList().initialize(getModuleConfig());
	}

	@Override
	public TransformEditor provideEditor() {
		TransformEditor editorInstance = editorProvider.get();
		editorInstance.setDeleteFunction((Long id) -> getList().delete(id));
		return editorInstance;
	}

}

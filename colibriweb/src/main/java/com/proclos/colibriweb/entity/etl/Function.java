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

package com.proclos.colibriweb.entity.etl;

import com.proclos.colibriweb.editors.etl.IUIField;
import com.proclos.colibriweb.editors.etl.UIComponentModel;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;

public class Function extends Component implements ICopyable<Function> {

	/**
	 * 
	 */
	private static final long serialVersionUID = 7243081273553458125L;

	private UIComponentModel.UIFieldValue functionField;
	private Transform transform;
	private boolean inEdit;
	private Connection connection;

	public Function() {
		setdType(ComponentTypes.FUNCTION);
	}

	public void setFunctionField(UIComponentModel.UIFieldValue functionField) {
		this.functionField = functionField;
		this.setId(functionField.getId());
	}

	@Override
	public String getDescription() {
		if (functionField != null) {
			IUIField a = functionField.getChildOfType("comment");
			return (a != null) ? (String) a.getValue() : null;
		} else {
			return super.getDescription();
		}
	}

	public UIComponentModel.UIFieldValue getFunctionField() {
		return functionField;
	}

	@Override
	public String getName() {
		if (functionField != null) {
			IUIField a = functionField.getAttributes().get("name");
			return (String) a.getValue();
		} else {
			return super.getName();
		}
	}

	public String getOutputType() {
		String type = String.class.getSimpleName();
		if (functionField != null) {
			UIComponentModel.UIFieldValue p = functionField.getChildOfType("parameters");
			if (p != null) {
				IUIField f = p.getChildOfType("type");
				if (f != null && f.getValue() != null) {
					type = f.getValue().toString().trim();
				}
			}
		}
		return type;
	}

	public Transform getTransform() {
		return transform;
	}

	@Override
	public String getType() {
		if (functionField != null) {
			IUIField a = functionField.getAttributes().get("type");
			return (String) a.getValue();
		} else {
			return super.getType();
		}
	}

	@Override
	public void setDescription(String description) {
		if (functionField != null) {
			UIComponentModel.UIFieldValue a = functionField.getChildOfType("comment");
			if (a == null) {
				a = functionField.getEditComponent(functionField.getType().getChildren().get("comment")).create().getField();
				functionField.getChildren().add(a);
			}
			a.setValue(description);
		}
		super.setDescription(description);
	}

	public void setInEdit(boolean inEdit) {
		this.inEdit = inEdit;
	}

	@Override
	public void setName(String name) {
		if (functionField != null) {
			IUIField a = functionField.getAttributes().get("name");
			a.setValue(name != null ? name.trim() : null);
		}
		super.setName(name != null ? name.trim() : null);
	}

	public void setTransform(Transform transform) {
		this.transform = transform;
	}

	@Override
	public void setType(String type) {
		if (functionField != null) {
			IUIField a = functionField.getAttributes().get("type");
			a.setValue(type);
		}
		super.setType(type);
	}

	public void toggleEdit() {
		this.inEdit = !this.inEdit;
	}

	@Override
	public Function copyOf() {
		return copyOf(new Function());
	}

	@Override
	public <S extends Function> S copyOf(S copy) {
		return super.copyOf(copy);
	}

	@Override
	public String getTypeLabel() {
		return getTypeLabel(ITypes.Functions);
	}

	@Override
	public Connection getConnection() {
		return connection;
	}

	@Override
	public void setConnection(Connection connection) {
		this.connection = connection;

	}

	@Override
	public Project getProject() {
		return getTransform().getProject();
	}

	@Override
	public Locator getLocator() {
		return ETLLocatorUtil.getLocator(getTransform()).add(ITypes.Functions).add(getName());
	}

}

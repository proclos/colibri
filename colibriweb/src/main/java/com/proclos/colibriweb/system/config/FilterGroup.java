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

package com.proclos.colibriweb.system.config;

import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import jakarta.faces.application.Application;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;

public abstract class FilterGroup<T> {

	public enum FilterModes {
		and, or
	}

	private JSFTypes jsfType;

	private String name;
	private String enabledExpression;
	private boolean dirty = false;
	private boolean active = true;
	private List<FilterDefinition> definitions;
	private List<SelectItem> availableValues;
	private boolean display = true;
	private FilterModes mode;
	private String field;

	protected SelectOneMenuListSelector<T> selector = null;

	public FilterGroup(String name, JSFTypes type, List<FilterDefinition> definitions) {
		setName(name);
		setJsfType(type);
		setDefinitions(definitions);
	}

	public boolean evaluateEnabledExpression() {
		if (!isEnabledExpressionSet()) {
			return false;
		}
		FacesContext ctx = FacesContext.getCurrentInstance();
		Application app = ctx.getApplication();
		Boolean enabled = app.evaluateExpressionGet(ctx, enabledExpression, Boolean.class);
		return enabled;
	}

	public List<SelectItem> getAvailableValues() {
		return availableValues;
	}

	public List<FilterDefinition> getDefinitions() {
		return definitions;
	}

	public List<FilterDefinition> getEffectiveFilters() {
		if (evaluateEnabledExpression()) {
			return getDefinitions();
		}
		return getEffectiveFilterValues();
	}

	public JSFTypes getJsfType() {
		return jsfType;
	}

	public String getName() {
		return name;
	}

	public abstract Object getValueForDefinition(String name);

	public boolean isActive() {
		return active;
	}

	public boolean isDirty() {
		return dirty;
	}

	public boolean isDisplay() {
		return display;
	}

	public boolean isEnabledExpressionSet() {
		return enabledExpression != null;
	}

	public void reset() {
		dirty = false;
	}

	public void setActive(boolean active) {
		dirty = (this.active != active);
		this.active = active;
	}

	public void setAvailableValues(List<SelectItem> availableValues) {
		this.availableValues = availableValues;
	}

	public void setDefinitions(List<FilterDefinition> definitions) {
		this.definitions = definitions;
		initAvailableValues(definitions);
	}

	public void setDisplay(boolean display) {
		this.display = display;
	}

	public void setEnabledExpression(String enabledExpression) {
		if (enabledExpression != null) {
			this.enabledExpression = enabledExpression;
		}
	}

	public void setJsfType(JSFTypes jsfType) {
		this.jsfType = jsfType;
	}

	public void setName(String name) {
		this.name = name;
	}

	public FilterModes getMode() {
		return mode;
	}

	public void setMode(FilterModes mode) {
		this.mode = mode;
	}

	protected <U> boolean checkDirty(U oldValue, U newValue) {
		if (oldValue == null && newValue == null) {
			return false;
		}
		if (oldValue == null || newValue == null) {
			return true;
		}
		return !oldValue.equals(newValue);
	}

	protected abstract List<FilterDefinition> getEffectiveFilterValues();

	protected abstract void initAvailableValues(List<FilterDefinition> definitions);

	protected <U> void setDirty(U oldValue, U newValue) {
		dirty = checkDirty(oldValue, newValue);
	}

	public String getField() {
		return field;
	}

	public void setField(String field) {
		this.field = field;
	}

	public enum JSFTypes {
		selectmanycheckbox, selectonemenu, selectoneradio, selectmanydate, nondisplay;
	}

	public Boolean isProperUI(String ui) {
		try {
			JSFTypes type = JSFTypes.valueOf(ui);
			switch (type) {
			case selectonemenu:
			case selectoneradio:
				if (JSFTypes.selectonemenu.equals(jsfType)) {
					return true;
				}
				if (JSFTypes.selectoneradio.equals(jsfType)) {
					return true;
				}
				return false;

			case selectmanydate:
			case selectmanycheckbox:
				if (JSFTypes.selectmanydate.equals(jsfType)) {
					return true;
				}
				if (JSFTypes.selectmanycheckbox.equals(jsfType)) {
					return true;
				}
				return false;
			default:
				return false;
			}
		} catch (Exception e) {
			// not a known UI kind
		}
		return false;
	}

	public SelectOneMenuListSelector<T> getSelector() {
		if (selector == null) {
			List<T> selectionRoot = new ArrayList<T>();
			for (SelectItem si : getAvailableValues()) {
				selectionRoot.add((T) si.getValue());
			}
			List<T> selectionList = new ArrayList<T>();
			selector = new SelectOneMenuListSelector<T>(selectionList, selectionRoot);
		}
		return selector;
	}

	public void setSelector(SelectOneMenuListSelector<T> selector) {
		this.selector = selector;
	}
}

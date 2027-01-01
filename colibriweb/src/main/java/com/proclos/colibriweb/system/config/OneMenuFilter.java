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

import jakarta.faces.model.SelectItem;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;

public class OneMenuFilter<T> extends FilterGroup<T> {
	public OneMenuFilter(String name, List<FilterDefinition> definitions) {
		super(name, JSFTypes.selectonemenu, definitions);
	}

	private String value;

	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		setDirty(this.value, value);
		this.value = value;
	}

	protected List<FilterDefinition> getEffectiveFilterValues() {
		if (evaluateEnabledExpression()) {
			return new ArrayList<FilterDefinition>(getDefinitions());
		}
		List<FilterDefinition> result = new ArrayList<FilterDefinition>();
		if (isActive() && value != null) {
			for (FilterDefinition d : getDefinitions()) {
				if (d.getName().equals(value.toString())) {
					result.add(d);
				}
			}
		}
		return result;
	}

	protected void initAvailableValues(List<FilterDefinition> definitions) {
		setAvailableValues(new ArrayList<SelectItem>());
		for (FilterDefinition d : definitions) {
			SelectItem i = new SelectItem(d.getName());
			if (d.getDefaultValue() != null && d.getDefaultValue().equalsIgnoreCase("true"))
				value = d.getName();
			getAvailableValues().add(i);
		}
	}

	public void reset() {
		super.reset();
		value = null;
	}

	public Object getValueForDefinition(String name) {
		if (value.toString().equals(name)) {
			return value;
		}
		return null;
	}

	public SelectOneMenuListSelector<T> getSelector() {
		if (selector == null) {
			selector = super.getSelector();
			selector.getSelectionList().add((T) getValue());
		}
		return selector;
	}
}

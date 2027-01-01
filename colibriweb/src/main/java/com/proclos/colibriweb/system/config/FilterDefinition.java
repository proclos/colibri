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

import jakarta.faces.application.Application;
import jakarta.faces.context.FacesContext;

public class FilterDefinition {

	private String name;

	private String defaultValue;

	private FilterCondition condition;

	public FilterCondition getCondition() {
		return condition;
	}

	public String getDefaultValue() {
		if (defaultValue != null) {
			FacesContext ctx = FacesContext.getCurrentInstance();
			Application app = ctx.getApplication();
			Object value = app.evaluateExpressionGet(ctx, defaultValue, Object.class);
			if (value != null) {
				return value.toString();
			}
		}
		return defaultValue;
	}

	public String getName() {
		return name;
	}

	public void setCondition(FilterCondition condition) {
		this.condition = condition;
	}

	public void setCondition(String definition, boolean isShortForm) {
		this.condition = new FilterCondition(definition, isShortForm);
	}

	public void setDefaultValue(String defaultValue) {
		this.defaultValue = defaultValue;
	}

	public void setName(String name) {
		this.name = name;
	}

}

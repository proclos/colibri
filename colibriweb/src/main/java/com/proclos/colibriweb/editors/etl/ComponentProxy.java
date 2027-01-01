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

import java.util.List;

import org.apache.commons.text.WordUtils;

import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.util.ETLLocatorUtil;

public class ComponentProxy extends ProxyItem<Component> {

	public ComponentProxy() {
		super();
	}

	public ComponentProxy(Component component, List<Component> available) {
		super(component, available);
	}

	public void setField(UIFieldValue field) {
		super.setField(field);
		if (field != null && getSelection() != null) {
			field.setValue(getSelection().getName());
		}
		if (field != null) {
			// this is used by attributes as selection callback
			field.setSelectCallback(() -> field.getRoot().resetDescendents());
			field.setAttributeFilter((IUIField f) -> acceptAttribute(f));
		}
	}

	public void init(UIFieldValue field, Runnable callback) {
		setField(field);
		// this is our own custom callback
		setSelectCallback(callback);
	}

	private Boolean acceptAttribute(IUIField field) {
		try {
			if ("format".equals(field.getName()) && !ETLLocatorUtil.isTreeSource(getSelection())) {
				return false;
			}
			return true;
		} catch (Exception e) {
			return true;
		}
	}

	public String getDisplayName() {
		return getSelection() != null ? WordUtils.capitalize(ETLLocatorUtil.getComponentTypeName(getSelection().getdType())) : "---";
	}

	@Override
	public String getDescription() {
		return getSelection() != null ? getSelection().getName() : "";
	}
}

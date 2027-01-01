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

import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;

public abstract class ProxyItem<T> extends SelectOneMenuListSelector<T> implements IFieldProxy {

	private UIFieldValue field;

	public ProxyItem() {
	}

	public ProxyItem(T component, List<T> available) {
		this.setSelectionRoot(available);
		this.setSelection(component);
	}

	public void setField(UIFieldValue field) {
		this.field = field;
	}

	@Override
	public UIFieldValue getField() {
		return field;
	}

}

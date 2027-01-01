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
import java.util.stream.Collectors;

import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.entity.etl.Function;

public class FunctionProxy extends ProxyItem<String> {

	private Function function;

	public FunctionProxy() {
		super();
	}

	public FunctionProxy(Function function, List<String> available) {
		super(function.getType(), available);
		this.function = function;
	}

	public void init(UIFieldValue field, Runnable callback) {
		setField(field);
		setSelectCallback(callback);
		field.getAttributes().get("type").setVisible(false); // special handling via edit component
		field.getAttributes().get("name").setVisible(false); // special handling via edit component
		field.setAttributeFilter((IUIField f) -> {
			return "type".equals(f.getName());
		}); // attributes of function node are handled on node itself
	}

	public void setFunction(Function function) {
		this.function = function;
	}

	public Function getFunction() {
		return function;
	}

	protected Integer getTreeUpdateSpan() {
		return 2; // parent treenode if set to match possible types
	}

	@Override
	public String getDescription() {
		return getFunction() != null ? getFunction().getName() + ", " + getFunction().getType() : "";
	}

	public List<String> completeText(String query) {
		String queryLowerCase = query.toLowerCase();
		List<String> list = getSelectionRoot();
		return list.stream().filter(t -> t.toLowerCase().startsWith(queryLowerCase)).collect(Collectors.toList());
	}

}

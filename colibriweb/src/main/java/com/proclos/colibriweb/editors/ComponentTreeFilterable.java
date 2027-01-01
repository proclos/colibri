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

package com.proclos.colibriweb.editors;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.util.ETLLocatorUtil;

public class ComponentTreeFilterable extends AbstractTreeFilterable<Component> {

	public ComponentTreeFilterable(Component component, boolean dependency) {
		super(component, dependency);
	}

	@Override
	public String getType() {
		return ETLLocatorUtil.getComponentTypeName(getComponent().getdType());
	}

}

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

package com.proclos.colibriweb.modules;

import com.proclos.colibriweb.system.config.ModuleConfig;

public interface IModule<T> {

	public IModuleList<T> getList();

	public IEntityController<T> getEditor();

	public ModuleConfig getModuleConfig();

	public void init();

	public default boolean isAdministrable() {
		return getModuleConfig().isAdministrable();
	}

	public default boolean isNavigable() {
		return getModuleConfig().isNavigable();
	}

	public default String create() {
		return getModuleConfig().getPath() + "/edit.xhtml?faces-redirect=true";
	}

	public default String open(Long id, boolean reinit) {
		if (reinit) {
			init();
		}
		return getModuleConfig().getPath() + "/edit.xhtml?id=" + id + "&faces-redirect=true";
	}

	public void takeScope();

	public default void clear() {
		// do nothing
	}

}

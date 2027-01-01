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

import java.util.HashMap;
import java.util.Map;

import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("moduleConfigProvider")
@SessionScoped
public class ModuleConfigProvider {

	@Inject
	private ScopeProvider scopeProvider;

	private Map<String, ModuleConfig> configMap = new HashMap<>();

	private String getKey(String scope, String name) {
		return scope + "." + name;
	}

	public ModuleConfig getModuleConfig(String scope, String name) {
		String key = getKey(scope, name);
		ModuleConfig config = configMap.get(key);
		if (config == null) {
			config = scopeProvider.buildModuleConfig(scope, name);
			configMap.put(key, config);
		}
		return config;
	}

	public ModuleConfig getModuleConfig(String scope, Class<?> clazz) {
		String name = clazz.getAnnotation(Named.class).value();
		return getModuleConfig(scope, name);
	}

}

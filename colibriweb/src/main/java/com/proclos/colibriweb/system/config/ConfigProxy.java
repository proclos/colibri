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

import java.util.LinkedHashMap;
import java.util.Map;

import org.jdom2.Element;

public class ConfigProxy {
	public Element element;
	public String name;
	public boolean navigable;
	public boolean administrable;
	public String permission;
	private Map<String, ConfigProxy> subModules = new LinkedHashMap<>();

	public Map<String, ConfigProxy> getSubModules() {
		return subModules;
	}

	public void setSubModules(Map<String, ConfigProxy> subModules) {
		this.subModules = subModules;
	}

	public String getModuleName() {
		return getModuleName(name);
	}

	public static String getModuleName(String name) {
		return name + "Module";
	}
}
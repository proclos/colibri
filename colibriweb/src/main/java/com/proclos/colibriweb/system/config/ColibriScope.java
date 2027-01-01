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

import java.util.Map;

import org.jdom2.Namespace;

public class ColibriScope {
	
	private String name;
	private Integer id;
	private boolean isDefault = false;
	private boolean enabled = false;
	private String guestModule;
	private String defaultModule;
	private String defaultTheme;
	private String landingPage;
	private String adminRole;
	private String customerAdminRole;
	private String userRole;
	private String guestRole;
	private String label;
	private Map<String,ConfigProxy> moduleConfig;
	private Namespace namespace;
	
	public String getName() {
		return name;
	}
	public void setName(String name) {
		this.name = name;
	}
	public boolean isDefault() {
		return isDefault;
	}
	public void setDefault(boolean isDefault) {
		this.isDefault = isDefault;
	}
	public String getDefaultModule() {
		return defaultModule;
	}
	public void setDefaultModule(String defaultModule) {
		this.defaultModule = defaultModule;
	}
	public String getGuestModule() {
		return guestModule;
	}
	public void setGuestModule(String guestModule) {
		this.guestModule = guestModule;
	}
	public String getDefaultTheme() {
		return defaultTheme;
	}
	public void setDefaultTheme(String defaultTheme) {
		this.defaultTheme = defaultTheme;
	}
	
	public String getAdminRole() {
		return adminRole;
	}
	public void setAdminRole(String adminRole) {
		this.adminRole = adminRole;
	}
	public String getLandingPage() {
		return landingPage;
	}
	public void setLandingPage(String landingPage) {
		this.landingPage = landingPage;
	}
	public String getLabel() {
		return label != null ? label : name;
	}
	public void setLabel(String label) {
		this.label = label;
	}
	public String getCustomerAdminRole() {
		return customerAdminRole;
	}
	public void setCustomerAdminRole(String customerAdminRole) {
		this.customerAdminRole = customerAdminRole;
	}
	public String getUserRole() {
		return userRole;
	}
	public void setUserRole(String userRole) {
		this.userRole = userRole;
	}
	public String getGuestRole() {
		return guestRole;
	}
	public void setGuestRole(String guestRole) {
		this.guestRole = guestRole;
	}
	
	@Override
	public String toString() {
		return getName();
	}
	
	public Namespace getNamespace() {
		return namespace;
	}
	public void setNamespace(Namespace namespace) {
		this.namespace = namespace;
	}
	public Map<String,ConfigProxy> getModuleConfig() {
		return moduleConfig;
	}
	public void setModuleConfig(Map<String,ConfigProxy> moduleConfig) {
		this.moduleConfig = moduleConfig;
	}
	public boolean isEnabled() {
		return enabled;
	}
	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}
	public Integer getId() {
		return id;
	}
	public void setId(Integer id) {
		this.id = id;
	}

}

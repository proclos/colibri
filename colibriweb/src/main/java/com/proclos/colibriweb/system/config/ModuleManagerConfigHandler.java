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

import java.io.IOException;
import java.io.Serializable;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.apache.commons.lang3.StringUtils;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.jdom2.input.DOMBuilder;
import org.apache.logging.log4j.LogManager;
import org.w3c.dom.Document;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;
import jakarta.servlet.ServletContext;

@Named
@ApplicationScoped
public class ModuleManagerConfigHandler implements Serializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = -5876913561608301000L;
	@ConfigProperty(name = "colibri.scopes.enabled", defaultValue = "")
	private String scopeRestriction;

	private String defaultScope;
	private Map<String, ColibriScope> scopeMap = new LinkedHashMap<>();

	public Map<String, ColibriScope> getScopeMap() {
		return scopeMap;
	}

	public String getDefaultScope() {
		return defaultScope;
	}

	private Map<String, ConfigProxy> collectModules(List<Element> models, Namespace namespace) {
		Map<String, ConfigProxy> moduleConfig = new LinkedHashMap<>();
		if (models != null) {
			for (Element model : models) {
				ConfigProxy proxy = new ConfigProxy();
				proxy.name = model.getAttributeValue("name");
				proxy.navigable = Boolean.parseBoolean(model.getAttributeValue("navigable", "false"));
				proxy.administrable = Boolean.parseBoolean(model.getAttributeValue("administrable", "false"));
				proxy.permission = model.getAttributeValue("permission");
				proxy.element = model;
				moduleConfig.put(proxy.getModuleName(), proxy);
				Element subModules = model.getChild("submodules", namespace);
				if (subModules != null) {
					Map<String, ConfigProxy> subModuleConfig = collectModules(subModules.getChildren("module", namespace), namespace);
					moduleConfig.putAll(subModuleConfig);
					proxy.setSubModules(subModuleConfig);
				}
			}
		}
		return moduleConfig;
	}

	public void loadConfiguration(List<String> moduleXmlResources, String xsdPath) throws ModuleConfigException {
		List<String> scopesEnabled = Arrays.asList(scopeRestriction.split(","));
		Collections.sort(moduleXmlResources);
		int id = 0;
		for (String moduleXmlPath : moduleXmlResources) {
			ConfigReader reader = new ConfigReader("Module", moduleXmlPath, xsdPath);
			Document serviceDocument = reader.getConfigDocument();
			org.jdom2.Document document = new DOMBuilder().build(serviceDocument);
			Element root = document.getRootElement();
			Namespace namespace = root.getNamespace();
			Element scope = root.getChild("scope", namespace);
			ColibriScope s = new ColibriScope();
			s.setName(scope.getAttributeValue("name"));
			s.setLabel(scope.getAttributeValue("label"));
			s.setDefault(scope.getAttributeValue("default", "false").equalsIgnoreCase(Boolean.TRUE.toString()));
			s.setDefaultModule(scope.getAttributeValue("defaultModule"));
			s.setGuestModule(scope.getAttributeValue("guestModule"));
			s.setDefaultTheme(scope.getAttributeValue("defaultTheme"));
			s.setLandingPage(scope.getAttributeValue("landingPage"));
			s.setAdminRole(scope.getAttributeValue("adminRole", ""));
			s.setUserRole(scope.getAttributeValue("userRole", ""));
			s.setGuestRole(scope.getAttributeValue("guestRole", ""));
			s.setCustomerAdminRole(scope.getAttributeValue("customerAdminRole", ""));
			s.setNamespace(namespace);
			s.setId(id++);
			LogManager.getLogger(ModuleManagerConfigHandler.class).info("Reading scope " + s.getName());
			Map<String, ConfigProxy> moduleConfig = collectModules(scope.getChildren("module", namespace), namespace);
			s.setModuleConfig(moduleConfig);
			if (StringUtils.isEmpty(scopeRestriction) || scopesEnabled.contains(s.getName().toLowerCase())) {
				LogManager.getLogger(ModuleManagerConfigHandler.class).info("Adding scope " + s.getName());
				scopeMap.put(s.getName(), s);
				s.setEnabled(true);
				if (s.isDefault()) {
					this.defaultScope = s.getName();
				}
				Element imports = root.getChild("imports", namespace);
				if (imports != null) {
					List<Element> importModules = imports.getChildren("import", namespace);
					for (Element importModule : importModules) {
						String externalScope = importModule.getAttributeValue("scope");
						String externalName = importModule.getAttributeValue("name");
						ConfigProxy proxy = scopeMap.get(externalScope).getModuleConfig().get(ConfigProxy.getModuleName(externalName));
						moduleConfig.put(proxy.getModuleName(), proxy);
						if (proxy.getSubModules() != null && !proxy.getSubModules().isEmpty()) {
							moduleConfig.putAll(proxy.getSubModules());
						}
					}
				}
			}
		}
	}

	private List<String> discoverModuleXmlResources(String modulesRoot) throws IOException {
		List<String> moduleResources = new ArrayList<>();
		Enumeration<URL> rootUrls = ModuleManagerConfigHandler.class.getClassLoader().getResources(modulesRoot);
		while (rootUrls.hasMoreElements()) {
			URL rootUrl = rootUrls.nextElement();
			if ("file".equals(rootUrl.getProtocol())) {
				Path rootPath;
				try {
					rootPath = Path.of(rootUrl.toURI());
				} catch (Exception e) {
					throw new IOException("Failed to resolve module root path", e);
				}
				try (var paths = Files.walk(rootPath)) {
					paths.filter(Files::isRegularFile)
							.filter(path -> path.getFileName().toString().equals("modules.xml"))
							.forEach(path -> moduleResources.add(modulesRoot + "/" + rootPath.relativize(path).toString().replace('\\', '/')));
				}
			} else if ("jar".equals(rootUrl.getProtocol())) {
				JarURLConnection connection = (JarURLConnection) rootUrl.openConnection();
				String prefix = connection.getEntryName();
				if (!prefix.endsWith("/")) {
					prefix = prefix + "/";
				}
				try (JarFile jarFile = connection.getJarFile()) {
					Enumeration<JarEntry> entries = jarFile.entries();
					while (entries.hasMoreElements()) {
						JarEntry entry = entries.nextElement();
						String name = entry.getName();
						if (!entry.isDirectory() && name.startsWith(prefix) && name.endsWith("/modules.xml")) {
							moduleResources.add(name);
						}
					}
				}
			}
		}
		return moduleResources;
	}

	public void readConfig(ServletContext ctx) throws ModuleConfigException {
		try {
			String modulesRoot = "META-INF/resources/WEB-INF/config/modules";
			String xsdPath = modulesRoot + "/modules.xsd";
			List<String> moduleResources = discoverModuleXmlResources(modulesRoot);
			loadConfiguration(moduleResources, xsdPath);
		} catch (Exception e) {
			throw new ModuleConfigException("Error reading module manager config", e);
		}
	}
}

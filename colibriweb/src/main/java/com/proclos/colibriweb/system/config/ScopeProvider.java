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

import java.util.ArrayList;
import java.util.List;

import org.jboss.logging.Logger;
import org.jdom2.Element;
import org.jdom2.Namespace;

import com.proclos.colibriweb.system.config.FilterGroup.FilterModes;

import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.faces.model.SelectItem;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.interceptor.Interceptor;
import jakarta.servlet.ServletContext;

@Unremovable
@Named("scopeProvider")
@ApplicationScoped
public class ScopeProvider {

	/**
	 * Scope ids for {@link #getScopeById(Integer)}. ModuleManagerConfigHandler numbers the scopes in the order of their
	 * files under WEB-INF/config/modules (01_etl, 02_kjub, 10_pad, 11_portal), before colibri.scopes.enabled filters
	 * them: the ids stay the same on every installation; a disabled scope's id finds nothing.
	 */
	public static final int ETL = 0;
	public static final int KJUB = 1;
	public static final int PAD = 2;
	public static final int PORTAL = 3;

	@Inject
	private ModuleManagerConfigHandler config;

	@Inject
	private Logger log;

	/**
	 * Reads the scopes before the other start-up observers (default priority): TaskController's database initialisation
	 * creates each scope's roles from them (ensureAvailableRoles); without this order, a fresh database got no roles at all
	 * (found on the new production, 2026-10-23).
	 */
	public void startup(@Observes @Priority(Interceptor.Priority.LIBRARY_BEFORE) StartupEvent ev, ServletContext context) {
		try {
			config.readConfig(context);
		} catch (ModuleConfigException e) {
			log.error(e.getMessage(), e);
		}
	}

	public List<ColibriScope> getAvailableScopes() {
		return new ArrayList<>(config.getScopeMap().values());
	}

	public ColibriScope getDefaultScope() {
		return config.getScopeMap().values().stream().filter(s -> s.isDefault()).findFirst().get();
	}

	public ColibriScope getScopeById(Integer id) {
		return config.getScopeMap().values().stream().filter(s -> s.getId().equals(id)).findFirst().get();
	}

	public ColibriScope getScopeByName(String name) {
		return config.getScopeMap().get(name);
	}

	/**
	 * The scope is enabled on this installation: its files are built in and {@code colibri.scopes.enabled} names it. What
	 * belongs to a scope but shows elsewhere (KJUB's portal settings and columns) asks this, e.g.
	 * {@code #{scopeProvider.isEnabled('portal')}}.
	 */
	public boolean isEnabled(String name) {
		return config.getScopeMap().containsKey(name);
	}

	public ModuleConfig buildModuleConfig(String scope, String name) {
		try {
			ColibriScope s = config.getScopeMap().get(scope);
			Element e = s.getModuleConfig().get(name).element;
			ModuleConfig moduleConfig = readModuleConfig(e, s);
			return moduleConfig;
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			return null;
		}
	}

	private void loadFilters(Element filterElement, ModuleConfig config, Namespace namespace) {
		config.getFilters().clear();
		if (filterElement == null) {
			return;
		}
		List<Element> filterGroups = filterElement.getChildren();
		for (Element g : filterGroups) {
			List<FilterDefinition> definitions = new ArrayList<FilterDefinition>();
			List<Element> filterItems = g.getChildren();
			String choiceField = g.getAttributeValue("field");
			for (Element i : filterItems) {
				FilterDefinition d = new FilterDefinition();
				d.setName(i.getAttributeValue("name"));
				String cDefinition = i.getChildTextNormalize("condition", namespace);
				Element condition = i.getChild("condition", namespace);
				if (condition != null) {
					boolean cShortNotation = i.getChild("condition", namespace).getAttributeValue("short", "true").equalsIgnoreCase("true");
					d.setCondition(cDefinition, cShortNotation);
				}
				d.setDefaultValue(i.getChildTextNormalize("default", namespace));
				definitions.add(d);
			}
			FilterGroup<?> filter = null;
			String enabledExpression = g.getAttributeValue("enabled");
			filter = new OneMenuFilter<String>(g.getAttributeValue("name"), definitions);
			filter.setMode(FilterModes.valueOf(g.getAttributeValue("mode", FilterModes.or.toString())));
			filter.setField(choiceField);
			filter.setEnabledExpression(enabledExpression);
			config.getFilters().add(filter);
		}
	}

	private void loadSorterValues(Element sorterElement, ModuleConfig config, Namespace namespace) {
		if (sorterElement == null) {
			return;
		}
		List<Element> sorterItems = sorterElement.getChildren();
		for (Element sorterItem : sorterItems) {
			if (sorterItem.getAttributeValue("enabled", "true").equalsIgnoreCase("true")) {
				SelectItem item = new SelectItem();
				item.setValue(sorterItem.getAttributeValue("name"));
				item.setLabel(sorterItem.getAttributeValue("label"));
				item.setDescription(sorterItem.getAttributeValue("mode"));
				config.getSorterValues().add(item);
			}
		}
	}

	public ModuleConfig readModuleConfig(Element model, ColibriScope s) {
		Namespace namespace = s.getNamespace();
		ModuleConfig config = new ModuleConfig();
		config.setScope(s);
		config.setModel(model);
		config.setNamespace(namespace);
		config.setName(model.getAttributeValue("name"));
		config.setLabel(model.getAttributeValue("label", config.getName()));
		config.setPath(model.getAttributeValue("path"));
		config.setMinSearchChars(Integer.parseInt(model.getAttributeValue("minSearchChars", "2")));
		config.setNavigable(model.getAttributeValue("navigable", "true").equalsIgnoreCase("true"));
		config.setAdministrable(model.getAttributeValue("administrable", "true").equalsIgnoreCase("true"));
		config.setEditor(model.getAttributeValue("editor"));
		loadFilters(model.getChild("filterDefinition", namespace), config, namespace);
		loadSorterValues(model.getChild("sorterDefinition", namespace), config, namespace);
		return config;
	}

	public List<ConfigProxy> getAdminstrableModulesConfig(String scope) {
		List<ConfigProxy> result = new ArrayList<>();
		for (ConfigProxy p : config.getScopeMap().get(scope).getModuleConfig().values()) {
			if (p.administrable) {
				result.add(p);
			}
		}
		return result;
	}

}

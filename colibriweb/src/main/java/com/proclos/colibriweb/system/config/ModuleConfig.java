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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.Namespace;

import com.proclos.colibriweb.util.EntityUtil;
import com.proclos.etl.core.util.NamingUtil;

import jakarta.faces.model.SelectItem;
import jakarta.persistence.EntityManager;

public class ModuleConfig {

	private static final Logger log = LogManager.getLogger(ModuleConfig.class);
	private Element model;
	private Namespace namespace;
	private ColibriScope scope;
	private String name;
	private String label;
	private boolean navigable = true;
	private boolean administrable = true;
	private int minSearchChars = 2;
	private String editor;
	private String path;
	private List<FilterGroup<?>> filters = new ArrayList<FilterGroup<?>>();
	private List<SelectItem> sorterValues = new ArrayList<SelectItem>();

	public List<FilterGroup<?>> getFilters() {
		return filters;
	}

	public String getLabel() {
		return label;
	}

	public int getMinSearchChars() {
		return minSearchChars;
	}

	public String getName() {
		return name;
	}

	public void setPath(String path) {
		this.path = path;
	}

	public String getPath() {
		StringBuilder sb = new StringBuilder("/");
		sb.append(getScope().getName().toUpperCase());
		sb.append("/");
		sb.append(path != null ? path : name.toLowerCase());
		return sb.toString();
	}

	public ColibriScope getScope() {
		return scope;
	}

	public List<SelectItem> getSorterValues() {
		return sorterValues;
	}

	public boolean isAdministrable() {
		return administrable;
	}

	public boolean isNavigable() {
		return navigable;
	}

	public void setAdministrable(boolean administrable) {
		this.administrable = administrable;
	}

	public void setFilters(List<FilterGroup<?>> filters) {
		this.filters = filters;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public void setMinSearchChars(int minSearchChars) {
		this.minSearchChars = minSearchChars;
	}

	public void setName(String name) {
		this.name = name;
	}

	public void setNavigable(boolean navigable) {
		this.navigable = navigable;
	}

	public void setScope(ColibriScope scope) {
		this.scope = scope;
	}

	public void setSorterValues(List<SelectItem> sorterValues) {
		this.sorterValues = sorterValues;
	}

	public void applyDynamicConditions(EntityManager manager, Class<?> entityClazz) {
		for (FilterGroup<?> fg : getFilters()) {
			try {
				if (fg.getField() != null) {
					List<Object> choices = null;
					if (fg.getField().contains(".")) {
						java.lang.reflect.Field f = EntityUtil.getInstance().getField(entityClazz, fg.getField().substring(0, fg.getField().lastIndexOf('.')));
						String field = fg.getField().substring(fg.getField().lastIndexOf('.') + 1);
						choices = manager.createQuery("select " + field + " from " + f.getType().getSimpleName() + " group by " + field + " order by " + field,
								Object.class).getResultList();
					} else {
						choices = manager.createQuery("select " + fg.getField() + " from " + entityClazz.getSimpleName() + " group by " + fg.getField()
								+ " order by " + fg.getField(), Object.class).getResultList();
					}
					for (Object choice : choices) {
						if (choice != null) {
							FilterDefinition d = new FilterDefinition();
							d.setName(choice.toString());
							if (choice instanceof String) {
								choice = NamingUtil.escapeValue(choice.toString());
							}
							FilterCondition c = FilterCondition.fromData(fg.getField() + " = " + choice);
							d.setCondition(c);
							fg.getDefinitions().add(d);
						}
					}
					fg.setField(null);
					fg.initAvailableValues(fg.getDefinitions());
				}
			} catch (Exception e) {
				log.warn("Dynamic filter conditions not applied: " + Errors.describe(e), e);
			}
		}
	}

	public Element getModel() {
		return model;
	}

	public void setModel(Element model) {
		this.model = model;
	}

	public Namespace getNamespace() {
		return namespace;
	}

	public void setNamespace(Namespace namespace) {
		this.namespace = namespace;
	}

	public String getEditor() {
		return editor;
	}

	public void setEditor(String editor) {
		this.editor = editor;
	}

	public FilterGroup<?> getFilterGroup(String name) {
		for (FilterGroup<?> fg : filters) {
			if (fg.getName().equalsIgnoreCase(name)) {
				return fg;
			}
		}
		return null;
	}

}

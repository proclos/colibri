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

package com.proclos.etl.components.common;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.PersistenceUtil;

public class JsonQuery {

	public class QueryTree {
		private String level;
		private List<String> fields;
		private QueryTree subquery;

		public String getLevel() {
			return level;
		}

		public void setLevel(String level) {
			this.level = level;
		}

		public List<String> getFields() {
			return fields;
		}

		public void setFields(List<String> fields) {
			this.fields = fields;
		}

		public QueryTree getSubquery() {
			return subquery;
		}

		public void setSubquery(QueryTree subquery) {
			this.subquery = subquery;
		}

		public List<String> getAllFields() {
			List<String> result = new ArrayList<String>();
			result.addAll(getFields());
			if (subquery != null) {
				result.addAll(subquery.getAllFields());
			}
			return result;
		}
	}

	/**
	 * set the level and the fields from the xml
	 * 
	 * @throws ConfigurationException
	 */

	public QueryTree parseQuery(Element query) throws ConfigurationException {
		if (query != null) {
			String level; // the path of the element in the xml file
			List<String> fields; // the fields needed to be read
			Element levelElement = query.getChild("level");
			if (levelElement != null)
				level = levelElement.getText();
			else
				throw new ConfigurationException("Element level should be specified");

			Element fieldsElement = query.getChild("fields");

			if (fieldsElement != null) {
				Element properties = fieldsElement.getChild("properties");
				List<Element> fieldsElements = properties.getChildren("field");
				if (fieldsElements.size() < 1) {
					throw new ConfigurationException("At least one field should specified");
				} else {
					fields = new ArrayList<String>();
					for (int i = 0; i < fieldsElements.size(); i++) {
						Element field = fieldsElements.get(i);
						fields.add(field.getText());
					}
				}
			} else {
				throw new ConfigurationException("At least one field should specified");
			}
			QueryTree result = new QueryTree();
			result.setLevel(level);
			result.setFields(fields);
			Element subquery = fieldsElement.getChild("subquery");
			if (subquery != null) {
				result.setSubquery(parseQuery(subquery));
			}
			return result;
		}
		return null;
	}

	public static Row getRowFromQuery(QueryTree queryTree, IAliasMap aliasMap) throws ComponentRuntimeException {
		List<String> inputRow = new ArrayList<String>();
		for (String field : queryTree.getAllFields())
			inputRow.add(field.replace(".", "_"));
		List<String> header = new ArrayList<String>(inputRow);
		Row result = PersistenceUtil.getColumnDefinition(aliasMap, header.toArray(new String[0]));
		result.setAliases(aliasMap);
		return result;
	}

	public static Element convert(Element element) {
		if (element != null) {
			if ("fields".equals(element.getName())) {
				wrapFieldChildren(element);
			}

			for (Element child : element.getChildren()) {
				convert(child);
			}
		}
		return element;
	}

	private static void wrapFieldChildren(Element fieldsElement) {
		List<Element> directFieldChildren = new java.util.ArrayList<>(fieldsElement.getChildren("field"));
		if (directFieldChildren.isEmpty()) {
			return;
		}

		Element propertiesElement = fieldsElement.getChild("properties");
		if (propertiesElement == null) {
			propertiesElement = new Element("properties");
			fieldsElement.addContent(0, propertiesElement);
		}

		for (Element field : directFieldChildren) {
			field.detach();
			propertiesElement.addContent(field);
		}
	}

}

/*
 * Copyright (C) 2008-2016 Jedox AG
 *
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

package com.proclos.etl.components.config.extract;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.util.NamingUtil;

/**
 * @author khaddadin
 *
 */
public class TableFilterConfig {

	public TableFilterConfig(boolean useBrackets, String quote, String notEquals, boolean isSalesforce) {
		this.useBrackets = useBrackets;
		this.quote = quote;
		this.notEquals = notEquals;
		this.isSalesforce = isSalesforce;
	}

	boolean useBrackets;
	String quote;
	String notEquals;
	boolean isSalesforce;

	private Object[] getFilters(Element filtersElement) throws ConfigurationException {
		if (filtersElement == null)
			return new Object[0];

		List<Element> filters = filtersElement.getChildren("filter");
		String[] filtersDef = new String[filters.size()];
		for (int i = 0; i < filters.size(); i++) {
			Element column = filters.get(i);
			String columnName = escape(column.getAttributeValue("name"));
			Element filter = column.getChild("condition");
			String operand = filter.getAttributeValue("operator");
			String filtervalue = filter.getAttributeValue("value", "");
			String escapedFiltervalue = NamingUtil.escapeValue(filtervalue);

			String aggregate = column.getAttributeValue("aggregate");
			if (aggregate != null) {
				aggregate = aggregate.toUpperCase();
				if (aggregate.endsWith("_DISTINCT")) {
					aggregate = aggregate.substring(0, aggregate.indexOf("_DISTINCT"));
					columnName = aggregate + "( DISTINCT " + columnName + ")";
				} else
					columnName = aggregate + "(" + columnName + ")";
			}

			boolean isNull = filtervalue.equalsIgnoreCase("null")
					|| (isSalesforce && (filtervalue.equalsIgnoreCase("true") || filtervalue.equalsIgnoreCase("false")));
			if (operand == null || filtervalue == null)
				throw new ConfigurationException("Error in Filter Expression");

			switch (operand) {
			case "Equals":
				filtersDef[i] = isNull(filtervalue) ? columnName + " IS NULL" : columnName + " = " + (isNull ? filtervalue : escapedFiltervalue); // "= null" is never true
				break;
			case "Not equals":
				filtersDef[i] = isNull(filtervalue) ? columnName + " IS NOT NULL" : columnName + " " + notEquals + " " + (isNull ? filtervalue : escapedFiltervalue);
				break;
			case "Less than":
				filtersDef[i] = columnName + " < " + escapedFiltervalue;
				break;
			case "Less or equal":
				filtersDef[i] = columnName + " <= " + escapedFiltervalue;
				break;
			case "Greater than":
				filtersDef[i] = columnName + " > " + escapedFiltervalue;
				break;
			case "Greater or equal":
				filtersDef[i] = columnName + " >= " + escapedFiltervalue;
				break;
			case "Like":
				filtersDef[i] = columnName + " LIKE " + escapedFiltervalue;
				break;
			case "IN":
				filtersDef[i] = columnName + " IN (" + filtervalue + ")";
				break;
			case "Not IN":
				filtersDef[i] = columnName + " NOT IN (" + filtervalue + ")";
				break;
			case "Is Null":
				if (!filtervalue.trim().isEmpty())
					throw new ConfigurationException("No filter value can be given with Is Null.");
				filtersDef[i] = columnName + " IS NULL";
				break;
			case "Is Not Null":
				if (!filtervalue.trim().isEmpty())
					throw new ConfigurationException("No filter value can be given with Is Not Null.");
				filtersDef[i] = columnName + " IS NOT NULL";
				break;

			default:
				throw new ConfigurationException("Operator " + operand + " not allowed.");
			}

			if (useBrackets) {
				filtersDef[i] = "(" + filtersDef[i] + ")";
			}

		}
		return filtersDef;
	}

	private boolean isNull(String value) {
		return !isSalesforce && value.equalsIgnoreCase("null");
	}

	private String escape(String name) {
		if (name.equals("*"))
			return name;
		return NamingUtil.escape(name, quote);
	}

	private String evaluateFiltersLogic(String filtersLogic, int conditionsCount) throws ConfigurationException {
		if (filtersLogic == null || filtersLogic.isEmpty()) {
			return null;
		}
		filtersLogic = filtersLogic.trim().toUpperCase();
		if (filtersLogic.isEmpty()) {
			return null;
		}
		if (!filtersLogic.matches("(\\(|\\)|\\d|NOT|AND|OR|\\s)*")) {
			throw new ConfigurationException("Invalid filter logic \"" + filtersLogic + "\". Valid symbols are only: [0-9] ( ) AND OR NOT");
		}
		if (!filtersLogic.matches(".*\\d.*"))
			throw new ConfigurationException("Filter logic \"" + filtersLogic + "\" does not contain any row index");
		if (conditionsCount == 0)
			throw new ConfigurationException("Filterlogic is given but no conditions exist.");

		filtersLogic = " " + filtersLogic;
		Pattern p = Pattern.compile("\\d+");
		Matcher m = p.matcher(filtersLogic);
		String result = filtersLogic;

		while (m.find()) {
			int index = Integer.parseInt(m.group());
			if (index < 1 || index > conditionsCount) // counted from 1
				throw new ConfigurationException("Invalid row index " + index + " in filter logic \"" + filtersLogic + "\"");
			result = result.replaceFirst("[\\(\\)\\s]" + m.group(), Matcher.quoteReplacement(filtersLogic.charAt(m.start() - 1) + "%" + m.group() + "$s"));
		}
		return result;
	}

	public String getWhereClause(Element xml) throws ConfigurationException {

		Object[] conditions = getFilters(xml.getChild("filters"));

		String filterLogic = evaluateFiltersLogic(xml.getChildText("filterslogic"), conditions.length);
		if (filterLogic != null && !filterLogic.isEmpty() && conditions.length == 0) {
			throw new ConfigurationException("Filterlogic is given but no conditions exist.");
		}

		if ((filterLogic == null || filterLogic.isEmpty()) && conditions.length != 0) {
			// create default filter logic with AND
			filterLogic = "";
			for (int i = 0; i < conditions.length; i++) {
				filterLogic = filterLogic + "%" + (i + 1) + "$s" + ((i < conditions.length - 1) ? " AND " : "");
			}
		}

		if (conditions.length > 0)
			return " WHERE " + String.format(filterLogic, conditions);
		else
			return "";
	}

	public String getHavingClause(Element xml) throws ConfigurationException {

		Object[] conditions = getFilters(xml.getChild("havingFilters"));

		String filterLogic = evaluateFiltersLogic(xml.getChildText("havingFilterslogic"), conditions.length);
		if (filterLogic != null && !filterLogic.isEmpty() && conditions.length == 0) {
			throw new ConfigurationException("Filterlogic is given but no conditions exist.");
		}

		if ((filterLogic == null || filterLogic.isEmpty()) && conditions.length != 0) {
			// create default filter logic with AND
			filterLogic = "";
			for (int i = 0; i < conditions.length; i++) {
				filterLogic = filterLogic + "%" + (i + 1) + "$s" + ((i < conditions.length - 1) ? " AND " : "");
			}
		}

		if (conditions.length > 0)
			return " HAVING " + String.format(filterLogic, conditions);
		else
			return "";
	}

	public String getSorterClause(Element xml) throws ConfigurationException {
		Element sorter = xml.getChild("sorters");
		StringBuffer orderString = new StringBuffer();
		if (sorter != null) {
			orderString.append(" ORDER BY");
			List<Element> inputs = sorter.getChildren("sorter");
			for (int i = 0; i < inputs.size(); i++) {
				Element input = inputs.get(i);
				if (input != null) {
					String order = input.getAttributeValue("order", "asc").toUpperCase();
					if (!"none".equalsIgnoreCase(order)) {
						String columnName = escape(input.getAttributeValue("name"));
						orderString.append(" " + columnName + " " + order);
						orderString.append(",");
					}
				}
			}
			if (orderString.toString().endsWith(",")) {
				orderString.deleteCharAt(orderString.length() - 1);
			} else {
				return ""; // only "none"
			}
		}
		return orderString.toString();
	}

}

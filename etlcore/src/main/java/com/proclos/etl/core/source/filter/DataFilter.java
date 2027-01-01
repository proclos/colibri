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

package com.proclos.etl.core.source.filter;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.source.filter.Conditions.LogicalOperators;
import com.proclos.etl.core.source.filter.Conditions.Modes;
import com.proclos.etl.core.source.filter.RowFilter.Operators;
import com.proclos.etl.core.util.XMLUtil;

/**
 * A row filter given with a request for the data of a source (parameter {@link #PARAMETER}), in the syntax of the
 * filter of a view transform: {@code <filter type="and"><input nameref="column"><condition type="accept"
 * operator="equal" value="x"/></input></filter>}, without scripts.
 * <p>
 * The filter is always evaluated on the rows by the engine ({@link #toRowFilter()}). A relational source can in
 * addition ask for {@link #toSqlCondition()}: the part of the filter a database can evaluate in the same way, so
 * that it does not deliver rows the engine would drop anyway.
 */
public class DataFilter {

	/** name of the parameter that carries the filter of a data request */
	public static final String PARAMETER = "dataFilter";
	/** name of the parameter that asks for the number of rows instead of the rows */
	public static final String COUNT_PARAMETER = "dataCount";

	private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
	private static final Pattern RANGE = Pattern.compile("(\\[|\\()(-?\\d*\\.?\\d*),(-?\\d*\\.?\\d*)(\\]|\\))");
	private static final Pattern SQL_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

	private record Condition(Operators operator, String value, boolean accept, boolean ignoreCase) {
	}

	private record Input(String column, List<Condition> conditions) {
	}

	private final LogicalOperators combination;
	private final List<Input> inputs = new ArrayList<>();

	public DataFilter(String xml) throws ConfigurationException {
		Element filter;
		try {
			filter = XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			throw new ConfigurationException("Filter is not valid: " + Errors.describe(e), e);
		}
		try {
			combination = LogicalOperators.valueOf(filter.getAttributeValue("type", "AND").toUpperCase());
		} catch (IllegalArgumentException e) {
			throw new ConfigurationException("Filter type " + filter.getAttributeValue("type") + " is not defined. Use and, or.", e);
		}
		if (!filter.getChildren("script").isEmpty()) {
			throw new ConfigurationException("A script is not possible in the filter of a data request.");
		}
		for (Element input : filter.getChildren("input")) {
			String column = input.getAttributeValue("nameref");
			if (column == null || column.isBlank()) {
				throw new ConfigurationException("A filter condition needs a column.");
			}
			List<Condition> conditions = new ArrayList<>();
			for (Element c : input.getChildren("condition")) {
				String name = c.getAttributeValue("operator", Operators.like.toString());
				Operators operator;
				try {
					operator = Operators.valueOf(name);
				} catch (IllegalArgumentException e) {
					operator = null;
				}
				if (operator == null || operator == Operators.script || operator == Operators.inLevelRange) {
					throw new ConfigurationException("Filter operator " + name + " is not defined. Use equal, contains, like, inRange, inAlphaRange, isEmpty.");
				}
				String type = c.getAttributeValue("type", "accept").toLowerCase();
				if (!type.equals("accept") && !type.equals("deny")) {
					throw new ConfigurationException("Condition type " + type + " is not defined. Use accept, deny.");
				}
				// as in the filter of a transform: case is ignored unless the condition is a regular expression
				boolean ignoreCase = Boolean.parseBoolean(c.getAttributeValue("ignoreCase", String.valueOf(operator != Operators.like)));
				conditions.add(new Condition(operator, c.getAttributeValue("value"), type.equals("accept"), ignoreCase));
			}
			if (conditions.isEmpty()) {
				throw new ConfigurationException("Column " + column + " of the filter has no condition.");
			}
			inputs.add(new Input(column, conditions));
		}
		if (inputs.isEmpty()) {
			throw new ConfigurationException("The filter has no condition.");
		}
		toRowFilter(); // values that cannot be evaluated fail here, not while the data is read
	}

	/** The filter as the engine evaluates it on rows. */
	public RowFilter toRowFilter() throws ConfigurationException {
		RowFilter filter = new RowFilter(combination);
		for (Input input : inputs) {
			if (!input.conditions().get(0).accept()) { // only denying: everything else is accepted
				filter.getConditions().addCondition(Modes.ACCEPT.toString().toLowerCase(), new RegexEvaluator(".", false), input.column());
			}
			for (Condition c : input.conditions()) {
				IEvaluator evaluator = c.operator().getEvaluator(c.value(), c.ignoreCase());
				if (evaluator == null) {
					throw new ConfigurationException("Filter operator " + c.operator() + " is not defined.");
				}
				filter.getConditions().addCondition(c.accept() ? "accept" : "deny", evaluator, input.column());
			}
		}
		return filter;
	}

	/**
	 * A condition in SQL on the columns of the source's query that is true for every row the filter accepts, or
	 * null if there is none. It may be true for more rows: the engine evaluates the filter on what is delivered.
	 * <p>
	 * Only what every database evaluates like the engine is taken: numeric ranges, and equality with a number, of
	 * columns with a plain name, in a filter of type "and". Per column all accepting conditions have to be of that
	 * kind; denying conditions are left to the engine.
	 */
	public String toSqlCondition() {
		if (combination != LogicalOperators.AND) {
			return null;
		}
		List<String> columns = new ArrayList<>();
		for (Input input : inputs) {
			if (!SQL_NAME.matcher(input.column()).matches() || !input.conditions().get(0).accept()) {
				continue;
			}
			List<String> alternatives = new ArrayList<>();
			for (Condition c : input.conditions()) {
				if (!c.accept()) {
					continue;
				}
				String sql = toSql(input.column(), c);
				if (sql == null) {
					alternatives = null;
					break;
				}
				alternatives.add(sql);
			}
			if (alternatives != null && !alternatives.isEmpty()) {
				columns.add(alternatives.size() == 1 ? alternatives.get(0) : "(" + String.join(" or ", alternatives) + ")");
			}
		}
		return columns.isEmpty() ? null : String.join(" and ", columns);
	}

	private static String toSql(String column, Condition c) {
		if (c.value() == null) {
			return null;
		}
		if (c.operator() == Operators.equal && NUMBER.matcher(c.value()).matches()) {
			return column + " = '" + c.value() + "'";
		}
		if (c.operator() == Operators.inRange || c.operator() == Operators.between) {
			Matcher m = RANGE.matcher(c.value());
			if (m.matches() && (isNumber(m.group(2)) || isNumber(m.group(3)))) {
				List<String> bounds = new ArrayList<>();
				if (isNumber(m.group(2))) {
					bounds.add(column + (m.group(1).equals("[") ? " >= " : " > ") + m.group(2));
				} else if (!m.group(2).isEmpty()) {
					return null;
				}
				if (isNumber(m.group(3))) {
					bounds.add(column + (m.group(4).equals("]") ? " <= " : " < ") + m.group(3));
				} else if (!m.group(3).isEmpty()) {
					return null;
				}
				return bounds.size() == 1 ? bounds.get(0) : "(" + String.join(" and ", bounds) + ")";
			}
		}
		return null;
	}

	private static boolean isNumber(String text) {
		return NUMBER.matcher(text).matches();
	}

	/**
	 * The query of a relational source with the part of the filter the database can evaluate, or null if there is
	 * no such part.
	 */
	public String restrictQuery(String query) {
		String condition = toSqlCondition();
		if (condition == null || query == null) {
			return null;
		}
		String q = query.strip();
		while (q.endsWith(";")) {
			q = q.substring(0, q.length() - 1).strip();
		}
		return "select * from (" + q + ") data_filter_ where " + condition;
	}

}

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
package com.proclos.etl.components.extract;

import java.util.Locale;

import org.jdom2.Element;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * The {@code runReport} request body of a {@code GoogleAnalytics} extract's XML (GA4 Data API v1beta): dimensions,
 * metrics, the date range, filters, order, and the paging values set per page.
 */
public final class GA4ReportRequest {

	private static final JsonNodeFactory json = JsonNodeFactory.instance;

	private GA4ReportRequest() {
	}

	/** The request without {@code limit} and {@code offset}, which the paging sets. */
	public static ObjectNode of(Element xml) throws ComponentRuntimeException {
		ObjectNode request = json.objectNode();
		Element columns = xml.getChild("columns", xml.getNamespace());
		ArrayNode dimensions = request.putArray("dimensions");
		ArrayNode metrics = request.putArray("metrics");
		if (columns != null) {
			for (Element d : children(columns, "dimensions", "dimension")) {
				dimensions.addObject().put("name", d.getAttributeValue("name"));
			}
			for (Element m : children(columns, "metrics", "metric")) {
				metrics.addObject().put("name", m.getAttributeValue("name"));
			}
		}
		if (metrics.isEmpty()) {
			throw new ComponentRuntimeException("Google Analytics: at least one metric is needed");
		}
		ObjectNode range = request.putArray("dateRanges").addObject();
		range.put("startDate", text(xml, "startDate", "7daysAgo"));
		range.put("endDate", text(xml, "endDate", "today"));
		Element dimensionFilter = child(xml, "dimensionFilter");
		if (dimensionFilter != null) {
			request.set("dimensionFilter", expression(only(dimensionFilter)));
		}
		Element metricFilter = child(xml, "metricFilter");
		if (metricFilter != null) {
			request.set("metricFilter", expression(only(metricFilter)));
		}
		Element orderBys = child(xml, "orderBys");
		if (orderBys != null) {
			ArrayNode order = request.putArray("orderBys");
			for (Element o : orderBys.getChildren()) {
				order.add(orderBy(o));
			}
		}
		if ("true".equalsIgnoreCase(text(xml, "keepEmptyRows", "false"))) {
			request.put("keepEmptyRows", true);
		}
		String currency = text(xml, "currencyCode", null);
		if (currency != null) {
			request.put("currencyCode", currency);
		}
		request.put("returnPropertyQuota", true);
		return request;
	}

	private static Element child(Element e, String name) {
		return e.getChild(name, e.getNamespace());
	}

	private static java.util.List<Element> children(Element columns, String group, String name) {
		Element g = child(columns, group);
		return g == null ? java.util.List.of() : g.getChildren(name, g.getNamespace());
	}

	private static String text(Element xml, String name, String fallback) {
		String value = xml.getChildTextTrim(name, xml.getNamespace());
		return value == null || value.isEmpty() ? fallback : value;
	}

	private static Element only(Element holder) throws ComponentRuntimeException {
		if (holder.getChildren().size() != 1) {
			throw new ComponentRuntimeException("Google Analytics: " + holder.getName() + " needs exactly one of and, or, not, filter");
		}
		return holder.getChildren().get(0);
	}

	/** A FilterExpression: {@code and}, {@code or}, {@code not} or {@code filter}. */
	static ObjectNode expression(Element e) throws ComponentRuntimeException {
		ObjectNode result = json.objectNode();
		switch (e.getName()) {
		case "and":
		case "or": {
			ArrayNode expressions = result.putObject(e.getName() + "Group").putArray("expressions");
			for (Element c : e.getChildren()) {
				expressions.add(expression(c));
			}
			return result;
		}
		case "not":
			result.set("notExpression", expression(only(e)));
			return result;
		case "filter":
			result.set("filter", filter(e));
			return result;
		default:
			throw new ComponentRuntimeException("Google Analytics: unknown filter element " + e.getName());
		}
	}

	private static ObjectNode filter(Element e) throws ComponentRuntimeException {
		ObjectNode filter = json.objectNode();
		filter.put("fieldName", e.getAttributeValue("field"));
		Element f = only(e);
		switch (f.getName()) {
		case "string": {
			ObjectNode s = filter.putObject("stringFilter");
			s.put("matchType", constant(f.getAttributeValue("match", "exact")));
			s.put("value", f.getText());
			caseSensitive(f, s);
			break;
		}
		case "inList": {
			ObjectNode s = filter.putObject("inListFilter");
			ArrayNode values = s.putArray("values");
			for (Element v : f.getChildren()) {
				values.add(v.getText());
			}
			caseSensitive(f, s);
			break;
		}
		case "numeric": {
			ObjectNode s = filter.putObject("numericFilter");
			s.put("operation", constant(f.getAttributeValue("operation", "equal")));
			s.set("value", number(f.getTextTrim()));
			break;
		}
		case "between": {
			ObjectNode s = filter.putObject("betweenFilter");
			s.set("fromValue", number(f.getAttributeValue("from")));
			s.set("toValue", number(f.getAttributeValue("to")));
			break;
		}
		case "empty":
			filter.putObject("emptyFilter");
			break;
		default:
			throw new ComponentRuntimeException("Google Analytics: unknown filter " + f.getName());
		}
		return filter;
	}

	private static void caseSensitive(Element f, ObjectNode s) {
		if ("true".equalsIgnoreCase(f.getAttributeValue("caseSensitive"))) {
			s.put("caseSensitive", true);
		}
	}

	/** {@code beginsWith} → {@code BEGINS_WITH}, {@code lessThanOrEqual} → {@code LESS_THAN_OR_EQUAL}. */
	static String constant(String camel) {
		return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
	}

	/** A NumericValue: int64Value for whole numbers, doubleValue otherwise. */
	static ObjectNode number(String text) throws ComponentRuntimeException {
		if (text == null || text.isBlank()) {
			throw new ComponentRuntimeException("Google Analytics: a numeric filter needs a value");
		}
		ObjectNode value = json.objectNode();
		try {
			value.put("int64Value", String.valueOf(Long.parseLong(text.trim())));
		} catch (NumberFormatException e) {
			try {
				value.put("doubleValue", Double.parseDouble(text.trim()));
			} catch (NumberFormatException e2) {
				throw new ComponentRuntimeException("Google Analytics: not a number in a numeric filter: " + text);
			}
		}
		return value;
	}

	private static ObjectNode orderBy(Element o) throws ComponentRuntimeException {
		ObjectNode order = json.objectNode();
		String dimension = o.getAttributeValue("dimension");
		String metric = o.getAttributeValue("metric");
		if (dimension != null) {
			order.putObject("dimension").put("dimensionName", dimension);
		} else if (metric != null) {
			order.putObject("metric").put("metricName", metric);
		} else {
			throw new ComponentRuntimeException("Google Analytics: orderBy needs dimension or metric");
		}
		if ("true".equalsIgnoreCase(o.getAttributeValue("desc"))) {
			order.put("desc", true);
		}
		return order;
	}
}

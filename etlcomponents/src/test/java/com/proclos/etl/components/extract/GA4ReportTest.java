package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.StringReader;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.components.connection.GA4Client;
import com.proclos.etl.components.connection.GA4TestClients;

/** The request of a GoogleAnalytics extract's XML and the paging over the answers (recorded GA4 answer shapes). */
class GA4ReportTest {

	private static final ObjectMapper mapper = new ObjectMapper();

	static Element xml(String text) throws Exception {
		return new SAXBuilder().build(new StringReader(text)).getRootElement();
	}

	@Test
	void theRequestOfTheXml() throws Exception {
		ObjectNode r = GA4ReportRequest.of(xml("""
				<extract name="Visits" type="GoogleAnalytics">
				  <connection nameref="GA" />
				  <property>123</property>
				  <startDate>30daysAgo</startDate>
				  <endDate>yesterday</endDate>
				  <columns>
				    <dimensions><dimension name="date" /><dimension name="country" /></dimensions>
				    <metrics><metric name="sessions" /></metrics>
				  </columns>
				  <dimensionFilter>
				    <and>
				      <filter field="country"><inList><value>Austria</value><value>Germany</value></inList></filter>
				      <not><filter field="deviceCategory"><string match="beginsWith" caseSensitive="true">tab</string></filter></not>
				    </and>
				  </dimensionFilter>
				  <metricFilter><filter field="sessions"><numeric operation="greaterThanOrEqual">10</numeric></filter></metricFilter>
				  <orderBys><orderBy dimension="date" /><orderBy metric="sessions" desc="true" /></orderBys>
				  <keepEmptyRows>true</keepEmptyRows>
				  <currencyCode>EUR</currencyCode>
				</extract>"""));
		assertEquals(mapper.readTree("""
				{"dimensions":[{"name":"date"},{"name":"country"}],"metrics":[{"name":"sessions"}],
				 "dateRanges":[{"startDate":"30daysAgo","endDate":"yesterday"}],
				 "dimensionFilter":{"andGroup":{"expressions":[
				   {"filter":{"fieldName":"country","inListFilter":{"values":["Austria","Germany"]}}},
				   {"notExpression":{"filter":{"fieldName":"deviceCategory","stringFilter":{"matchType":"BEGINS_WITH","value":"tab","caseSensitive":true}}}}]}},
				 "metricFilter":{"filter":{"fieldName":"sessions","numericFilter":{"operation":"GREATER_THAN_OR_EQUAL","value":{"int64Value":"10"}}}},
				 "orderBys":[{"dimension":{"dimensionName":"date"}},{"metric":{"metricName":"sessions"},"desc":true}],
				 "keepEmptyRows":true,"currencyCode":"EUR","returnPropertyQuota":true}"""), r);
	}

	@Test
	void defaultsAndOtherFilters() throws Exception {
		ObjectNode r = GA4ReportRequest.of(xml("""
				<extract name="E" type="GoogleAnalytics"><connection nameref="GA" />
				  <columns><metrics><metric name="activeUsers" /></metrics></columns>
				  <metricFilter><or>
				    <filter field="activeUsers"><between from="1" to="2.5" /></filter>
				    <filter field="activeUsers"><empty /></filter>
				  </or></metricFilter>
				</extract>"""));
		assertEquals("7daysAgo", r.at("/dateRanges/0/startDate").asText());
		assertEquals("today", r.at("/dateRanges/0/endDate").asText());
		assertEquals(0, r.get("dimensions").size());
		assertEquals("1", r.at("/metricFilter/orGroup/expressions/0/filter/betweenFilter/fromValue/int64Value").asText());
		assertEquals(2.5, r.at("/metricFilter/orGroup/expressions/0/filter/betweenFilter/toValue/doubleValue").asDouble());
		assertEquals(true, r.at("/metricFilter/orGroup/expressions/1/filter/emptyFilter").isObject());
	}

	@Test
	void aMetricIsNeeded() {
		assertThrows(ComponentRuntimeException.class, () -> GA4ReportRequest.of(xml("""
				<extract name="E" type="GoogleAnalytics"><columns><dimensions><dimension name="date" /></dimensions></columns></extract>""")));
	}

	static String page(int offset, int n, int rowCount) {
		StringBuilder rows = new StringBuilder();
		for (int i = 0; i < n; i++) {
			int v = offset + i;
			rows.append(i == 0 ? "" : ",").append("{\"dimensionValues\":[{\"value\":\"2026120").append(v % 10)
					.append("\"}],\"metricValues\":[{\"value\":\"").append(v).append("\"},{\"value\":\"").append(v).append(".5\"}]}");
		}
		return """
				{"dimensionHeaders":[{"name":"date"}],
				 "metricHeaders":[{"name":"sessions","type":"TYPE_INTEGER"},{"name":"totalRevenue","type":"TYPE_CURRENCY"}],
				 "rows":[%s],"rowCount":%d,"metadata":{"currencyCode":"EUR"},
				 "propertyQuota":{"tokensPerDay":{"consumed":10,"remaining":199990}}}""".formatted(rows, rowCount);
	}

	static List<Object[]> readAll(GAExtract.GAProcessor p) throws Exception {
		List<Object[]> out = new ArrayList<>();
		p.initialize();
		Row r;
		while ((r = p.next()) != null) {
			out.add(new Object[] { r.getColumn(0).getValue(), r.getColumn(1).getValue(), r.getColumn(2).getValue() });
		}
		return out;
	}

	@Test
	void pagesUntilTheRowCount() throws Exception {
		Deque<String> answers = new ArrayDeque<>(List.of(page(0, 2, 5), page(2, 2, 5), page(4, 1, 5)));
		List<String> requests = new ArrayList<>();
		GA4Client client = GA4TestClients.answering(answers, requests);
		ObjectNode request = GA4ReportRequest.of(xml("<extract name=\"E\" type=\"GoogleAnalytics\"><columns><metrics><metric name=\"sessions\" /></metrics></columns></extract>"));
		List<Object[]> rows = readAll(new GAExtract.GAProcessor(client, "1", request, 0, 2));
		assertEquals(5, rows.size());
		assertEquals(3, requests.size());
		assertEquals(4L, rows.get(4)[1]);
		assertEquals(4.5, rows.get(4)[2]);
		assertEquals("20261204", rows.get(4)[0]);
		assertEquals("\"offset\":2,\"limit\":2", requests.get(1).replaceAll(".*(\"offset\":\\d+,\"limit\":\\d+).*", "$1"));
	}

	@Test
	void theLimitEndsIt() throws Exception {
		Deque<String> answers = new ArrayDeque<>(List.of(page(0, 2, 100), page(2, 1, 100)));
		List<String> requests = new ArrayList<>();
		GA4Client client = GA4TestClients.answering(answers, requests);
		ObjectNode request = GA4ReportRequest.of(xml("<extract name=\"E\" type=\"GoogleAnalytics\"><columns><metrics><metric name=\"sessions\" /></metrics></columns></extract>"));
		assertEquals(3, readAll(new GAExtract.GAProcessor(client, "1", request, 3, 2)).size());
		assertEquals(2, requests.size());
		assertEquals("\"offset\":2,\"limit\":1", requests.get(1).replaceAll(".*(\"offset\":\\d+,\"limit\":\\d+).*", "$1"));
	}

	@Test
	void anEmptyReportHasItsColumns() throws Exception {
		Deque<String> answers = new ArrayDeque<>(List.of("""
				{"dimensionHeaders":[{"name":"date"}],"metricHeaders":[{"name":"sessions","type":"TYPE_INTEGER"}],"metadata":{}}"""));
		GA4Client client = GA4TestClients.answering(answers, new ArrayList<>());
		ObjectNode request = GA4ReportRequest.of(xml("<extract name=\"E\" type=\"GoogleAnalytics\"><columns><metrics><metric name=\"sessions\" /></metrics></columns></extract>"));
		GAExtract.GAProcessor p = new GAExtract.GAProcessor(client, "1", request, 0, 10);
		p.initialize();
		assertNull(p.next());
		assertEquals(2, p.current().getColumns().size());
	}

	@Test
	void metricValues() {
		assertEquals(Long.class, GAExtract.GAProcessor.type("TYPE_INTEGER"));
		assertEquals(Double.class, GAExtract.GAProcessor.type("TYPE_SECONDS"));
		assertEquals("(other)", GAExtract.GAProcessor.value("(other)", Long.class));
		assertNull(GAExtract.GAProcessor.value("", Double.class));
	}
}

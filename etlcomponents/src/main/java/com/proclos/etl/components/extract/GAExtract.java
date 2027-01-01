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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.components.connection.GA4Client;
import com.proclos.etl.components.connection.GAConnection;

/**
 * A GA4 report ({@code runReport} of the Analytics Data API): one row per combination of the dimensions, the metrics
 * typed by their header. Reads page after page until the report's {@code rowCount} or the extract's limit.
 */
public class GAExtract extends TableSource implements IExtract {

	private static final Logger log = LogManager.getLogger(GAExtract.class);

	/** The most rows per request the API returns. */
	static final int MAX_PAGE = 250000;
	/** The page size: the maximum; a test sets a small one by the system property to page over few rows live. */
	static int pageSize() {
		return Math.max(1, Math.min(MAX_PAGE, Integer.getInteger("colibri.etl.ga.pageSize", MAX_PAGE)));
	}
	static final int DEFAULT_LIMIT = 10000;

	/** Reads the pages; separate from the extract so that it can be tested with a stub client. */
	static class GAProcessor extends Processor {
		private final GA4Client client;
		private final String property;
		private final ObjectNode request;
		private final long max;
		private final int pageSize;
		private Row row;
		private JsonNode page;
		private int inPage = 0;
		private long read = 0;
		private long rowCount = -1;
		private int dimCount;
		private Class<?>[] metricTypes;

		GAProcessor(GA4Client client, String property, ObjectNode request, long max, int pageSize) {
			this.client = client;
			this.property = property;
			this.request = request;
			this.max = max;
			this.pageSize = pageSize;
		}

		private JsonNode fetch(long offset) throws ComponentRuntimeException {
			long remaining = max > 0 ? max - offset : Long.MAX_VALUE;
			request.put("offset", offset);
			request.put("limit", Math.min(pageSize, remaining));
			JsonNode answer = client.runReport(property, request);
			warnings(answer, offset == 0);
			return answer;
		}

		private void warnings(JsonNode answer, boolean first) {
			JsonNode metadata = answer.path("metadata");
			if (first && metadata.path("subjectToThresholding").asBoolean(false)) {
				log.warn("Google Analytics: the report is subject to thresholding; rows with few users are left out");
			}
			if (first && metadata.has("samplingMetadatas")) {
				log.warn("Google Analytics: the report is sampled; its figures are estimates");
			}
			JsonNode quota = answer.path("propertyQuota");
			for (String bucket : new String[] { "tokensPerDay", "tokensPerHour", "tokensPerProjectPerHour" }) {
				JsonNode b = quota.path(bucket);
				long consumed = b.path("consumed").asLong(0), remaining = b.path("remaining").asLong(-1);
				if (remaining >= 0 && remaining < (consumed + remaining) / 10) {
					log.warn("Google Analytics: quota " + bucket + " of property " + property + " nearly used up: " + remaining + " tokens left");
				}
			}
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			page = fetch(0);
			rowCount = page.path("rowCount").asLong(0);
			row = new Row();
			JsonNode dimensionHeaders = page.path("dimensionHeaders");
			JsonNode metricHeaders = page.path("metricHeaders");
			if (dimensionHeaders.isMissingNode() && metricHeaders.isMissingNode()) {
				// no header in the answer: the requested names
				dimensionHeaders = request.path("dimensions");
				metricHeaders = request.path("metrics");
			}
			dimCount = dimensionHeaders.size();
			for (JsonNode d : dimensionHeaders) {
				Column c = new Column(d.path("name").asText());
				c.setValueType(String.class);
				row.addColumn(c);
			}
			metricTypes = new Class<?>[metricHeaders.size()];
			int i = 0;
			for (JsonNode m : metricHeaders) {
				metricTypes[i] = type(m.path("type").asText(""));
				Column c = new Column(m.path("name").asText());
				c.setValueType(metricTypes[i++]);
				row.addColumn(c);
			}
		}

		/** TYPE_INTEGER → Long, the other numeric types (float, currency, seconds, ...) → Double. */
		static Class<?> type(String metricType) {
			if (metricType.isEmpty()) {
				return String.class;
			}
			return "TYPE_INTEGER".equals(metricType) ? Long.class : Double.class;
		}

		static Object value(String text, Class<?> type) {
			if (text == null || text.isEmpty()) {
				return null;
			}
			try {
				if (type == Long.class) {
					return Long.valueOf(text);
				}
				if (type == Double.class) {
					return Double.valueOf(text);
				}
			} catch (NumberFormatException e) {
				// e.g. "(other)": kept as text
			}
			return text;
		}

		@Override
		protected boolean fillRow(Row r) throws Exception {
			if (max > 0 && read >= max) {
				return false;
			}
			JsonNode rows = page.path("rows");
			if (inPage >= rows.size()) {
				if (read >= rowCount || rows.size() == 0) {
					return false;
				}
				page = fetch(read);
				inPage = 0;
				rows = page.path("rows");
				if (rows.size() == 0) {
					return false;
				}
			}
			JsonNode data = rows.get(inPage++);
			JsonNode dims = data.path("dimensionValues");
			JsonNode metrics = data.path("metricValues");
			for (int i = 0; i < dimCount; i++) {
				row.getColumn(i).setValue(i < dims.size() ? dims.get(i).path("value").asText() : null);
			}
			for (int k = 0; k < metricTypes.length; k++) {
				row.getColumn(dimCount + k).setValue(k < metrics.size() ? value(metrics.get(k).path("value").asText(), metricTypes[k]) : null);
			}
			read++;
			return true;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void cleanUp() {
			page = null;
		}
	}

	public GAExtract() {
		setConfigurator(new TableSourceConfigurator());
	}

	@Override
	public GAConnection getConnection() throws ComponentRuntimeException {
		return (GAConnection) super.getConnection();
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		Element xml = getConfigurator().getXML();
		String property = xml.getChildTextTrim("property");
		if (property == null || property.isEmpty()) {
			property = getConnection().getProperty();
		}
		if (property == null) {
			throw new ComponentRuntimeException("Google Analytics: no property, neither in the extract nor in its connection");
		}
		String limitText = xml.getChildTextTrim("limit");
		long limit = limitText == null || limitText.isEmpty() ? DEFAULT_LIMIT : Long.parseLong(limitText);
		long max = size > 0 ? (limit > 0 ? Math.min(size, limit) : size) : limit;
		return initProcessor(new GAProcessor(getConnection().open(), property, GA4ReportRequest.of(xml), max, pageSize()), Facets.OUTPUT);
	}
}

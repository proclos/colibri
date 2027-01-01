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

package com.proclos.etl.components.connection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import com.fasterxml.jackson.databind.JsonNode;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.StringListProcessor;

/**
 * Google Analytics 4 through the Analytics Data API ({@link GA4Client}). The key is a service account's key or a
 * person's login key file; {@code property} is the default GA4 property of the extracts and of the metadata.
 */
public class GAConnection extends Component implements IConnection {

	public enum MetadataSelectors {
		dimension, metric
	}

	private String credentials;
	private String property;
	private GA4Client client = null;

	public GAConnection() {
		setConfigurator(new BasicConfigurator());
	}

	public BasicConfigurator getConfigurator() {
		return (BasicConfigurator) super.getConfigurator();
	}

	@Override
	public GA4Client open() throws ComponentRuntimeException {
		if (client == null) {
			client = GA4Client.of(credentials);
		}
		return client;
	}

	@Override
	public void close() {
		client = null;
	}

	/** The connection's GA4 property id, or null. */
	public String getProperty() {
		return property;
	}

	@Override
	public void setDriver(String driver) {
	}

	@Override
	public void setProtocol(String jdbc) {
	}

	@Override
	public String getEncoding() {
		return "UTF-8";
	}

	@Override
	public String getDatabase() {
		return property;
	}

	@Override
	public String getServerName() {
		return "GA4";
	}

	protected String getMetadataSelectorValues() {
		StringBuffer result = new StringBuffer();
		for (MetadataCriteria s : getMetadataCriterias())
			result.append(s.getName() + ",");
		result.deleteCharAt(result.length() - 1);
		return result.toString();
	}

	/** The dimensions or metrics of the property (a property given as metadata property, else the connection's). */
	private IProcessor getFields(MetadataSelectors selector, String forProperty) throws ComponentRuntimeException {
		JsonNode metadata = open().metadata(forProperty);
		boolean dimensions = selector == MetadataSelectors.dimension;
		List<String> header = dimensions ? Arrays.asList("Id", "Name", "Category", "Custom") : Arrays.asList("Id", "Name", "Category", "Type", "Custom");
		StringListProcessor p = new StringListProcessor(header);
		for (JsonNode field : metadata.path(dimensions ? "dimensions" : "metrics")) {
			List<String> row = new ArrayList<>();
			row.add(field.path("apiName").asText());
			row.add(field.path("uiName").asText());
			row.add(field.path("category").asText());
			if (!dimensions) {
				row.add(field.path("type").asText());
			}
			row.add(String.valueOf(field.path("customDefinition").asBoolean(false)));
			p.addData(row);
		}
		return initProcessor(p, Facets.OUTPUT);
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");
		MetadataSelectors sel;
		try {
			sel = MetadataSelectors.valueOf(selector);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Property 'selector' must be one of: " + getMetadataSelectorValues(), e);
		}
		return getFields(sel, properties.getProperty("property", property));
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		ArrayList<MetadataCriteria> criterias = new ArrayList<MetadataCriteria>();
		for (MetadataSelectors s : MetadataSelectors.values()) {
			MetadataCriteria c = new MetadataCriteria(s.toString());
			criterias.add(c);
		}
		return criterias.toArray(new MetadataCriteria[criterias.size()]);
	}

	@Override
	public MetadataCriteria getMetadataCriteria(String name) {
		for (MetadataCriteria c : getMetadataCriterias()) {
			if (c.getName().equals(name)) {
				return c;
			}
		}
		return null;
	}

	@Override
	public void keep(boolean keepOpen) {
	}

	protected void init() throws InitializationException {
		super.init();
		try {
			credentials = getConfigurator().getConfigValue("credentials", null, String.class, false, null);
			property = getConfigurator().getConfigValue("property", null, String.class, false, null);
			if (property != null && property.isBlank()) {
				property = null;
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	/** The key must give a token; with a property, the property's metadata must be readable (Viewer access). */
	public void test() throws ComponentRuntimeException {
		try {
			open().checkToken();
			if (property != null) {
				open().metadata(property);
			}
		} finally {
			close();
		}
	}
}

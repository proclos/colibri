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

import com.proclos.etl.components.config.extract.JsonTreeExtractConfigurator;
import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.io.InputStream;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IJsonConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public class JsonTreeExtract extends TreeSource implements IExtract {

	@SuppressWarnings("unused")
	private static final Logger log = LogManager.getLogger(JsonTreeExtract.class);

	private JsonNormalizer normalizer;

	public JsonTreeExtract() {
		setConfigurator(new JsonTreeExtractConfigurator());
	}

	public JsonTreeExtractConfigurator getConfigurator() {
		return (JsonTreeExtractConfigurator) super.getConfigurator();
	}

	public IJsonConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IJsonConnection))
			return (IJsonConnection) connection;
		throw new ComponentRuntimeException("Json connection is needed for extract " + getName() + ".");
	}

	/** Parses the document and closes it. */
	static JsonNode read(InputStream input) throws ComponentRuntimeException {
		try (InputStream document = input) {
			return new ObjectMapper().readTree(document);
		} catch (IOException e) {
			throw new ComponentRuntimeException("Json document could not be parsed: " + Errors.describe(e), e);
		}
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		setTreeManager(normalizer.normalize(read((InputStream) getConnection().open())));
		return initTreeProcessor(new TreeManagerProcessor(getTreeManager()), Facets.HIDDEN);
	}

	protected ConnectionManager getConnectionManager() {
		return (ConnectionManager) getManager(ITypes.Connections);
	}

	public void init() throws InitializationException {
		super.init();
		normalizer = getConfigurator().getNormalizer();
	}

}
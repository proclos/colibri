/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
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

package com.proclos.etl.components.extract;

import com.proclos.etl.components.common.JsonQuery;
import com.proclos.etl.components.common.JsonQuery.QueryTree;
import com.proclos.etl.components.config.extract.JsonExtractConfigurator;
import com.proclos.etl.components.connection.processor.JsonProcessor;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IJsonConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.PersistenceUtil;

public class JsonExtract extends TableSource implements IExtract {

	private QueryTree queryTree;

	public JsonExtract() {
		setConfigurator(new JsonExtractConfigurator());
		getConfigurator().setXmlConverter(JsonQuery::convert);
	}

	public JsonExtractConfigurator getConfigurator() {
		return (JsonExtractConfigurator) super.getConfigurator();
	}

	public IJsonConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IJsonConnection))
			return (IJsonConnection) connection;
		throw new ComponentRuntimeException("Json connection is needed for extract " + getName() + ".");
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new JsonProcessor(getConnection().open(), queryTree, getAliasMap(), getConnection().getFileEncoding(), size),
				Facets.OUTPUT);
		return processor;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row row = PersistenceUtil.getColumnDefinition(queryTree.getAllFields());
		row.setAliases(getAliasMap());
		return row;
	}

	public void init() throws InitializationException {
		super.init();
		queryTree = getConfigurator().getQueryTree();
		if (queryTree == null) {
			throw new InitializationException("No query defined.");
		}
	}

}

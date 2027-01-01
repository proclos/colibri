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

package com.proclos.etl.components.load;

import com.proclos.etl.core.util.Errors;

import java.util.Map;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.load.RelationalConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.persistence.PersistorDefinition.AggregateModes;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.Tuple;

public class RelationalLoad extends Load {

	private static final Logger log = LogManager.getLogger(RelationalLoad.class);
	private Map<String, UpdateModes> updateStrategy;
	private String tableName;
	private String schemaName;
	private boolean plainNames;
	private AggregateModes aggregateMode;

	public RelationalLoad() {
		setConfigurator(new RelationalConfigurator());
	}

	public RelationalConfigurator getConfigurator() {
		return (RelationalConfigurator) super.getConfigurator();
	}

	public IRelationalConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IRelationalConnection && !(connection instanceof IFileConnection)))
			return (IRelationalConnection) connection;
		throw new ComponentRuntimeException("Relational connection is needed for source " + getName() + ".");
	}

	public void executeLoad() {

		IProcessor processor = null;
		PersistorDefinition definition = null;
		log.info("Starting load " + getName() + " to table " + tableName);
		try {
			processor = getProcessor();
			Locator loc = getLocator().clone().reduce().add(tableName);
			loc.setUseContextAsDefaultSchema(false);
			loc.setPersistentSchema(schemaName);
			loc.setPersistentTable(tableName);
			definition = new PersistorDefinition();
			definition.setConnection(getConnection());
			definition.setLocator(loc);
			definition.setMode(getMode());
			definition.setPlain(plainNames);
			definition.setAggregateMode(aggregateMode);
			definition.setBulkSize(Integer.parseInt(getParameter("bulkSize", "10000")));
			definition.setLogging(true);
			// never keep relational load stores in the persistent store, since they are only used for the duration of the load
			definition.setTransientStore(true);
			definition.setId(getLocator().toString() + getContext().getName()); // we create our own datastore per context
			// check columns, if they match the processor
			for (String s : updateStrategy.keySet()) {
				if (!processor.current().containsColumn(s)) {
					getContext().fail(log, getName() + ": Column " + s + " is not part of underlying source. Aborting...", null);
					return;
				}
			}
			// set roles
			for (int i = 0; i < processor.current().size(); i++) {
				IColumn c = processor.current().getColumn(i);
				UpdateModes mode = updateStrategy.get(c.getName());
				if (mode != null) {
					if (mode.equals(UpdateModes.none)) {// not set exclicitly - determine mode via load mode
						definition.setRole(c.getName(), getDataPersistenceMode());
					} else
						definition.setRole(c.getName(), mode);
					// set datatype to double if needed
					switch (mode) {
					case sum:
						definition.setType(c.getName(), Double.class);
						break;
					case avg:
						definition.setType(c.getName(), Double.class);
						break;
					case count:
						definition.setType(c.getName(), Double.class);
						break;
					default:
					}
				} else {
					// if (!c.getName().equals(definition.getPrimaryKey()))
					definition.setRole(c.getName(), UpdateModes.first);
				}
			}
			Tuple<IStore, Boolean> storeStatus = processor.addPersistor(definition);
			if (storeStatus.getSecond()) {
				storeStatus.getFirst().populate(processor);
				storeStatus.getFirst().close();
			} else {
				getContext().fail(log, "Relational store for load " + getName() + " is currently written by another process. Aborting...", null);
			}
		} catch (Exception e) {
			// before, an exception without message (a NullPointerException) was not logged at all: the load looked successful
			getContext().fail(log, "Load " + getName() + " failed: " + Errors.describe(e).replaceAll("\n", " "), e);
		}
		log.info("Finished load " + getName());
	}

	public void init() throws InitializationException {
		try {
			super.init();
			updateStrategy = getConfigurator().getUpateStrategy();
			tableName = getConfigurator().getTableName();
			schemaName = getConfigurator().getSchemaName();
			plainNames = getConfigurator().usePlainNames();
			IRelationalConnection relConn = getConnection();
			if (schemaName == null || schemaName.isEmpty()) {
				schemaName = relConn.getDefaultSchema();
			}
			if (relConn.getPersistorClassName() == null) {
				String errorMsg = relConn.getServerName() + " connection " + getName() + " is not supported for writing.";
				if (relConn.getServerName().equals("GenericDB")) {
					errorMsg += " GenericDB connections are only supported for writing if they use a driver of one of the databases that are supported for writing.";
				}
				throw new ComponentRuntimeException(errorMsg);
			}
			aggregateMode = getConfigurator().getAggregationMode();
			// check if database connection supports Schemas
			if (schemaName != null && !schemaName.isEmpty() && !getConnection().isSchemaSupported()) {
				throw new InitializationException(
						"Schema cannot be set in load " + getName() + " for connection " + getConnection().getName() + ". It has to be set in the connection.");
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

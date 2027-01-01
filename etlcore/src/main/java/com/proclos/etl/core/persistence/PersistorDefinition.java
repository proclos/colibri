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

package com.proclos.etl.core.persistence;

import java.util.HashMap;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.RelationalNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.source.ISource;

/**
 * Definition class for {@link PersistentStore datastores}, which holds all information to configure writeable Datastores
 * 
 * @author Christian Schwarzinger
 *
 */
public class PersistorDefinition {

	public enum AggregateModes {
		none, bulk
	}

	private IRelationalConnection connection;
	private Locator locator;
	private Modes mode;
	private HashMap<String, UpdateModes> roles = new HashMap<String, UpdateModes>();
	private HashMap<String, Class<?>> types = new HashMap<String, Class<?>>();
	private AggregateModes aggregateMode = AggregateModes.none;
	private Row input = new Row();
	private Row definition;
	private Row keys;
	private Row toSet;
	private Row toKeep;
	private boolean isPlain = false;
	private ISource directSource;
	private int bulkSize = 10000;
	private boolean isLogging = false;
	private boolean transientStore = false;
	private String id;
	private String innerQuery;
	private boolean failSave = false;
	private boolean complete = true;
	private ConfigManager configManager;

	public PersistorDefinition() {
	}

	public PersistorDefinition(Locator locator, IRelationalConnection connection, String id, String innerQuery) {
		this.locator = locator;
		this.connection = connection;
		this.id = id;
		this.innerQuery = innerQuery;
		setMode(Modes.TEMPORARY);
		setTransientStore(true);
	}

	/**
	 * gets the connection for the Datastore to use
	 * 
	 * @return the connection
	 */
	public IRelationalConnection getConnection() {
		return connection;
	}

	/**
	 * sets the connection for the Datastore to use
	 * 
	 * @param connection the connection
	 */
	public void setConnection(IRelationalConnection connection) {
		this.connection = connection;
	}

	/**
	 * gets the locator of the Datastore.
	 * 
	 * @return the locator of the Datastore
	 */
	public Locator getLocator() {
		return locator;
	}

	/**
	 * gets the locator of the Datastore. The locator should have set a {{@link Locator#setPersistentSchema(String)}
	 * 
	 * @param locator the locator to use to identify and persist the datastore
	 */
	public void setLocator(Locator locator) {
		this.locator = locator;
	}

	/**
	 * gets the Write-Mode the Datastore should conform. This write mode performs as if writing in an olap cube to enable the synchronization of OLAP and relational storage.
	 * 
	 * @return the write mode
	 */
	public Modes getMode() {
		return mode;
	}

	/**
	 * sets the Write-mode the Datastore should conform. This write mode performs as if writing in an olap cube to enable the synchronization of OLAP and relational storage.
	 * 
	 * @param mode the write mode
	 */
	public void setMode(Modes mode) {
		this.mode = mode;
	}

	/**
	 * gets the mapping of column names to their roles in writing to the datastore.
	 * 
	 * @return the map of roles
	 */
	public HashMap<String, UpdateModes> getRoles() {
		return roles;
	}

	/**
	 * sets the mapping of column names to their roles in writing to the datastore.
	 * 
	 * @param roles the map of roles
	 */
	public void setRoles(HashMap<String, UpdateModes> roles) {
		this.roles = roles;
	}

	/**
	 * set the role of a column in writing to the datastore
	 * 
	 * @param name the name of the column
	 * @param role the role of this column to take
	 */
	public void setRole(String name, UpdateModes role) {
		getRoles().put(name, role);
	}

	/**
	 * gets the role of a column in writing to the datastore
	 * 
	 * @param name the name of the column to get its role
	 * @return the role
	 */
	public UpdateModes getRole(String name) {
		return getRoles().get(name);
	}

	/**
	 * set the data type of a column in writing to the datastore
	 * 
	 * @param name the name of the column
	 * @param type the data type of this column to take
	 */
	public void setType(String name, Class<?> type) {
		types.put(name, type);
	}

	/**
	 * gets the data type of a column in writing to the datastore
	 * 
	 * @param name the name of the column to get its role
	 * @return the type
	 */
	public Class<?> getType(String name) {
		return types.get(name);
	}

	/**
	 * determines if in naming of schema, table and columns the internal names should be taken as is (true) or if they should be escaped to avoid conflicts with reserved words and
	 * forbidden characters in the back-end.
	 * 
	 * @return true, if no escaping, false (default, recommended) otherwise
	 */
	public boolean isPlain() {
		return isPlain;
	}

	/**
	 * sets if in naming of schema, table and columns the internal names should be taken as is (true) or if they should be escaped to avoid conflicts with reserved words and forbidden
	 * characters in the back-end.
	 * 
	 * @return true, if no escaping, false (default, recommended) otherwise
	 */
	public void setPlain(boolean isPlain) {
		this.isPlain = isPlain;
	}

	/**
	 * determines if the datastore should perform aggregation, which takes more time but ensures the general sync of olap-cube data and the datastore.
	 * 
	 * @return true (default), if sync is to be guaranteed. false if data is just written in the store possible destroying the sync but faster.
	 */
	public boolean doAggregate() {
		// check if there is the required data for aggregation
		if (AggregateModes.none.equals(aggregateMode) || getKeys().size() == 0 || (getToSet().size() == 0 && getToKeep().size() == 0)) {
			return false;
		}
		return true;
	}

	/**
	 * determines if the datastore should contain an autogenerated primary key
	 * 
	 * @return true, if so
	 */
	/*
	 * public boolean doCreateKeyColumn() { return createKeyColumn; }
	 */

	/**
	 * sets the flag for the datastore to contain an auto-generated primary key
	 * 
	 * @param createKeyColumn the flag to set.
	 */
	/*
	 * public void setCreateKeyColumn(boolean createKeyColumn) { this.createKeyColumn = createKeyColumn; }
	 */

	/**
	 * gets the column definition (with their set column roles) as to used by the datastore
	 * 
	 * @return the column definition
	 */
	public Row getColumnDefinition() {
		if (definition == null) {
			definition = new Row();
			for (int i = 0; i < input.size(); i++) {
				IColumn c = input.getColumn(i);
				RelationalNode d = ColumnNodeFactory.getInstance().createRelationalNode(c.getName(), c);
				UpdateModes role = getRole(c.getName());
				Class<?> dataType = getType(c.getName());
				if (dataType != null)
					d.setValueType(dataType);
				if (role != null) {
					// convert update modes to column modes
					d.setRole(role);
				}
				// adapt for existing scale
				RelationalNode rc = input.getColumn(i, RelationalNode.class);
				if (rc != null) {
					d.setScale(rc.getScale());
				}
				definition.addColumn(d);
			}
		}
		return definition;
	}

	/**
	 * sets the input row from an underlying processor writing in this datastore.
	 * 
	 * @param input the input row from the processor
	 */
	public void setInput(Row input) {
		this.input = input;
	}

	public void clearInput() {
		this.input = null;
		if (definition != null) {
			for (RelationalNode c : definition.getColumns(RelationalNode.class)) {
				c.setInput(null);
			}
		}
	}

	/**
	 * gets all columns acting as keys in writing to the datastore
	 * 
	 * @return the key columns
	 */
	public Row getKeys() {
		if (keys == null) {
			keys = new Row();
			for (RelationalNode c : getColumnDefinition().getColumns(RelationalNode.class)) {
				UpdateModes role = c.getRole();
				switch (role) {
				case key:
					keys.addColumn(c);
					break;
				default:
					break;
				}
			}
		}
		return keys;
	}

	/**
	 * gets all columns, which are to be updated when writing in the datastore in mode update
	 * 
	 * @return all data columns to update
	 */
	public Row getToSet() {
		if (toSet == null) {
			toSet = new Row();
			for (RelationalNode c : getColumnDefinition().getColumns(RelationalNode.class)) {
				UpdateModes role = c.getRole();
				switch (role) {
				case sum:
					toSet.addColumn(c);
				case min:
					toSet.addColumn(c);
				case max:
					toSet.addColumn(c);
				case last:
					toSet.addColumn(c);
				case count:
					toSet.addColumn(c);
				case avg:
					toSet.addColumn(c);
				default:
					break;
				}
			}
		}
		return toSet;
	}

	/**
	 * gets all columns, which are to be updated when writing in the datastore in mode update
	 * 
	 * @return all data columns to update
	 */
	public Row getToKeep() {
		if (toKeep == null) {
			toKeep = new Row();
			for (RelationalNode c : getColumnDefinition().getColumns(RelationalNode.class)) {
				UpdateModes role = c.getRole();
				switch (role) {
				case first:
					toKeep.addColumn(c);
					break;
				default:
					break;
				}
			}
		}
		return toKeep;
	}

	/**
	 * gets the id of the datastore.
	 * 
	 * @return the datastore id, either taken from {@link #setId(String)} or {@link #setLocator(Locator)}
	 */
	public String getId() {
		return id != null ? id : getLocator().toString(); // TODO revisit this, see ticket 22690
	}

	public void setAggregateMode(AggregateModes aggregateMode) {
		this.aggregateMode = aggregateMode;
	}

	public AggregateModes getAggregateMode() {
		return aggregateMode;
	}

	/**
	 * @param childrenMaps the childrenMaps to set
	 */
	/*
	 * public void setChildrenMaps(HashMap<String, Map<String, IElement[]>> childrenMaps) { this.childrenMaps = childrenMaps; }
	 */

	/**
	 * @return the childrenMaps
	 */
	/*
	 * public HashMap<String, Map<String, IElement[]>> getChildrenMaps() { return childrenMaps; }
	 */

	/**
	 * gets the Source for direct access for Drillthrough
	 * 
	 * @return the locator of the Datastore
	 */
	public ISource getDirectSource() {
		return directSource;
	}

	/**
	 * sets the Source for a direct access for Drillthrough. If set the Datastore will not get persisted
	 * 
	 * @param locator the locator to use to identify and persist the datastore
	 */
	public void setDirectSource(ISource directSource) {
		this.directSource = directSource;
	}

	/*
	 * public String getPersistentName() { return getLocator().getPersistentName(); }
	 */

	public void setBulkSize(int bulkSize) {
		this.bulkSize = bulkSize;
	}

	public int getBulkSize() {
		return bulkSize;
	}

	public void setLogging(boolean isLogging) {
		this.isLogging = isLogging;
	}

	public boolean isLogging() {
		return isLogging;
	}

	public boolean isTransientStore() {
		return transientStore;
	}

	public void setTransientStore(boolean transientStore) {
		this.transientStore = transientStore;
	}

	public void setId(String id) {
		this.id = id;
	}

	public String getInnerQuery() {
		return innerQuery;
	}

	public boolean isFailSave() {
		return failSave;
	}

	public void setFailSave(boolean failSave) {
		this.failSave = failSave;
	}

	/** Whether all rows of the source were written; known when the write is committed, see {@link IStore#commit(boolean)}. */
	public boolean isComplete() {
		return complete;
	}

	public void setComplete(boolean complete) {
		this.complete = complete;
	}

	public ConfigManager getConfigManager() throws ConfigurationException {
		return configManager != null ? configManager : ConfigManager.getInstance();
	}

	public void setConfigManager(ConfigManager configManager) {
		this.configManager = configManager;
	}

}

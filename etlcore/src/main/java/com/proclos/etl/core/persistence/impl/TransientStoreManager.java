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

package com.proclos.etl.core.persistence.impl;

import java.util.Hashtable;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.persistence.IDatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.util.Tuple;

import org.apache.logging.log4j.LogManager;

public class TransientStoreManager implements IDatastoreManager {

	private Hashtable<String, IStore> lookup = new Hashtable<String, IStore>();
	private static final Logger log = LogManager.getLogger(TransientStoreManager.class);

	private String getKey(String key) {
		return key.toUpperCase();
	}

	protected void put(String key, IStore store) {
		lookup.put(getKey(key), store);
	}

	@Override
	public void add(IStore store) throws ComponentRuntimeException {
		put(getKey(store.getKey()), store);
	}

	@Override
	public IStore get(String locator) {
		return lookup.get(getKey(locator));
	}

	@Override
	public String[] getKeys() {
		return lookup.keySet().toArray(new String[lookup.keySet().size()]);
	}

	protected void checkChanges(Locator origDef, Locator newDef) throws ComponentRuntimeException {
		if (origDef != null) {
			if (origDef.getPersistentSchema() != null && !origDef.getPersistentSchema().equals(newDef.getPersistentSchema()))
				log.info("The persistence of " + newDef.toString() + " will change from schema " + origDef.getPersistentSchema() + " to "
						+ newDef.getPersistentSchema());
			if (origDef.getPersistentTable() != null && !origDef.getPersistentTable().equals(newDef.getPersistentTable()))
				log.info("The persistence of " + newDef.toString() + " will change from table " + origDef.getPersistentTable() + " to "
						+ newDef.getPersistentTable());
			// add check on connection object here, more generic sol
		}
	}

	/**
	 * Changes of the current Datastore parameters are checked against a given definition. Necessary to avoid errors if datastore values are overwritten An Info-Message is raised if
	 * parameters would change, could be enhanced to more generic message if needed
	 * 
	 * @param definition the datastore definition with the new values to be checked
	 * @throws ComponentRuntimeException
	 */
	protected void checkChanges(IStore store, Locator newDef) throws ComponentRuntimeException {
		Locator locator = null;
		if (store.hasDefinition()) {
			locator = store.getDefinition().getLocator();
		} else {
			locator = Locator.parse(store.getLocator());
			locator.setPersistentSchema(store.getSchemaName());
			locator.setPersistentTable(store.getTableName());
		}
		checkChanges(locator, newDef);
	}

	/**
	 * Keeps the existing store's schema and table names where the new definition differs from them only in case. Names
	 * are quoted, so a case change would write a second table and leave the old one behind (older stores have upper case
	 * names, newer ones their cube's case).
	 */
	protected void keepPersistentNames(IStore store, Locator newDef) throws ComponentRuntimeException {
		String schema = store.hasDefinition() ? store.getDefinition().getLocator().getPersistentSchema() : store.getSchemaName();
		String table = store.hasDefinition() ? store.getDefinition().getLocator().getPersistentTable() : store.getTableName();
		if (schema != null && !schema.equals(newDef.getPersistentSchema()) && schema.equalsIgnoreCase(newDef.getPersistentSchema()))
			newDef.setPersistentSchema(schema);
		if (table != null && !table.equals(newDef.getPersistentTable()) && table.equalsIgnoreCase(newDef.getPersistentTable()))
			newDef.setPersistentTable(table);
	}

	protected IStore createStore(PersistorDefinition definition) throws ComponentRuntimeException {
		TransientStore d = new TransientStore(definition);
		return d;
	}

	@Override
	public synchronized Tuple<IStore, Boolean> provide(PersistorDefinition definition, boolean writeable) throws ComponentRuntimeException {
		IStore d = get(definition.getId());
		// it does not exist. create it
		if (d == null) {
			d = createStore(definition);
			boolean isWriteable = writeable && definition.getDirectSource() == null;
			if (isWriteable) {
				d.setWriteable();
			}
			add(d);
			return new Tuple<IStore, Boolean>(d, isWriteable);
		}
		// it exists but maybe has different definition settings. update it.
		else {
			// test if we may write to the store. we may not write if the store is already set writeable by another process
			boolean isWriteable = writeable && !d.isWriteable() && definition.getDirectSource() == null;
			if (isWriteable) {
				keepPersistentNames(d, definition.getLocator());
				checkChanges(d, definition.getLocator());
				d.setDefinition(definition);
				d.setWriteable();
			} else {
				if (definition.getDirectSource() != null) { // update direct source definition to read from
					Locator org = Locator.parse(d.getConnector());
					Locator newLoc = definition.getDirectSource().getLocator();
					if (!org.toString().equals(newLoc.toString())) {
						log.info("Direct store for " + definition.getId() + " is changed from " + org.getName() + " to " + newLoc.getName());
						d.setDefinition(definition);
					}
				}
			}
			return new Tuple<IStore, Boolean>(d, isWriteable);
		}
	}

	@Override
	public void remove(IStore store) throws ComponentRuntimeException {
		lookup.remove(getKey(store.getKey()));
	}

}

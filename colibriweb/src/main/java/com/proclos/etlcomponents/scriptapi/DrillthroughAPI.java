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

package com.proclos.etlcomponents.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;

import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.system.ColibriStoreManager;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.DistributedDrillthroughDescriptor;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.scriptapi.ScriptAPI;
import com.proclos.etl.core.util.NamingUtil;

public class DrillthroughAPI extends ScriptAPI {

	public boolean isUsable(IComponent component) {
		return super.isUsable(component) && (component instanceof IJob);
	}

	public void clearDrillthroughData(String schema, String table) {
		try {
			IRelationalConnection rdc = InternalConnectionManager.getInstance().getDrillthroughConnectionInstance();
			try (Connection c = rdc.open(); Statement s = c.createStatement()) {
				schema = NamingUtil.escape(schema, rdc.getIdentifierQuote());
				table = NamingUtil.escape(table, rdc.getIdentifierQuote());
				int i = s.executeUpdate("delete from " + schema + "." + table);
				log.info("Removed " + i + " lines of drillthrough data.");
				c.commit();
			}
		} catch (Exception e) {
			fail("Unable to remove drillthrough data: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public void removeDrillthrough(String key) {
		IStore store = DatastoreManager.getInstance().get(key);
		if (store != null) {
			try {
				store.dropData();
				DatastoreManager.getInstance().remove(store);
			} catch (ComponentRuntimeException e) {
				fail("Unable to drop drillthrough data: " + Errors.describe(e), Errors.internal(e));
			}
		}
	}

	public void createDistributedStore(String key, String shardingDimension, String sourceIdAttribute) {
		try {
			ColibriStoreManager storeManager = (ColibriStoreManager) DatastoreManager.getInstance();
			StoreInfo store = (StoreInfo) storeManager.get(key);
			if (store == null) {
				store = new StoreInfo();
			}
			PersistorDefinition d = new PersistorDefinition();
			d.setLocator(Locator.parse(key)); // in the OLAP database's case, as the other stores
			d.setConnection(InternalConnectionManager.getInstance().getDrillthroughConnection()); // we use this just for connector calculation but will never use connection
			store.setDefinition(d); // just ensure store has definition, so that it will be saved properly in JobRunner postprocessing
			DistributedDrillthroughDescriptor desc = new DistributedDrillthroughDescriptor();
			desc.setSourceIdAttribute(sourceIdAttribute);
			desc.setShardingDimension(shardingDimension);
			store.setSqlQuery(desc.toXMLString());
			store.setDistributed(true);
			getComponentContext().getState().addStoresToClose(Arrays.asList(store)); // add to state to be saved
		} catch (Exception e) {
			fail("Error creating distributed store: " + Errors.describe(e), Errors.internal(e));
		}
	}

}

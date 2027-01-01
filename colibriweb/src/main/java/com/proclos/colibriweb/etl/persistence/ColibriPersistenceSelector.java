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

package com.proclos.colibriweb.etl.persistence;

import java.util.Arrays;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.persistence.IPersistenceSelector;
import com.proclos.etl.core.persistence.IStoreBackend;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.persistence.PersistorDefinition.AggregateModes;
import com.proclos.etl.core.persistence.generic.GenericBackend;
import com.proclos.etl.core.util.NamingUtil;

public class ColibriPersistenceSelector implements IPersistenceSelector {

	@Override
	public IStoreBackend select(PersistorDefinition definition) throws ComponentRuntimeException {
		if (definition.getDirectSource() == null && definition.getAggregateMode().equals(AggregateModes.none)
				&& "stream".equalsIgnoreCase(definition.getConnection().getConnectionParameters().getProperty(NamingUtil.internal("backend"), "gen"))
				&& "postgresql".equalsIgnoreCase(definition.getConnection().getServerName())
				&& Arrays.asList(Modes.CREATE, Modes.UPDATE, Modes.ADD, Modes.INSERT, Modes.TEMPORARY, Modes.FILL).contains(definition.getMode())
				&& definition.getBulkSize() > 1) {
			IStoreBackend streamBackend = new PgStreamingPersistence();
			streamBackend.setDefinition(definition);
			return streamBackend;
		}
		return new GenericBackend(definition);
	}

}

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

package com.proclos.etlcomponents.connection;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;

public class DrillthroughConnection extends DelegateConnection {

	@Override
	protected IRelationalConnection getDelegate() throws ConfigurationException {
		try {
			return InternalConnectionManager.getInstance().getDrillthroughConnectionInstance();
		} catch (ComponentRuntimeException e) {
			throw new ConfigurationException(e);
		}
	}

	@Override
	public String getDefaultSchema() {
		return getLocator().getRootName();
	}

	@Override
	public boolean hasTransientStore() {
		return false;
	}

}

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

package com.proclos.etl.core.persistence.generic;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.util.Errors;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.persistence.IPersistence;

/**
 * Allows the access to different persistence back-ends.
 * 
 * @author Christian Schwarzinger
 *
 */
public class PersistenceManager {

	PersistenceManager() {
	}

	/**
	 * gets the specific persistence implementation for a given back-end
	 * 
	 * @param connection the connection to the back-end
	 * @return the specific persistence back-end
	 * @throws ComponentRuntimeException
	 */
	public static IPersistence getPersistence(IRelationalConnection connection) throws ComponentRuntimeException {
		try {
			Class<?> adaptorClass = ComponentFactory.loadClass(connection.getPersistorClassName());
			IPersistence persistence = (IPersistence) adaptorClass.getDeclaredConstructor().newInstance();
			persistence.setConnection(connection);
			return persistence;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Loading data to Relational Database " + connection.getServerName() + " not supported:" + Errors.describe(e), e);
		}
	}

}

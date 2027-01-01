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

import com.proclos.etl.core.persistence.impl.TransientStoreManager;

/**
 * Manager class for {@link PersistentStore Datastores}. Enables to persist and retrieve Datastore definitions from disk.
 * 
 * @author Christian Schwarzinger
 *
 */
public class DatastoreManager {

	private static IDatastoreManager instance = new TransientStoreManager();

	/**
	 * gets this singleton manager instance
	 * 
	 * @return the manager instance
	 */
	public static final IDatastoreManager getInstance() {
		return instance;
	}

	public static final void setInstance(IDatastoreManager datastoreManager) {
		instance = datastoreManager;
	}

}

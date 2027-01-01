/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.core.config.persistence;

/**
 * @author afroehlich
 *
 */
public class ConfigPersistor {

	private static ConfigPersistor instance;
	private IConfigPersistence persistence = new MemoryConfigPersistence();
	private boolean isValid = true;

	public ConfigPersistor() {
	}

	public void setPersistence(IConfigPersistence persistence) {
		this.persistence = persistence;
	}

	public IConfigPersistence getPersistence() {
		return persistence;
	}

	/**
	 * gets the instance of this persistence backend.
	 * 
	 * @return this persistence backend
	 */
	public synchronized static ConfigPersistor getInstance() {
		if (instance == null) {
			instance = new ConfigPersistor();
		}
		return instance;
	}

	public void setValid(boolean isValid) {
		this.isValid = isValid;
	}

	public boolean isValid() {
		return isValid;
	}

}

/*
 * Copyright (C) 2008-2014 Jedox AG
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

package com.proclos.etl.core.config;

import org.jdom2.Element;

import com.proclos.etl.core.component.Locator;

public interface IConfigPersistence {

	/**
	 * loads the projects from the its persistence layer.
	 * 
	 * @return the loaded repository document or a new repository document if none exists.
	 * @throws Exception
	 */
	public abstract void load() throws Exception;

	/**
	 * saves/delete a certain project
	 * 
	 * @param projectName
	 * @param project
	 * @throws Exception
	 */
	public abstract void save(Locator loc, Element project) throws Exception;

	/**
	 * needed for olap persistence, with file it is always false
	 * 
	 * @return true only if olap persistence is used and the dimension etls does not exist
	 * @throws Exception
	 */

	public abstract void migrate(IConfigPersistence oldPersistence) throws Exception;

	public boolean needMigration();

}

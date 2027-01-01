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

package com.proclos.etl.core.config.transform;

import java.util.List;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;

/**
 * Common interface for all Pipeline Configurators. Bundles all functionality common to all Pipeline types.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface ITransformConfigurator {
	/**
	 * gets the ColumnManager, which holds the output column definition of the pipeline
	 * 
	 * @return the ColumnManager
	 */
	public Row getRow() throws ComponentRuntimeException;

	/**
	 * Gets all Sources, which are defined as data sources for the pipeline
	 * 
	 * @return A List of Sources.
	 * @throws ConfigurationException if the sources are faulty or non existent.
	 */
	public List<IComponent> getSources() throws ConfigurationException;

	/**
	 * Gets all Transformers, which are defined in the pipeline
	 * 
	 * @return A List of Transformations
	 * @throws ConfigurationException if the transformers are faulty or non existent
	 */
	public List<IComponent> getFunctions() throws ConfigurationException;

}

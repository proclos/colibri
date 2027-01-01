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

package com.proclos.etl.core.project;

import java.util.List;
import java.util.Map;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.Locator;

/**
 * Interface for a Project to implement. A project is a high level container for ETL-processes and may contain {@link com.proclos.etl.core.context.IContext Variables},
 * {@link com.proclos.etl.core.connection.IConnection Connections}, {@link com.proclos.etl.core.source.ISource Sources}, {@link com.proclos.etl.core.transform.ITransform
 * Pipelines}, {@link com.proclos.etl.core.load.ILoad Exports} and {@link com.proclos.etl.core.job.IJob Jobs}. A Project is self contained in the sense, that structurally it does
 * not depend on Components defined in other projects. However a Project may be dependent on other Projects in the sense that data-structures built by these other Projects in
 * external back-ends may be required.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IProject extends IComponent {

	/**
	 * Defines the state of the XML-Project declaration
	 * 
	 * @author Christian Schwarzinger
	 * @author Andreas Fröhlich
	 *
	 */
	public static enum Declaration {
		/**
		 * the XML declaration is complete and in a format ready for validation. No conversion needs to be done.
		 */
		strict,
		/**
		 * the XML declaration my be incomplete. Before validation a conversion to STRICT format is done.
		 */
		lazy
	}

	/**
	 * gets all model components (connections, extracts, transforms, loads, jobs)
	 * 
	 * @return a list of all model components
	 */
	public List<IComponent> getModelComponents();

	/**
	 * gets the dependencies of a component
	 * 
	 * @param qname            the qualified name of the component
	 * @param includeVariables
	 * @param mode             the dependency mode
	 * @return the map mapping a list of direct dependencies for each component involved.
	 */

	public List<String> getDirectDependencies(String qname, boolean includeVariables);

	public Map<String, List<String>> getAllDependencies(String qname, boolean includeVariables);

	/**
	 * gets the dependent components of a component
	 * 
	 * @param qname the qualified name of the component
	 * @param mode  the dependency mode
	 * @return the map mapping a list of direct dependent components for each component involved.
	 */
	public List<String> getDirectDependents(String qname, boolean includeVariables);

	public Map<String, List<String>> getAllDependents(String qname, boolean includeVariables);

	public List<Locator> initProjectComponents() throws ConfigurationException;

	/**
	 * Deletes all internal caches, so that all data is rebuilt on the next request.
	 * 
	 * @throws Exception
	 */
	public void invalidate() throws Exception;

}

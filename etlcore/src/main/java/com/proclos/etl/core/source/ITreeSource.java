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

package com.proclos.etl.core.source;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.joc.IDimension;

/**
 * Interface for all {@link com.proclos.etl.core.source.ISource Sources}, which are based an a tree representation. Implementing sources may be rendered an multiple View formats to
 * conform to the Row based source standard. Additionally operations on the entire tree are available.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface ITreeSource extends ISource {

	/**
	 * Generates the internal Tree representation.
	 * 
	 * @return the TreeManager given access to the Tree representation.
	 */
	public ITreeProcessor generate() throws ComponentRuntimeException;

	/**
	 * Generates the internal Tree representation. Internal callback mechanism. Do not call directly. Use Generate
	 * 
	 * @return the TreeManager given access to the Tree representation.
	 */
	public ITreeProcessor buildTree() throws ComponentRuntimeException;

	/**
	 * Returns a previously generated output (without re-generating it)
	 * 
	 * @return The TreeManager holding the Tree as generated in the last preceeding {@link #generate()} call.
	 */
	public IDimension getTreeManager();

	/**
	 * Gets a Processor for the rendering of the tree in a table based format.
	 * 
	 * @param view
	 *            the format the tree should be rendered.
	 * @param includeRoot
	 *            determines if the root node of the tree should be included in the rendering.
	 * @return the processor for the rendered tree.
	 */
	public IProcessor getProcessor(Views view) throws ComponentRuntimeException;

	/**
	 * gets the description of all attributes defined.
	 * 
	 * @return Row holding a Column for each attribute
	 */
	public Row getAttributes() throws ComponentRuntimeException;

	public void setPreserveTreeOnInvalidate(boolean preserveTreeOnInvalidate);

	public Row getOutputDescription(Views view) throws ComponentRuntimeException;

}

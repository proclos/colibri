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
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;

/**
 * Interface for the unification of table based and tree based sources. Tree based sources may be rendered in multiple table-equivalent classes. This is, what a view is responsible
 * for.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IView {

	/**
	 * The formats available to be rendered by a view
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum Views {
		/**
		 * Full Hierarchy
		 */
		FH,
		/**
		 * Full Hierarchy weighted
		 */
		FHW,
		/**
		 * Full Hierarchy weighted with Attributes on LevelNodes
		 */
		FHWA,
		/**
		 * Palo NC Format
		 */
		NCW,
		/**
		 * Palo NC Format with Attributes
		 */
		NCWA,
		/**
		 * Parent Child format
		 */
		PC,
		/**
		 * Parent Child Weighted
		 */
		PCW,
		/**
		 * Parent Child Weighted with Attributes
		 */
		PCWA,
		/**
		 * Parent Child Weighted with Attributes plus column Type
		 */
		PCWAT,
		/**
		 * Element Attribute format
		 */
		EA,
		/**
		 * Level Element Weight format
		 */
		LEW,
		/**
		 * Level Element Weight Type Attribute format
		 */
		LEWTA,
		/**
		 * Format not specified
		 */
		NONE;
	}

	/**
	 * gets the default processor for this view. Format is specified by configuration or native format
	 * 
	 * @return a processor on this view
	 * @throws ComponentRuntimeException
	 */
	public IProcessor getProcessor() throws ComponentRuntimeException;

	/**
	 * gets a processor for this view complying to the specified rendering format
	 * 
	 * @param view the view rendering format
	 * @return a processor on this view
	 * @throws ComponentRuntimeException
	 */
	public IProcessor getProcessor(Views view) throws ComponentRuntimeException;

	/**
	 * Determines if the underlying datasource is tree based. View formats may only be used, if this is true.
	 * 
	 * @return true, if so. False if backed by a table based source.
	 */
	public boolean isTreeBased();

	/**
	 * gets the underlying base source of this view
	 * 
	 * @return the underlying base source.
	 */
	public ISource getBaseSource();

	/**
	 * gets the tree representation of the source. Implicitly converts table sources to tree sources with the given format, if needed.
	 * 
	 * @param format the conversion format. Use NONE for no implicit conversion.
	 * @return the TreeManager holding the tree
	 * @throws ComponentRuntimeException
	 */
	public ITreeProcessor renderTree(IView.Views format) throws ComponentRuntimeException;

	public Views getFormat();

}

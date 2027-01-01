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

package com.proclos.etl.core.source.processor;

import java.util.List;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.Datastore;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.Tuple;

/**
 * Interface for Processors. A Processor is responsible for the processing the data provided by a {@link com.proclos.etl.core.source.ISource Source} or Pipeline. Data is made
 * accessible by a single {@link com.proclos.etl.core.node.Row} at every processing step. A Processor provides the possibility of adding Filters to ignore Rows with data conforming
 * to certain filter criteria. A Processor also is able to convert the character encoding of the delivered data.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IProcessor extends AutoCloseable {

	public static enum Facets {
		/**
		 * Usage as input processor: Number of rows are counted as input in execution monitoring
		 */
		INPUT,
		/**
		 * Hidden / internal usage: No rows are counted. But execution time is measured in execution monitoring
		 */
		HIDDEN,
		/**
		 * Usage as output processor: Number of rows are counted as input in execution monitoring
		 */
		OUTPUT,
		/**
		 * Processor is delivered and initialized by a connection. The component which reinitializes this processor becomes the new owner, since connections are not measured in execution
		 * monitoring
		 */
		CONNECTION
	}

	/**
	 * Gets the name of the processor, which by default should be the name of the underlying source.
	 * 
	 * @return the name of the processor.
	 */
	public String getName();

	/**
	 * Sets the number of rows, which are silently dropped before delivering the first row in processing. Default is 0. Rows dropped by filter operations are not counted.
	 * 
	 * @param start the number of rows to drop before delivering the first processing result.
	 */
	public void setFirstRow(int start);

	/**
	 * Sets the last row in processing. When this row is delivered the processor terminates further processing. Rows dropped by filter operations are not counted. The number of rows
	 * deliver a calculated by {@link #setLastRow(int)} - {@link #setFirstRow(int)}
	 * 
	 * @param end the number of the last row in processing.
	 */
	public void setLastRow(int end);

	/**
	 * gets the number of the first row in processing
	 * 
	 * @return the number of the first row
	 */
	public int getFirstRow();

	/**
	 * gets the number of the last row in processing
	 * 
	 * @return the number of the last row in processing
	 */
	public int getLastRow();

	/**
	 * Gets the current row. When the processor is initialized, this row does not contain any data before {@link #next()} is called.
	 * 
	 * @return the current row.
	 */
	public Row current() throws ComponentRuntimeException;

	/**
	 * Gets the next row of data from this processor.
	 * 
	 * @return the current row or null if the processor does not provide any more rows.
	 */
	public Row next() throws ComponentRuntimeException;

	/**
	 * Adds a Persistor to this Processor. A Persistor persists all data delivered by this processor to an external Datastore.
	 * 
	 * @param definition the definition of the external Datastore to create and persist to.
	 */
	public Tuple<IStore, Boolean> addPersistor(PersistorDefinition definition) throws ComponentRuntimeException;

	/**
	 * remove a Persistor to this Processor. This does not delete the table of the datastore but only the reference for it in the DatastoreManager.
	 * 
	 * @param definition the definition of the external Datastore to persist to.
	 * @throws ComponentRuntimeException
	 */
	public IStore removePersistor(Locator locator) throws ComponentRuntimeException;

	/**
	 * Closes the processor and disposes all underlying resources
	 */
	public void close();

	/**
	 * Runs the processor. This is useful when having set a Persistor via {@link #addPersistor(Datastore)} and there is no interest in the resulting data for further processing.
	 */
	public void run() throws ComponentRuntimeException;

	/**
	 * Gets the format description of this processors output. This is optional and has to supported by the underlying Source.
	 * 
	 * @return
	 */
	public Views getFormat();

	/**
	 * gets an IColumn holding the row-count of this processor in its value.
	 * 
	 * @return
	 */
	public IColumn getRowCountColumn();

	/**
	 * gets the previous processor (holding the input for this processor) in the processor chain.
	 * 
	 * @return the source processor or null, if this processor is the first in a chain.
	 */
	public IProcessor getSourceProcessor();

	/**
	 * gets the processor chain of all previous processors delivering data to this processor.
	 * 
	 * @return the processor chain.
	 */
	public List<IProcessor> getProcessorChain();

	/**
	 * Gets the component output specification as Row
	 * 
	 * @return the Row holding the output columns
	 */
	public Row getOutputDescription() throws ComponentRuntimeException;

	/**
	 * determines if this processor is finished and provides no more data.
	 * 
	 * @return true if finished
	 */
	public boolean isClosed();

	/**
	 * gets the number of accepted / processed rows by this processor
	 * 
	 * @return
	 */
	public int getRowsAccepted();

	public void setOwner(IComponent owner);

	public IComponent getOwner();

	public void setFacet(Facets facet);

	public Facets getFacet();

	public String getLogDisplayType();

	public void setLogBlockSize(int logBlockSize);

	public void setSourceProcessor(IProcessor sourceProcessor);

	public boolean isInitialized();

	public void initialize() throws ComponentRuntimeException;

	public List<String> getColumnValues(int index) throws ComponentRuntimeException;

}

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

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnectable;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Interface for all Sources to implement. A Source holds subset of data from a back-end (e.g. a relational database, a file, etc.), which is processed by a
 * {@link com.proclos.etl.core.source.processor.IProcessor Processor}. A Source typically specifies some sort of selection criteria in relation to back-end expressed by a query.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface ISource extends IComponent, IConnectable, IExecutable {

	public enum CacheTypes {
		none, memory, disk
	}

	/**
	 * Gets the AliasMap containing aliases for this source.
	 */
	public IAliasMap getAliasMap();

	/**
	 * Sets the AliasMap for this Source. Basically an AliasMap is a mapping of names to column numbers to be addressed by this names.
	 * 
	 * @param map the AliasMap.
	 */
	public void setAliasMap(IAliasMap map);

	/**
	 * Gets the Processor of this Source. The Processor processes all lines of data from this Source Row by Row in a unified manner.
	 * 
	 * @return the Processor giving access to the data held by the source.
	 */
	public IProcessor getProcessor() throws ComponentRuntimeException;

	/**
	 * Gets the Processor of this Source. The Processor processes 'size' lines of data from this Source Row by Row in a unified manner.
	 * 
	 * @param size the number of lines to be processed.
	 * @return the Processor giving access to the data held by the source.
	 */
	public IProcessor getProcessor(int size) throws ComponentRuntimeException;

	/**
	 * Determines if this source is cached internally or if the data is directly retrieved for an external back-end.
	 * 
	 * @return true if it is cached, false otherwise
	 */
	public boolean isCached();

	/**
	 * Overrides the default caching approach of this source.
	 * 
	 * @param isCached true if this Source should be cached. false if this Source should not be cached.
	 */
	public void setCaching(CacheTypes cacheType);

	/**
	 * Gets the format description of a Source.
	 * 
	 * @return the format description.
	 */
	public IView.Views getFormat();

	/**
	 * Deletes all internal caches, so that all data is rebuilt on the next request.
	 */
	public void invalidate();

	public CacheTypes getCacheType();

	public IStore getStore();

	public boolean hasOwnStore();

	public boolean isCachingExplicit();

	public void injectExternalStore(IStore store);

}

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

package com.proclos.etl.components.transform;

import com.proclos.etl.core.util.Errors;

import com.proclos.etl.components.config.transform.TableViewConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.etl.core.source.processor.FilterProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ListProcessorsProvider;
import com.proclos.etl.core.source.processor.UnionProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;

public class TableView extends TableSource implements ITransform {

	private String query = null;

	protected RowFilter getFilter() throws ComponentRuntimeException {
		try {
			return getConfigurator().getFilter(); // get fresh filter instance from XML
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		RowFilter filter = getFilter();
		// a sample is counted on the rows that match: the source is read until there are enough
		IProcessor processor = initProcessor(UnionProcessor.getInstance(new ListProcessorsProvider(getSourceManager().getProcessors(filter != null ? 0 : size))), Facets.INPUT);
		if (filter != null)
			processor = initProcessor(new FilterProcessor(processor, filter, null), Facets.OUTPUT);
		if (!isCached()) {// cschw: if cached lines will be limited by internal query
			processor.setFirstRow(getFirstRow());
			size = (size == 0) ? getLastRow() : size;
			processor.setLastRow(Math.min(getLastRow(), getFirstRow() + size));
		} else if (filter != null && size > 0) {
			processor.setLastRow(getFirstRow() + size);
		}
		return processor;
	}

	public TableView() {
		setConfigurator(new TableViewConfigurator());
	}

	public TableViewConfigurator getConfigurator() {
		return (TableViewConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	protected int getFirstRow() throws ComponentRuntimeException {
		try {
			int startLine = Math.max(Integer.parseInt(getParameter("start", "1")) - 1, 0);
			return startLine;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to parse number of start line in Transform " + getName() + ": " + Errors.describe(e), e);
		}
	}

	protected int getLastRow() throws ComponentRuntimeException {
		try {
			int lastLine = Integer.parseInt(getParameter("end", "0"));
			if (lastLine < getFirstRow() && lastLine != 0) {
				throw new ComponentRuntimeException("In Transform " + getName() + " end line number can be either 0 or smaller than start line.");
			} else {
				return (lastLine == 0) ? Integer.MAX_VALUE : lastLine;
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to parse number of end line: " + Errors.describe(e), e);
		}
	}

	protected String getQueryInternal() {
		return query;
	}

	protected void postInit() throws InitializationException {
		super.postInit();
		try {
			String sorter = getConfigurator().getSorter();
			if (!sorter.isEmpty()) { // have to build a view on top of a source
				// ensure internal storage.
				if (!isCached())
					setCaching(getDefaultCacheType());
				query = "select * from " + getLocator().getPersistentName() + sorter;
				query += (getLastRow() != Integer.MAX_VALUE && getLastRow() > 0) ? " LIMIT " + (getLastRow() - getFirstRow()) : "";
				if (getFirstRow() > 0)
					query += " OFFSET " + getFirstRow();
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}

	}

	public void init() throws InitializationException {
		super.init();
		try {
			SourceManager manager = new SourceManager();
			manager.addAll(getConfigurator().getSources());
			addManager(manager);
			getConfigurator().getFilter(); // just test if filter is OK. We need fresh instances per processor, because optimization needs to set row / column info
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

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
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.context.IContext.CacheReuse;
import com.proclos.etl.core.node.ColumnNode;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.util.NamingUtil;

public class LoopProcessor extends Processor {

	private static final Logger log = LogManager.getLogger(LoopProcessor.class);
	private IProcessor parameterProcessor;
	private boolean hasParameters = false;
	private SourceManager baseSources;
	private IContext parentContext;
	private Row row = new Row();
	private IContext contextToClean;
	private int size = 0;
	private boolean enableCrossContextCaching;
	private Row targetRow;

	public LoopProcessor(IProcessor parameterProcessor, SourceManager baseSources, int size, boolean enableCrossContextCaching, Row targetRow) {
		this.parameterProcessor = parameterProcessor;
		this.baseSources = baseSources;
		this.size = size;
		this.enableCrossContextCaching = enableCrossContextCaching;
		this.targetRow = targetRow;
	}

	protected void cleanUp() {
		if (contextToClean != null) {
			/*
			 * context details are added via Context.clear() now for (IProcessor p : contextToClean.getProcessorsByOwner(null)) { parentContext.registerProcessor(p); }
			 */
			contextToClean.clear();
		}
	}

	private boolean setParameters() throws ComponentRuntimeException {
		try {
			Row row = parameterProcessor.next();
			// clear / invalidate the source in its old context to clean up persistent structures
			cleanUp();
			if (row != null) {
				Properties properties = new Properties();
				String message = "Set loop variables to ";
				for (IColumn c : row.getColumns()) {
					message = message.concat(c.getName() + ": " + c.getValueAsString() + " ");
					properties.setProperty(c.getName(), c.getValueAsString());
				}
				log.info(message);
				// create a new temporary runtime context for the new variables.
				IContext context = ContextManager.getInstance().provide(parentContext, baseSources.getFirst().getLocator().getRootName(),
						parentContext.getState());
				contextToClean = context; // at once: what fails from here on must not leave it behind
				context.getParameter().setProperty(NamingUtil.internal("cacheReuse"),
						enableCrossContextCaching ? CacheReuse.ALL.toString() : CacheReuse.NONE.toString());
				// throw an exception if the columns names are not defined as variables
				for (IColumn c : row.getColumns()) {
					if (context.getVariables().get(c.getName()) == null)
						throw new ComponentRuntimeException("Column " + c.getName() + " in " + parameterProcessor.getName() + " is not defined as a variable.");
				}
				context.getVariables().putAll(properties);
				IComponent baseSource = baseSources.getFirst();
				IProcessor sourceProcessor = null;
				if (baseSource instanceof IView && ((IView) baseSource).isTreeBased()) {
					IView view = (IView) baseSource;
					ITreeSource s = (ITreeSource) context.getComponent(baseSource.getLocator());
					sourceProcessor = s.getProcessor(view.getFormat());
				} else {
					// reinitialize the source in new context and re-set state.
					ISource s = (ISource) context.getComponent(baseSource.getLocator());
					sourceProcessor = s.getProcessor(size);
				}
				initRow(this.row, sourceProcessor); // will do nothing on first invocation from init, because row is still empty and to filled from first sourceProcessor
				this.setSourceProcessor(sourceProcessor);
				return true;
			} else {
				return false;
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (!hasParameters)
			return false;
		Row r = getSourceProcessor().next();
		while (r == null && isExecutable()) {
			if (setParameters())
				r = getSourceProcessor().next();
			else
				return false;
		}
		return r != null;
	}

	@Override
	protected Row getRow() {
		return row;
	}

	protected void initRow(Row row, IProcessor sourceProcessor) throws ComponentRuntimeException {
		Row source = sourceProcessor.current();
		List<String> names = row.getColumns().stream().map(c -> ((ColumnNode) c).getInputName()).toList();
		boolean byPosition = targetRow == null && source.size() == row.size();
		for (int i = 0; i < row.size(); i++) { // Note. This will only work if either targetRow is set or succeeding processors have columns with same name (maybe with additional columns) or order of columns
			ColumnNode node = (ColumnNode) row.getColumn(i);
			int position = ColumnMatch.find(source, names.get(i), i, names, byPosition);
			node.setInput(position < 0 ? null : source.getColumn(position));
		}
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		if (baseSources.isEmpty()) {
			throw new ComponentRuntimeException("No base sources given to loop upon.");
		}
		parentContext = baseSources.getFirst().getContext();
		hasParameters = setParameters();
		if (!hasParameters) {
			log.info("Loop source " + parameterProcessor.getName() + " is empty. Result will be empty!");
			row = getOutputDescription();
		} else {
			if (targetRow != null) { // specified target row
				row = targetRow.clone();
				initRow(row, getSourceProcessor());
			} else { // build best effort target row on multiple processors from first processor
				for (IColumn c : getSourceProcessor().current().getColumns()) {
					CoordinateNode node = ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c);
					row.addColumn(node);
				}
			}
		}
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (targetRow != null) {
			return targetRow.clone();
		} else if (getSourceProcessor() == null) {
			return baseSources.getFirst().getOutputDescription();
		} else {
			return super.getOutputDescription();
		}
	}

}

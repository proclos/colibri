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

import java.util.Arrays;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.transform.TableTransformConfigurator;
import com.proclos.etl.components.config.transform.TableTransformConfigurator.OperationDefinition;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.etl.core.source.processor.FilterProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ListProcessorsProvider;
import com.proclos.etl.core.source.processor.UnionProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.transform.ParallelTransformInputProcessor;
import com.proclos.etl.core.transform.TransformInputProcessor;

public abstract class TableTransform extends TableSource implements ITransform {
	private Row columns;
	private String patternCoordinateInclude;
	private String patternMeasureInclude;
	private String patternCoordinateExclude;
	private String patternMeasureExclude;
	private OperationDefinition opDef;
	private boolean dynamicColumnsProcessed = false;
	private boolean hasAggregation = false;
	private RowFilter rowFilter;
	private Row filterColumns = new Row();
	protected static Logger log = LogManager.getLogger(TableTransform.class);

	public TableTransform() {
		setConfigurator(new TableTransformConfigurator());
		notifyRetrieval = false;
	}

	public TableTransformConfigurator getConfigurator() {
		return (TableTransformConfigurator) super.getConfigurator();
	}

	public Row getRow() {
		return columns;
	}

	protected Row getRowWithFilters() {
		Row row = new Row();
		row.addColumns(filterColumns); // place columns only used for filters in front to not interfere with measure logic.
		row.addColumns(getRow());
		return row;
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	protected FunctionManager getFunctionManager() {
		return (FunctionManager) getManager(ITypes.Functions);
	}

	protected void setRow(IProcessor processor) throws ComponentRuntimeException {
		if (!dynamicColumnsProcessed) {
			if (columns == null) {// calculate entire columns in runtime because of no target
				columns = new Row();
				for (IColumn c : processor.current().getColumns()) {
					CoordinateNode coordinate = ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c);
					columns.addColumn(coordinate);
				}
				for (IColumn f : getFunctionManager().getAll()) {
					columns.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(f.getName(), f));
				}
			} else {// consider dynamic columns
				if (patternCoordinateInclude != null || patternCoordinateExclude != null) {
					Row allColumns = processor.current().clone();
					allColumns.addColumns(Arrays.asList(getFunctionManager().getAll()));
					List<CoordinateNode> coordinates = ColumnNodeFactory.getInstance().getDynamicColumns(CoordinateNode.class, columns, allColumns,
							patternCoordinateInclude, patternCoordinateExclude);
					IColumn fieldNode = (opDef != null && opDef.field != null) ? columns.removeColumn(opDef.field) : null; // (de)normalize column
					// reordering
					Row row = new Row();
					row.addColumns(columns.getColumns(CoordinateNode.class));
					row.addColumns(coordinates);
					if (fieldNode != null) {
						row.addColumn(fieldNode);
					}
					row.addColumns(columns); // all the rest, which is not present yet
					columns = row;
				}
				if (patternMeasureInclude != null || patternMeasureExclude != null) {
					Row allColumns = processor.current().clone();
					allColumns.addColumns(Arrays.asList(getFunctionManager().getAll()));
					List<ValueNode> values = ColumnNodeFactory.getInstance().getDynamicColumns(ValueNode.class, columns, allColumns, patternMeasureInclude,
							patternMeasureExclude);
					for (ValueNode v : values) {
						if (hasAggregation && opDef.aggregation.equalsIgnoreCase(ValueNode.Aggregations.NONE.toString())) {
							log.warn("Aggregated static measure is present. Aggregating dynamic measures with aggregate SUM.");
							opDef.aggregation = ValueNode.Aggregations.SUM.toString();
						}
						v.setAggregateFunction(opDef.aggregation);
						v.setOperation(opDef.operation);
						v.setTarget(opDef.field);
						v.setValueTarget(opDef.valuename);
					}
					columns.addColumns(values);
				}
			}
			if (rowFilter != null) { // calculate columns needed for filter evaluation
				Row input = new Row();
				input.addColumns(processor.current());
				input.addColumns(columns);
				for (IColumn c : getFunctionManager().getAll()) {
					input.addColumn(c);
				}
				rowFilter.init(input);
				filterColumns.clear();
				for (IColumn c : rowFilter.getFilterColumns()) { // only add as (additional) filter column if not already present.
					if (!columns.containsColumn(c.getName())) {
						filterColumns.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c));
					}
				}
			}
			dynamicColumnsProcessed = true;
		}
		if (columns.size() == 0 || (opDef != null && opDef.field != null && columns.size() == 1 && columns.containsColumn(opDef.field))) { // columns are but for normalisation / denormalisation column created by configurator
			throw new ComponentRuntimeException("No target columns defined for transform " + getName());
		}
	}

	protected boolean hasDynamicColumns() {
		return (patternCoordinateInclude != null || patternCoordinateExclude != null || patternMeasureInclude != null || patternMeasureExclude != null)
				&& !dynamicColumnsProcessed;
	}

	protected abstract IProcessor getInputProcessor(int size) throws ComponentRuntimeException;

	protected abstract IProcessor getOutputProcessor(IProcessor input, int size) throws ComponentRuntimeException;

	protected ValueNode.Operations getOperation() {
		List<ValueNode> values = getRow().getColumns(ValueNode.class);
		if (values.size() == 0)
			return ValueNode.Operations.NONE;
		ValueNode v = (ValueNode) values.get(0);
		return v.getOperation();
	}

	protected IProcessor getInputUnion(int size) throws ComponentRuntimeException {
		IProcessor sourceProcessor = initProcessor(UnionProcessor.getInstance(new ListProcessorsProvider(getSourceManager().getProcessors(size))),
				Facets.INPUT);
		setRow(sourceProcessor);
		return sourceProcessor;
	}

	protected IProcessor buildInputProcessor(IProcessor sourceProcessor, FunctionManager functions, Row columns) throws ComponentRuntimeException {
		boolean parallel = !functions.isEmpty(); // if we have no functions we use serial processing
		for (IFunction f : functions.getAll()) {
			parallel = parallel && !f.isSerial(); // only if all functions allow parallel processing we do it.
		}
		return parallel ? new ParallelTransformInputProcessor(sourceProcessor, functions, columns)
				: new TransformInputProcessor(sourceProcessor, functions, columns);
	}

	public IProcessor getProcessor(int size) throws ComponentRuntimeException {
		if (isExecutable()) {
			log.info("Data retrieval from transform " + getName());
			IProcessor in = (isCached() ? super.getProcessor(size) : getSourceProcessor(size));
			IProcessor out = getOutputProcessor(in, size);
			log.debug("Finishing data retrieval from transform " + getName());
			return out;
		}
		return null;
	}

	protected List<CoordinateNode> getCoordinates() {
		return getRow().getColumns(CoordinateNode.class);
	}

	protected List<ValueNode> getValues() {
		return getRow().getColumns(ValueNode.class);
	}

	protected boolean initColumns() {
		columns = getConfigurator().getRow();
		if (columns != null) {
			// needs persistence if there is an aggregate function
			for (ValueNode column : columns.getColumns(ValueNode.class)) {
				if (column.hasAggregateFunction())
					return true;
			}
		}
		return false;
	}

	/**
	 * needed to comply to ISource interface
	 */
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		RowFilter filter = getFilter();
		if (filter == null) {
			return getInputProcessor(size);
		}
		// a sample is counted on the rows that match: the source is read until there are enough
		IProcessor p = initProcessor(new FilterProcessor(getInputProcessor(0), filter, getRow()), Facets.HIDDEN);
		p.setLastRow(size);
		return p;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (getRow() != null) {
			if (hasDynamicColumns()) {
				try (IProcessor _ = getInputUnion(1)) {
				}
				; // sets dynamic columns as side effect
			}
			try (IProcessor p = initProcessor(new TransformInputProcessor(null, getFunctionManager(), getRow()), Facets.OUTPUT)) {
				return p.getOutputDescription();
			}
		} else {
			Row row = new Row();
			for (ISource s : getSourceManager().getSources()) {
				row.addColumns(s.getOutputDescription());
			}
			for (IFunction f : getFunctionManager().getAll()) {
				row.removeColumn(f.getName()); // remove input named identically to function, since function replaces that input.
				row.addColumn(f);
			}
			return row;
		}
	}

	public void invalidate() {
		for (IFunction f : getFunctionManager().getAll())
			f.close();
		super.invalidate();
	}

	protected boolean hasDynamicAggregation() {
		if (patternMeasureInclude != null || patternMeasureExclude != null) {
			return opDef != null && opDef.aggregation != null && !opDef.aggregation.equalsIgnoreCase(ValueNode.Aggregations.NONE.toString());
		}
		return false;
	}

	protected boolean hasAggregation() {
		return hasAggregation;
	}

	protected RowFilter getFilter() throws ComponentRuntimeException {
		try {
			return getConfigurator().getFilter(); // get fresh filter instance from XML
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public void init() throws InitializationException {
		super.init();
		try {
			addManager(new SourceManager());
			addManager(new FunctionManager());
			patternCoordinateInclude = getConfigurator().getCoordinateIncludePattern();
			patternCoordinateExclude = getConfigurator().getCoordinateExcludePattern();
			patternMeasureInclude = getConfigurator().getMeasureIncludePattern();
			patternMeasureExclude = getConfigurator().getMeasureExcludePattern();
			opDef = getConfigurator().getOperationDefinition();
			getSourceManager().addAll(getConfigurator().getSources());
			getFunctionManager().addAll(getConfigurator().getFunctions());
			hasAggregation = initColumns() || hasDynamicAggregation();
			if (hasAggregation && !isCached()) { // does need persistence
				setCaching(getDefaultCacheType());
			}
			rowFilter = getConfigurator().getFilter(); // just check the filter for static purposes, but use dedicated filter in processing
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

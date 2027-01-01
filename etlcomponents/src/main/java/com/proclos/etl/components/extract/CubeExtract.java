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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.extract.CubeExtractConfigurator;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.core.aliases.AliasMapElement;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.DrillthroughProvider;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatus;
import com.proclos.etl.core.persistence.DrillthroughProvider.DrillthroughStatusCode;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.PersistenceUtil;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.core.CellExportContext;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class CubeExtract extends TableSource implements IExtract {

	private class CubeProcessor extends Processor {

		private CubeFilter filter;
		private Row row;
		private int count;
		private ICellsExporter exporter;
		private int size;

		public CubeProcessor(CubeFilter filter, int size) {
			this.filter = filter;
			this.size = size;
		}

		protected void init() throws ComponentRuntimeException {
			try {
				count = 0;
				IElement[][] basis = filter.getBasisElements();
				boolean baseCellsOnly = filter.isBasesOnly();
				// Basis is null if at least one dimension is empty: No Resultset for Cube Extract
				if (basis == null) {
					row = CubeExtract.this.getOutputDescription();
					return;
				}

				int contextBulk = (size == 0 ? bulkSize : Math.min(bulkSize, size));

				log.debug("Parameters for cube extract " + getName() + ": bulkSize=" + contextBulk + ";" + " isBaseCellsOnly=" + baseCellsOnly
						+ "; ignoreEmptyCells=" + ignoreEmptyCells + ":useRules=" + useRules);

				CellExportContext context = new CellExportContext(cellsExportType, contextBulk, useRules, baseCellsOnly, ignoreEmptyCells);
				context.setStatus(getContext());
				// tell the backend how many cells will ever be read (rows beyond `size` are never used), so a limited preview of a huge cube
				// need not produce them all
				context.setLimit(size);
				context.setStreaming(true); // one cell after the other, none is kept
				context.setFilterDimensionPositions(filter.getFilteredDimensionPositions());
				if (slicerDimensions != null) {
					for (String slicerDimension : slicerDimensions) {
						if (filter.isDimensionFiltered(slicerDimension))
							context.addSlicerDimension(slicerDimension);
						else
							log.warn("Fixed slicer " + slicerDimension + " is not a filter of the cube " + getCubeName() + ". It is ignored.");
					}
				}

				exporter = filter.getCube().getCellsExporter(basis, context);
				row = PersistenceUtil.getColumnDefinition(getAliasMap(), getColumns(exporter.getDimensions()));
				adaptValueType(row);
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to get cells from cube " + getCubeName() + ": " + Errors.describe(e), e);
			}
		}

		protected boolean fillRow(Row row) throws Exception {
			if (exporter != null && exporter.hasNext()) {

				try {
					ICell cell = exporter.next();
					if (cell != null) {
						count++;
						String[] path = filter.getPathNames(cell);
						for (int j = 0; j < path.length; j++) {
							row.getColumn(j).setValue(path[j]);
						}
						// value
						String stringValue = getStringValue(cell.getValue());
						row.getColumn(row.size() - 1).setValue(stringValue);
					} else {
						// this sometimes returns from olap (ticket: 12027)
						return false;
					}
				} catch (Exception e) {
					// going on would deliver the former row again
					throw new ComponentRuntimeException("Error in cell export of cube " + getCubeName() + " after row " + count + ": " + Errors.describe(e), e);
				}
				return true;
			} else { // finished ... do some cleanup
				return false;
			}
		}

		protected Row getRow() {
			return row;
		}

		@Override
		protected void cleanUp() {
			if (exporter != null) {
				exporter.close();
				exporter = null;
			}
		}

	}

	private class EmptyDrillthroughProcessor extends Processor {
		private Row row;
		private Map<String, Class<?>> dims;

		public EmptyDrillthroughProcessor(Map<String, Class<?>> dims) {
			this.dims = dims;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			return false;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			row = new Row();
			for (String d : dims.keySet()) {
				Column c = new Column(d);
				c.setValueType(dims.get(d));
				row.addColumn(c);
			}
		}

		@Override
		protected void cleanUp() {

		}

	}

	private String cubeName;
	private String valueName;
	private boolean useRules;
	private boolean ignoreEmptyCells;
	private CellsExportType cellsExportType;
	private boolean drillthrough;

	private int bulkSize;
	private String[] slicerDimensions;

	private List<DimensionFilterDefinition> definitions;
	private static final Logger log = LogManager.getLogger(CubeExtract.class);

	public CubeExtract() {
		setConfigurator(new CubeExtractConfigurator());
	}

	public CubeExtractConfigurator getConfigurator() {
		return (CubeExtractConfigurator) super.getConfigurator();
	}

	private String[] getColumns(IDimension[] dimensions) {
		String[] names = new String[dimensions.length + 1];
		for (int i = 0; i < dimensions.length; i++) {
			names[i] = dimensions[i].getName();
			// make a standard alias to the name of the column.
			getAliasMap().map(new AliasMapElement(names[i], i + 1));
		}
		names[dimensions.length] = valueName;
		getAliasMap().map(new AliasMapElement(names[dimensions.length], dimensions.length + 1));
		return names;
	}

	private void setCubeName(String cubeName) {
		this.cubeName = cubeName;
	}

	private String getCubeName() {
		return cubeName;
	}

	public IOLAPConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IOLAPConnection))
			return (IOLAPConnection) connection;
		if (connection != null)
			throw new ComponentRuntimeException("OLAP connection is needed for extract " + getName() + ".");
		return null;
	}

	private CubeFilter getCubeFilter() throws ComponentRuntimeException {

		CubeFilter filter = new CubeFilter(getCubeObject());
		filter.configure(definitions, getConfigurator().getDefaultMode());
		return filter;
	}

	private String getStringValue(Object value) {
		if (value == null)
			return null;
		return value.toString();
	}

	private Map<String, Class<?>> getDimensionsTypes(IStore drillthroughStore) throws ComponentRuntimeException {
		Map<String, Class<?>> result = new LinkedHashMap<String, Class<?>>();
		try (IProcessor processor = drillthroughStore.getProcessor(1)) {
			for (IColumn c : processor.current().getColumns()) {
				result.put(c.getName(), c.getValueType());
			}
		}
		return result;
	}

	/** All rows (size 0, as in a load): up to an hour, and no shard may be missing. A preview: a minute, with a warning for a missing one. */
	static DrillthroughProvider drillthroughProvider(com.proclos.joc.IConnection connection, Map<String, String> mapping, int size) {
		DrillthroughProvider provider = new DrillthroughProvider(connection, mapping);
		provider.setTimeout(size == 0 ? 3600 : 60);
		provider.setAllShardsRequired(size == 0);
		return provider;
	}

	private IProcessor getDrillthroughProcessor(int size) throws ComponentRuntimeException {
		String datastore = getConnection().getDatabase().toUpperCase() + "." + getCubeName().toUpperCase();
		IStore ds = DatastoreManager.getInstance().get(datastore);
		if (ds == null)
			throw new ComponentRuntimeException("No Drillthrough defined for cube " + getCubeName() + " in Connection " + getConnection().getName());

		CubeFilter filter = getCubeFilter();
		filter.setForceBases(true);
		IElement[][] basis = filter.getBasisElements();
		IDimension[] dims = getCubeObject().getDimensions();

		if (basis == null) { // the filter selects no elements: an empty result with the columns a drill-through would have
			if (!Boolean.TRUE.equals(ds.getDistributed())) {
				return new EmptyDrillthroughProcessor(getDimensionsTypes(ds));
			} else {
				Map<String, Class<?>> columns = new DrillthroughProvider(getConnection().open(), null).getDistributedColumnTypes(ds, dims);
				if (columns.isEmpty()) {
					log.warn("Drill-through of cube " + getCubeName() + ": the filter selects no elements and no shard store is readable, the empty result has no columns.");
				}
				return new EmptyDrillthroughProcessor(columns);
			}
		} else {
			Map<String, String> mapping = new HashMap<>();
			if (getConfigurator().isMapDrillthroughIds()) {
				mapping.put("*", NamingUtil.getElementnameElement());
			}
			DrillthroughProvider provider = drillthroughProvider(getConnection().open(), mapping, size);
			DrillthroughStatus status = provider.executeDrillthrough(ds, dims, basis, size);
			try {
				if (status.getProcessor() != null) {
					return status.getProcessor().get();
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
				if (DrillthroughStatusCode.ERROR.equals(status.getCode())) {
					throw new ComponentRuntimeException(status.getMessage());
				}
				if (DrillthroughStatusCode.WARN.equals(status.getCode())) {
					log.warn(status.getMessage());
				}
			}
			throw new ComponentRuntimeException("Unexpected error in Drillthrough");
		}
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor result;
		if (drillthrough) {
			result = initProcessor(getDrillthroughProcessor(size), Facets.OUTPUT);
		} else {
			result = initProcessor(new CubeProcessor(getCubeFilter(), size), Facets.OUTPUT);
			result.setLastRow(size);
		}
		return result;
	}

	private ICube getCubeObject() throws ComponentRuntimeException {
		IDatabase d = getConnection().getDatabase(false, true);
		ICube cube = d.getCubeByName(cubeName);
		if (cube == null) {
			throw new ComponentRuntimeException("Cube " + cubeName + " not found in database " + getConnection().getDatabase());
		}

		return cube;
	}

	private void adaptValueType(Row row) {
		if (cellsExportType.equals(CellsExportType.ONLY_NUMERIC)) {
			row.getColumn(row.size() - 1).setValueType(Double.class);
		}
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row row;
		if (drillthrough)
			row = initProcessor(getDrillthroughProcessor(1), Facets.OUTPUT).current();
		else
			row = PersistenceUtil.getColumnDefinition(getColumns(getCubeObject().getDimensions()));
		adaptValueType(row);
		return row;

	}

	public void initBlockSize() throws Exception {
		bulkSize = Integer.parseInt(getParameter("bulkSize", String.valueOf(10000)));
		String blockDefinition = getConfigurator().getBlockDefinition();
		if (blockDefinition == null || blockDefinition.isEmpty())
			return;
		else if (blockDefinition.startsWith("#") && getConnection().supportsSlicing()) {
			slicerDimensions = blockDefinition.substring(1).split(",");
		} else {
			try {
				bulkSize = Integer.parseInt(blockDefinition);
			} catch (Exception e) {
				throw new InitializationException("Blocksize must be a numerical value or start with # for indication of slicer dimensions.", e);
			}
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			setCubeName(getConfigurator().getCubeName());
			valueName = getConfigurator().getValueName();
			useRules = getConfigurator().getUseRules();
			definitions = getConfigurator().getFilterDefinitions();
			ignoreEmptyCells = getConfigurator().getIgnoreEmptyCells();
			cellsExportType = CellsExportType.valueOf(getConfigurator().getCellType().toString());
			drillthrough = getConfigurator().isDrillthrough();
			initBlockSize();
		} catch (Exception e) {
			invalidate();
			throw new InitializationException(e);
		}
	}

}

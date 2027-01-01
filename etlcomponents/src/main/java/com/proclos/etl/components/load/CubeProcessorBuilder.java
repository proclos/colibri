/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.components.load;

import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.load.CubeConfigurator.DrillthroughDescription;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.persistence.PersistorDefinition.AggregateModes;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.Tuple;

/**
 * Builds the processor chain a {@link CubeLoad} uses to write a row-shaped copy of the loaded facts into the relational drillthrough
 * store (see {@code etlcore-architecture.md} §8.5), or, without a {@code <drillthrough>} block, a plain pass-through that only binds
 * the cube's {@link DimensionNode}s to their input columns.
 *
 * <h3>Id mode ({@code <drillthrough ids="true">})</h3>
 * By default a drillthrough row stores each dimension coordinate as the element <i>name</i> (a String column). In id mode it stores
 * the element's <i>numeric OLAP id</i> ({@link com.proclos.joc.IElement#getId()}) instead, so a relational reader can
 * join/filter on compact integers, or map a cube cell to its source rows without going through element names (which can be renamed).
 * There is no separate id-lookup step; the whole mechanism is a column type switch:
 * <ol>
 * <li>{@link DrillthroughProcessor#init} sets the {@link DimensionNode}'s value type to {@link Integer} (id mode) or {@link String}.</li>
 * <li>{@link DimensionNode#getValue()} resolves the input column's text to an {@link com.proclos.joc.IElement} (via the
 * dimension, including default/create-missing handling) -- independent of the mode.</li>
 * <li>When the persistence layer ({@code GenericPersistor}) binds the column, {@code TypeConversionUtil.convert} sees an {@code IElement} value and a
 * {@code Number} target type and converts it with {@code getId()} (else {@code getName()}).</li>
 * </ol>
 * Only normal dimensions take part (they are the ones in {@code dimensionNodeLookup}); the value column and any non-dimension column
 * pass through untouched.
 *
 * <h3>Stability requirement</h3>
 * Ids are persisted outside the OLAP server, so they are only meaningful as long as the backend keeps each element's id. That is the
 * case within one Palo or fluxolap database, but <b>not</b> automatically across a migration: the ids come from whichever backend the
 * load ran against. {@code PaloToFluxMigrator} therefore recreates every element on fluxolap with its original Palo id, so
 * existing id-mode drillthrough tables remain valid. Anything that recreates elements (clearing and reloading a dimension) assigns new
 * ids and invalidates them.
 *
 * <p>A coordinate that resolves to no element yields a {@code null} column value (see {@link DimensionNode#getValue()}).
 *
 * @author khaddadin
 *
 */
public class CubeProcessorBuilder {

	/**
	 * Passes source rows through to the drillthrough persistor, with each dimension column replaced by its {@link DimensionNode} (which
	 * renders as element name or, in id mode, element id -- see the class documentation). Rows whose value (last column) is "0" are
	 * skipped, except in DELETE mode, where the row is needed to identify what to remove.
	 */
	private class DrillthroughProcessor extends Processor {

		private Map<String, DimensionNode> dimensionNodeLookup;
		private Row row;
		private Modes mode;
		/** true: dimension columns are persisted as element ids (Integer) instead of element names (String). */
		private boolean idMode;
		private String sourceName;

		public DrillthroughProcessor(IProcessor sourceProcessor, Map<String, DimensionNode> dimensionNodeLookup, Modes mode, boolean idMode) {
			setSourceProcessor(sourceProcessor);
			this.dimensionNodeLookup = dimensionNodeLookup;
			this.mode = mode;
			this.idMode = idMode;
			this.sourceName = sourceProcessor.getName();
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			// TODO optimize for 0 values not to be persisted!!
			Row sourceRow = getSourceProcessor().next();
			while (!Modes.DELETE.equals(mode) && sourceRow != null && "0".equals(sourceRow.getColumn(sourceRow.size() - 1).getValueAsString())) {
				sourceRow = getSourceProcessor().next();
			}
			if (sourceRow != null) {
				return true;
			}
			return false;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			row = new Row();
			List<String> columns = drillthrough.columns.isEmpty()
					? getSourceProcessor().current().getColumnNames().subList(0, getSourceProcessor().current().size() - 1)
					: drillthrough.columns;
			for (String name : columns) {
				IColumn c = getSourceProcessor().current().getColumn(name);
				if (c != null) {
					if (dimensionNodeLookup.containsKey(c.getName().toLowerCase())) {
						DimensionNode dimCol = dimensionNodeLookup.get(c.getName().toLowerCase());
						// the value type is what selects name vs. id: TypeConversionUtil.convert turns the IElement into getId() for a Number
						// target type and getName() otherwise (see class documentation).
						dimCol.setValueType(idMode ? Integer.class : String.class);
						row.addColumn(dimCol);
						dimCol.setInput(c);
					} else {
						row.addColumn(c); // all drillthrough passthrough when no explicit specification
					}
				} else {
					throw new ComponentRuntimeException("Column " + name + " is not available in source " + sourceName + ".");
				}
			}
			row.addColumn(getSourceProcessor().current().getColumn(getSourceProcessor().current().size() - 1)); // value columns pass through
		}

		@Override
		protected void cleanUp() {
			dimensionNodeLookup.values().forEach(DimensionNode::clear);
		}
	}

	private class ElementProcessor extends Processor {
		private Map<String, DimensionNode> dimensionNodeLookup;
		private Row row;

		public ElementProcessor(IProcessor sourceProcessor, Map<String, DimensionNode> dimensionNodeLookup) {
			setSourceProcessor(sourceProcessor);
			this.dimensionNodeLookup = dimensionNodeLookup;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			Row sourceRow = getSourceProcessor().next();
			if (sourceRow != null) {
				return true;
			}
			return false;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			row = new Row();
			for (IColumn c : getSourceProcessor().current().getColumns()) {
				if (dimensionNodeLookup.containsKey(c.getName().toLowerCase())) {
					DimensionNode dimCol = dimensionNodeLookup.get(c.getName().toLowerCase());
					row.addColumn(dimCol);
					dimCol.setInput(c);
				} else {
					row.addColumn(c); // value passthrough
				}
			}
		}

		@Override
		protected void cleanUp() {
			dimensionNodeLookup.values().forEach(DimensionNode::clear);
		}

	}

	private DrillthroughDescription drillthrough;
	private static final Logger log = LogManager.getLogger(CubeProcessorBuilder.class);

	protected void init(DrillthroughDescription drillthrough) throws InitializationException {
		this.drillthrough = drillthrough;
	}

	public IProcessor getProcessor(IProcessor rows, String palodb, String cubename, Modes writeMode, boolean failSave, Modes mode,
			Map<String, DimensionNode> dimensionNodeLookup) throws ComponentRuntimeException {
		if (drillthrough != null) {
			IProcessor result;
			Locator loc = new Locator();
			loc.add(palodb);
			loc.add(cubename);
			// configured names as written, as the cube name (they used to be upper-cased; an existing store keeps its names, TransientStoreManager)
			String schemaName = (drillthrough.schemaName != null ? drillthrough.schemaName : rows.getOwner().getLocator().getRootName());
			loc.setUseContextAsDefaultSchema(false);
			if (drillthrough.connection.isSchemaSupported())
				loc.setPersistentSchema(schemaName);
			else {
				loc.setPersistentSchema("");
				loc.setUseContextAsDefaultSchema(false);
			}

			String tablename = (drillthrough.tableName != null ? drillthrough.tableName : cubename);
			loc.setPersistentTable(tablename);
			PersistorDefinition definition = new PersistorDefinition();
			definition.setConnection(drillthrough.connection);
			if (drillthrough.drillThroughBulksSize != -1)
				definition.setBulkSize(drillthrough.drillThroughBulksSize);
			definition.setLocator(loc);
			definition.setMode(writeMode);
			definition.setAggregateMode(AggregateModes.none);
			definition.setDirectSource(drillthrough.directSource);
			definition.setLogging(true);
			definition.setFailSave(failSave);

			// define keys
			int keySize = Modes.DELETE.equals(mode) ? rows.current().size() - 1 : rows.current().size();
			for (int i = 0; i < keySize; i++) {
				IColumn col = rows.current().getColumns().get(i);
				// Aggregation is done on the level of Dimension columns
				definition.setRole(col.getName(), UpdateModes.key);
			}
			result = rows.getOwner().initProcessor(new DrillthroughProcessor(rows, dimensionNodeLookup, mode, drillthrough.useIds), Facets.HIDDEN);

			Tuple<IStore, Boolean> storeStatus = result.addPersistor(definition);

			if (drillthrough.directSource == null) {
				if (!storeStatus.getSecond()) {
					throw new ComponentRuntimeException("Another process is writing to drillthrough persistence. Aborting to avoid inconsistencies.");
				}
				log.info("Loading data for " + loc.toString() + " to table " + loc.getPersistentName("") + " for drillthrough");
			} else {
				log.info("Direct Drillthrough for " + loc.toString() + " is done with link to extract " + drillthrough.directSource.getName());
			}

			log.debug("Drillthrough Connection: " + drillthrough.connection.getName() + ". Schema: " + schemaName);
			return result;
		}
		return rows.getOwner().initProcessor(new ElementProcessor(rows, dimensionNodeLookup), Facets.HIDDEN);

	}

}

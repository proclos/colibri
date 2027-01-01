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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import com.proclos.etl.components.config.extract.CubeSliceExtractConfigurator;
import com.proclos.etl.components.config.extract.CubeSliceExtractConfigurator.NO_FILTER_MODE;
import com.proclos.etl.core.aliases.AliasMapElement;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.PersistenceUtil;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;

public class CubeSliceExtract extends TableSource implements IExtract {

	private class SliceProcessor extends Processor {

		private Row row;
		private int dimcount;
		private IElement[][] slice;
		private IDimension[] outputDimensions;
		private int[] index;
		private int[] randomIndex;
		private boolean noMoreRows = false;
		private boolean onlyOneRow = false;
		private CubeFilter filter;

		private java.util.Random rand = new java.util.Random();

		/**
		 * Generates a Cube Slice with cross product of filtered elements and all root elements of non-filtered dimensions No Cube-Export is necessary This is particular useful for
		 * deletion of a Cube in Cube-Load
		 * 
		 * @param Cube filter
		 * @throws ComponentRuntimeException
		 */
		public SliceProcessor(CubeFilter filter) {
			this.filter = filter;
		}

		private String getSliceValue(int dimindex, int valueindex) throws ComponentRuntimeException {
			IElement element = slice[dimindex][valueindex];
			if (element == null)
				// Should never happen
				throw new ComponentRuntimeException("Slice value not found in extract " + getName() + ". dimindex:" + dimindex + " valueindex: " + valueindex);
			else
				return element.getName();
		}

		protected boolean fillRow(Row row) throws ComponentRuntimeException {
			if (noMoreRows || onlyOneRow) {
				return false;
			}
			// generate random paths
			if (isRandomPaths) {
				for (int j = 0; j < dimcount; j++) {
					randomIndex[j] = rand.nextInt(slice[j].length);
				}
			}
			// index signifies the current element index of each dimension in cross product loop
			for (int j = 0; j < dimcount; j++) {
				int indx = ((isRandomPaths) ? randomIndex[j] : index[j]);
				row.getColumn(j).setValue(getSliceValue(j, indx));
			}
			// Value is set to fixed value
			row.getColumn(dimcount).setValue(getConfigurator().getFixValue());
			// If no Dimension Filter return one row which contains only fix value column
			if (dimcount == 0) {
				onlyOneRow = true;
				return true;
			}

			// increase the index of first dimension
			index[0] += 1;
			// if one index exceeds the number of elements of the dimension, set it to 0 and increase index of next dimension
			for (int j = 0; j < dimcount; j++) {
				if (index[j] == slice[j].length) {
					index[j] = 0;
					if (j == dimcount - 1) {
						// finished if index of last dimension increases the number of elements
						noMoreRows = true;
					} else
						index[j + 1] += 1;
				}
			}

			return true;
		}

		protected Row getRow() {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			try {
				IElement[][] basis = filter.getBasisElements();
				// Basis is null if at least one dimension is empty: No Resultset for Cube Extract
				if (basis == null) {
					noMoreRows = true;
					row = CubeSliceExtract.this.getOutputDescription();
					return;
				}
				outputDimensions = getOutputDimensions();

				List<IElement[]> sliceList = new ArrayList<IElement[]>();
				IDimension[] dimensions = filter.getCube().getDimensions();
				for (int i = 0; i < basis.length; i++) {
					if (basis[i] != null)
						sliceList.add(basis[i]);
					else if (filter.isDimensionFiltered(dimensions[i].getName())) // the filter matches all elements: the cube filter gives none then
						sliceList.add(dimensions[i].getElements());
					else if (mode.equals(NO_FILTER_MODE.generateRoots))
						// Take all root elements in bases
						sliceList.add(getOutputDimensions()[i].getRootElements());
					else if (mode.equals(NO_FILTER_MODE.generateBases))
						// Take all root elements in bases
						sliceList.add(getOutputDimensions()[i].getBasesElements());
					else if (mode.equals(NO_FILTER_MODE.emptySource)) {
						sliceList.add(new IElement[] {});
						this.noMoreRows = true;
					}
				}
				slice = sliceList.toArray(new IElement[sliceList.size()][]);
				// The rows are the cross product of the slices, generated one at a time; its size
				// shows up front whether a generateBases/generateRoots slice is unexpectedly huge.
				double rowCount = 1;
				for (IElement[] elements : slice) {
					rowCount *= elements.length;
					if (elements.length == 0) {
						noMoreRows = true;
					}
				}
				log.info("Cube slice " + getName() + " on cube " + getCubeName() + " generates " + String.format("%,.0f", rowCount) + " rows (mode " + mode + ").");
				row = PersistenceUtil.getColumnDefinition(getColumns(outputDimensions));

				dimcount = outputDimensions.length;
				index = new int[dimcount];
				if (isRandomPaths)
					randomIndex = new int[dimcount];
			}

			catch (Exception e) {
				throw new ComponentRuntimeException("Failed to get slice from cube " + getCubeName() + ": " + Errors.describe(e), e);
			}
		}

		@Override
		protected void cleanUp() {

		}
	}

	private String cubeName;
	private String valueName;
	private NO_FILTER_MODE mode = NO_FILTER_MODE.exclude;
	private boolean isRandomPaths = true;

	private List<DimensionFilterDefinition> definitions;
	private static final Logger log = LogManager.getLogger(CubeSliceExtract.class);

	public CubeSliceExtract() {
		setConfigurator(new CubeSliceExtractConfigurator());
	}

	public CubeSliceExtractConfigurator getConfigurator() {
		return (CubeSliceExtractConfigurator) super.getConfigurator();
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
		filter.configure(definitions, null);
		return filter;
	}

	private IDimension[] getOutputDimensions() throws ComponentRuntimeException {
		if (!mode.equals(NO_FILTER_MODE.exclude))
			return getCubeObject().getDimensions();
		else
			return getCubeFilter().getFilteredDimensions();

	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor result;
		result = initProcessor(new SliceProcessor(getCubeFilter()), Facets.OUTPUT);
		result.setLastRow(size);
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

	public Row getOutputDescription() throws ComponentRuntimeException {
		return PersistenceUtil.getColumnDefinition(getColumns(getOutputDimensions()));

	}

	public void init() throws InitializationException {
		try {
			super.init();
			setCubeName(getConfigurator().getCubeName());
			valueName = getConfigurator().getValueName();
			definitions = getConfigurator().getFilterDefinitions();
			mode = getConfigurator().getNoFilterMode();
			isRandomPaths = getConfigurator().isRandomPaths();
			if (mode.equals(NO_FILTER_MODE.emptySource) && definitions.size() != 0)
				throw new InitializationException("Mode emptySource cannot be used with filters.");
		} catch (Exception e) {
			invalidate();
			throw new InitializationException(e);
		}
	}

}

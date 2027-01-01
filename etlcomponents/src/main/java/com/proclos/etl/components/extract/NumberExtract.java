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

import com.proclos.etl.components.config.extract.NumberExtractConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public class NumberExtract extends TableSource implements IExtract {

	private int start;
	private int end;
	private int step;
	private String alias;

	private class NumberProcessor extends Processor {

		private Row row;
		private int maxCount;// maximum count of lines
		private int currentCount;
		private long currentValue; // long: the last number may be the largest integer

		/**
		 * Processor which iterates over numbers
		 * 
		 * @throws ComponentRuntimeException
		 */
		public NumberProcessor(int size) throws ComponentRuntimeException {
			maxCount = (size == 0 ? Integer.MAX_VALUE : size);
		}

		/**
		 * fills in the next value into a row, returns true if next value exists
		 */
		protected boolean fillRow(Row row) throws Exception {
			if (currentCount > maxCount || (step > 0 ? currentValue > end : currentValue < end)) {
				return false;
			}
			row.getColumn(0).setValue((int) currentValue);
			currentCount++;
			currentValue += step;
			return true;
		}

		/**
		 * get the current row
		 */
		protected Row getRow() {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			try {
				row = new Row();
				row.addColumn(new Column(alias));

				currentCount = 1;
				currentValue = start;
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to initialize the number processor " + getName() + ": " + Errors.describe(e), e);
			}
		}

		@Override
		protected void cleanUp() {

		}
	}

	public NumberExtract() {
		setConfigurator(new NumberExtractConfigurator());
	}

	public NumberExtractConfigurator getConfigurator() {
		return (NumberExtractConfigurator) super.getConfigurator();
	}

	public void init() throws InitializationException {
		try {
			super.init();
			start = getConfigurator().getStart();
			end = getConfigurator().getEnd();
			step = getConfigurator().getStep();
			alias = getConfigurator().getAlias();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new NumberProcessor(size), Facets.OUTPUT);
		return processor;
	}
}

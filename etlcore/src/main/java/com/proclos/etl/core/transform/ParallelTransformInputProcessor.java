/*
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

package com.proclos.etl.core.transform;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.LevelNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.source.processor.Processor;


/**
 * Calculates the functions of a transform's rows on {@code threadCount} worker threads, each with its own copy of the
 * functions (an {@link Engine}); the rows come out in source order. A feeder thread reads the source ahead
 * ({@link ReadAhead}), so a row that was read is calculated and returned, never held back until the source delivers
 * further rows (on a message stream: the next message).
 */
public class ParallelTransformInputProcessor extends Processor {

	/** A row in flight: the source values read by the feeder, the output values calculated by a worker. */
	private static final class Slot {
		private final Object[] input;
		private Object rowCount;
		private final Object[] output;

		private Slot(int inputs, int outputs) {
			input = new Object[inputs];
			output = new Object[outputs];
		}
	}

	/** One copy of the functions, bound to its own source and target row; calculates one row at a time. */
	private class Engine implements ReadAhead.Work<Slot> {

		private FunctionManager functionManager;
		private Row source;
		private Row target;
		private IColumn rowcountColumn;
		private BoundInputs binding;

		public Engine(Row source, Row target, FunctionManager functionManager, IColumn rowcountColumn) throws ComponentRuntimeException {
			this.source = source.clone();
			this.target = target.clone();
			this.functionManager = functionManager.cloneManager();
			// get all static resources (already initialized) and pass to cloned instance
			for (IFunction baseFunction : functionManager.getAll()) {
				IFunction targetFunction = this.functionManager.get(baseFunction.getName());
				baseFunction.shareStaticResources(targetFunction);
			}
			this.rowcountColumn = new Column(rowcountColumn.getName());
			this.rowcountColumn.mimic(rowcountColumn);
			BindingUtil bindingUtil = new BindingUtil(this.target, this.functionManager, this.rowcountColumn, getName());
			binding = new BoundInputs(bindingUtil.bindToInput(this.source));
		}

		@Override
		public void run(Slot slot) throws ComponentRuntimeException {
			for (int i = 0; i < slot.input.length; i++) {
				source.getColumn(i).setValue(slot.input[i]);
			}
			rowcountColumn.setValue(slot.rowCount);
			binding.apply();
			for (int i = 0; i < slot.output.length; i++) { // reading a value may still evaluate a function: here, with this engine
				slot.output[i] = target.getColumn(i).getValue();
			}
		}

		@Override
		public void begin() {
			ExecutionTimer.enter(getTimeAccount()); // the functions' work on this worker thread is the transform's
		}

		@Override
		public void end() {
			ExecutionTimer.exit();
		}

		public void close() {
			for (IFunction f : functionManager.getAll()) {
				f.close();
			}
			functionManager.clear();
			source.clear();
			target.clear();
		}
	}

	private static final int threadCount = 3;
	private final Row row = new Row();
	private Row columns;
	private FunctionManager functions;
	private final List<Engine> engines = new ArrayList<>();
	private String[] sourceNames;
	private Row inputRow; // the feeder's, with its columns by sourceNames
	private IColumn[] inputColumns;
	private ReadAhead<Slot> readAhead;

	public ParallelTransformInputProcessor(IProcessor sourceProcessor, FunctionManager functions, Row columns) throws ComponentRuntimeException {
		this.functions = functions.cloneManager();
		// init all static resources globally and pass to cloned instance
		for (IFunction baseFunction : functions.getAll()) {
			IFunction targetFunction = this.functions.get(baseFunction.getName());
			baseFunction.shareStaticResources(targetFunction);
		}
		this.columns = columns;
		this.setSourceProcessor(sourceProcessor);
	}

	@Override
	protected synchronized boolean fillRow(Row row) throws ComponentRuntimeException {
		if (engines.isEmpty()) {
			return false;
		}
		if (readAhead == null) { // first invocation: the feeder starts reading the source
			readAhead = new ReadAhead<>(() -> new Slot(sourceNames.length, row.size()), this::fill, engines, getName());
		}
		Slot slot = readAhead.poll();
		if (slot == null) {
			slot = waitForSlot();
		}
		if (slot == null) {
			return false;
		}
		for (int i = 0; i < row.size(); i++) { // apply calculated values
			row.getColumn(i).setValue(slot.output[i]);
		}
		return true;
	}

	private Slot waitForSlot() throws ComponentRuntimeException {
		ExecutionTimer.pause(); // waiting for the feeder and the workers is nobody's work: they charge their own time
		try {
			return readAhead.take(); // the next row in source order, as soon as it is calculated
		} catch (ExecutionException e) {
			throw new ComponentRuntimeException(e);
		} catch (InterruptedException ie) {
			Thread.currentThread().interrupt();
			throw new ComponentRuntimeException("Interrupted while waiting for the next row: rows are missing", ie); // not the regular end
		} catch (ComponentRuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
			ExecutionTimer.exit();
		}
	}

	/** Feeder thread: reads the next source row into a slot, charged to this processor as a read in fillRow was. */
	private boolean fill(Slot slot) throws ComponentRuntimeException {
		ExecutionTimer.enter(getTimeAccount());
		try {
			Row input = getSourceProcessor().next();
			if (input == null) {
				return false;
			}
			if (input != inputRow) { // most sources return the same row every time, with new values
				for (int i = 0; i < sourceNames.length; i++) {
					inputColumns[i] = input.getColumn(sourceNames[i]);
				}
				inputRow = input;
			}
			for (int i = 0; i < inputColumns.length; i++) {
				slot.input[i] = inputColumns[i].getValue();
			}
			slot.rowCount = getSourceProcessor().getRowCountColumn().getValue();
			return true;
		} finally {
			ExecutionTimer.exit();
		}
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		Row output = columns.clone();
		row.addColumns(output.getColumns(CoordinateNode.class));
		row.addColumns(output.getColumns(ValueNode.class));
		row.addColumns(output.getColumns(LevelNode.class));
		row.addColumns(output.getColumns(AttributeNode.class));
		if (getSourceProcessor() != null) {
			// use binding util to init all stuff needed for currentRow() as if running serial
			BindingUtil bindingUtil = new BindingUtil(row, functions, getSourceProcessor().getRowCountColumn(), getName());
			Row template = getSourceProcessor().current();
			bindingUtil.bindToInput(template);
			sourceNames = new String[template.size()];
			inputColumns = new IColumn[template.size()];
			for (int i = 0; i < sourceNames.length; i++) {
				sourceNames[i] = template.getColumn(i).getName();
			}
			// one engine per worker thread, which actually writes to row then
			for (int i = 0; i < threadCount; i++) {
				engines.add(new Engine(template, row, functions, getSourceProcessor().getRowCountColumn()));
			}
		}
	}

	@Override
	protected synchronized void cleanUp() {
		if (readAhead != null) {
			readAhead.close();
			readAhead = null;
		}
		for (Engine e : engines) {
			e.close();
		}
		engines.clear();
	}

}

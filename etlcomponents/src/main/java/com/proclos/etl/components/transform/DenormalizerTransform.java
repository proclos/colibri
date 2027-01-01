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

package com.proclos.etl.components.transform;

import java.util.HashSet;
import java.util.List;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.CoordinateProcessor;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.util.NamingUtil;

public class DenormalizerTransform extends AggregationTransform implements ITransform {

	private class DenormalizerProcessor extends CoordinateProcessor {

		private List<ValueNode> values;

		private HashSet<String> foundColumns = new HashSet<String>();

		public DenormalizerProcessor(IProcessor input, Row columns) {
			super(input, columns);
			if (input != null)
				input.setFacet(Facets.HIDDEN);
			values = columns.getColumns(ValueNode.class);
		}

		protected void init() throws ComponentRuntimeException {
			super.init();
			for (ValueNode avalue : values) {
				Column c = new Column();
				c.mimic(avalue);
				getRow().addColumn(c);
			}
		}

		protected int getLength() {
			return super.getLength() + values.size();
		}

		protected void fillValues(Row inputRow) throws ComponentRuntimeException {
			if (inputRow != null) {
				for (int i = 0; i < values.size(); i++) {
					ValueNode v = values.get(i);
					// note: target and input are only in inputProcessor, not in current processor row, since we created them as AttributeNodes, not as CoordinateNodes
					IColumn target = getSourceProcessor().current().getColumn(NamingUtil.internal(v.getTarget()));
					IColumn value = getRow().getColumn(v.getName());
					if (target.getValue().equals(v.getName())) {
						IColumn input = getSourceProcessor().current().getColumn(NamingUtil.internal(v.getInputName()));
						value.setValue(input.getValue());
						foundColumns.add(v.getName());
					} else {
						if (v.getValueType().equals(Double.class))
							value.setValue(0);
						else if (v.getValueType().equals(String.class)) {
							value.setValue("");
						} else
							value.setValue(null);
					}
				}
			}
		}

		protected boolean fillRow(Row row) throws Exception {
			if (values.size() > 0) {
				boolean hasData = super.fillRow(row);
				// fill value
				if (hasData) {
					fillValues(row);
				}
				return hasData;
			} else
				return super.fillRow(row);
		}

		protected String getFinishedText() {
			return "Lines denormalized from " + getLogDisplayType() + " " + getName() + ": " + getRowsAccepted();
		}

		@Override
		protected void cleanUp() {
			// Check if all
			for (int i = 0; i < values.size(); i++) {
				ValueNode v = values.get(i);
				;
				if (!foundColumns.contains(v.getName())) {
					log.info("In transform " + getName() + " the measure " + v.getName() + " has not been found in source column " + v.getTarget() + ".");
				}
			}

		}

	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor in = super.getSourceProcessor(size);
		if (isCached()) { // the output is the cached (aggregated) rows
			return initProcessor(new DenormalizerProcessor(in, getRow()), Facets.HIDDEN);
		}
		IProcessor out = initProcessor(new DenormalizerProcessor(in, getRow()), Facets.OUTPUT);
		out.setLastRow(size);
		return out;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (hasDynamicColumns()) {
			getInputUnion(1); // sets dynamic columns as side effect: only coordinates may be dynamic
		}
		return initProcessor(new DenormalizerProcessor(null, getRow()), Facets.OUTPUT).getOutputDescription();
	}

	public void init() throws InitializationException {
		super.init();
	}

}

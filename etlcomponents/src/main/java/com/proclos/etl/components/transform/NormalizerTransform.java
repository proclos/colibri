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

import java.util.List;
import java.util.regex.Pattern;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.CoordinateProcessor;

public class NormalizerTransform extends AggregationTransform {

	private class NormalizerProcessor extends CoordinateProcessor {

		private int valueSelect = 0;
		private int splitterSelect = 0;
		private Column value;
		private List<ValueNode> values;
		private String[] splitValues;

		public NormalizerProcessor(IProcessor input, Row columns) {
			super(input, columns);
			this.setSourceProcessor(input);
			values = columns.getColumns(ValueNode.class);
		}

		protected void init() throws ComponentRuntimeException {
			super.init();
			if (values.size() > 0) {
				// determine name of value column
				value = new Column(values.get(0).getValueTarget());
				// determine data type of value column. Is of type double only, if all values are numeric
				Class<?> datatype = Double.class;
				for (ValueNode avalue : values) {
					if (!avalue.getValueType().equals(datatype)) {
						datatype = String.class;
						break;
					}
				}
				value.setValueType(datatype);
				getRow().addColumn(value);
			}
		}

		protected int getLength() {
			return super.getLength() + 1;
		}

		protected boolean fillValues(Row inputRow) throws ComponentRuntimeException {
			if (inputRow != null) {
				ValueNode vn = (ValueNode) values.get(valueSelect);
				// get value from input
				Object v = getSourceProcessor().current().getColumn(super.getLength() + valueSelect).getValue();
				if (vn.getDelimiter() == null || v == null || v.toString().isEmpty()) { // simple measure
					value.setValue(v);
					valueSelect = (valueSelect + 1) % values.size();
				} else { // split measure
					if (splitValues == null) {
						splitValues = v.toString().split(Pattern.quote(vn.getDelimiter()));
						if (splitValues.length == 0) { // nothing but delimiters
							splitValues = new String[] { "" };
						}
					}
					String splitValue = splitValues[splitterSelect];
					value.setValue(splitValue);
					if (++splitterSelect == splitValues.length) {
						splitterSelect = 0;
						valueSelect = (valueSelect + 1) % values.size();
						splitValues = null;
					}
				}
				// write the value's name to target to provide the index.
				if (vn.getTarget() != null) {
					IColumn target = getRow().getColumn(vn.getTarget());
					if (target == null)
						throw new ComponentRuntimeException("Normalization column " + vn.getTarget() + " does not exists in input.");
					target.setValue(vn.getName());
				}
				String text = value.getValueAsString();
				return !(text.isEmpty() || text.equals("0"));
			}
			return true;
		}

		protected boolean fillRow(Row row) throws Exception {
			if (values.size() > 0) {
				boolean hasData = true;
				if (valueSelect == 0 && splitterSelect == 0) {
					hasData = super.fillRow(row);
				}
				if (!hasData)
					return false;
				// fill value

				if (ignoreEmpty) {
					do {
						boolean foundNonEmpty = false;
						do {
							foundNonEmpty = fillValues(row);
						} while ((valueSelect != 0 || splitterSelect != 0) && !foundNonEmpty); // the row's other measures and parts
						if (foundNonEmpty)
							return true;
						hasData = super.fillRow(row);
					} while (hasData);
					return false;
				} else {
					fillValues(row);
					return true;
				}

			} else
				return super.fillRow(row);
		}

		protected String getFinishedText() {
			return "Lines normalized from " + getLogDisplayType() + " " + getName() + ": " + getRowsAccepted();
		}

		@Override
		protected void cleanUp() {

		}

	}

	private boolean ignoreEmpty;

	protected IProcessor getOutputProcessor(IProcessor input, int size) throws ComponentRuntimeException {
		IProcessor out = initProcessor(new NormalizerProcessor(input, getRow()), Facets.OUTPUT);
		out.setLastRow(size);
		return out;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (hasDynamicColumns()) {
			getInputUnion(1); // sets dynamic columns as side effect
		}
		return initProcessor(new NormalizerProcessor(null, getRow()), Facets.OUTPUT).getOutputDescription();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			ignoreEmpty = Boolean.valueOf(getParameter("ignoreEmpty", "false"));
		} catch (ConfigurationException e) {
			throw new InitializationException(e);
		}
		if (ignoreEmpty)
			log.info("Ignore empty option set in transform " + getName());
	}

	protected void postInit() throws InitializationException {
		super.postInit();
		if (isCached()) {// cschw issue 24044: Persistence is not final result. use NTF schema to discriminate from view signature (NTF = Normalizer Transform Internal). View holds final result if
							// persisted
			getLocator().setPersistentSchema(getContextName() + "NTI");
		}
	}

}

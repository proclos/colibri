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

package com.proclos.etl.core.source.processor;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.Recoder;

public class RecodingProcessor extends Processor {

	private Row row = new Row();
	private Recoder recoder;

	public RecodingProcessor(IProcessor sourceProcessor, String sourceEncoding, String targetEncoding) {
		recoder = new Recoder();
		recoder.setRecoding(sourceEncoding, targetEncoding);
		setSourceProcessor(sourceProcessor);
	}

	/*
	 * public String getLogDisplayType() { return "recoder"; }
	 */

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (getSourceProcessor().next() != null) {
			if (recoder.isRecoding()) { // fill in in clone row. else no action necessary, since we pass through sourceprocessor row.
				for (int i = 0; i < getSourceProcessor().current().size(); i++) {
					IColumn s = getSourceProcessor().current().getColumn(i);
					IColumn t = row.getColumn(i);
					if (String.class.equals(s.getValueType())) {
						t.setValue(recoder.recode(s.getValueAsString()));
					} else {
						t.setValue(s.getValue());
					}
				}
			}
			return true;
		}
		return false;
	}

	@Override
	protected Row getRow() {
		return row;
	}

	public void setFacet(Facets facet) {
		super.setFacet(facet);
		setLogInfo(false);
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		if (recoder.isRecoding()) {
			row = getSourceProcessor().current().clone();
		} else {
			row = getSourceProcessor().current();
		}
	}

	@Override
	protected void cleanUp() {

	}

}

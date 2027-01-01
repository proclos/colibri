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

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;

public class IdProcessor extends Processor {

	public IdProcessor(IProcessor sourceProcessor) {
		setSourceProcessor(sourceProcessor);
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		return (getSourceProcessor().next() != null);
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return getSourceProcessor().current();
	}

	public void setFacet(Facets facet) {
		super.setFacet(facet);
		setLogInfo(false);
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		// nothing to init. Just identical pass through
	}

	@Override
	protected void cleanUp() {

	}

}

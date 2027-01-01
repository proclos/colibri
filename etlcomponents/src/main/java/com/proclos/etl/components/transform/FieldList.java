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

import com.proclos.etl.components.config.transform.TableTransformConfigurator;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.ColumnNameProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;

public class FieldList extends TableSource implements ITransform {

	private String alias;

	public FieldList() {
		setConfigurator(new TableTransformConfigurator());
	}

	public TableTransformConfigurator getConfigurator() {
		return (TableTransformConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		Row sourceOutput = getSourceManager().getFirst().getOutputDescription();
		return initProcessor(new ColumnNameProcessor(sourceOutput, alias), Facets.OUTPUT);
	}

	public void init() throws InitializationException {
		super.init();
		try {
			SourceManager manager = new SourceManager();
			manager.addAll(getConfigurator().getSources());
			addManager(manager);
			alias = getParameter("alias", "Column");
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

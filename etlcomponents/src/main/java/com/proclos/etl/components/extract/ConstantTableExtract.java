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

import org.jdom2.Element;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.ConstantTableProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public class ConstantTableExtract extends TableSource implements IExtract {

	private Element data;

	public ConstantTableExtract() {
		setConfigurator(new TableSourceConfigurator());
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new ConstantTableProcessor(data, size), Facets.OUTPUT);
		return processor;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return getSourceProcessor(1).current();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			data = getConfigurator().getXML().getChild("data");
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

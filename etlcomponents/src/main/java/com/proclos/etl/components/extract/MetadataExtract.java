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

import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.extract.MetadataExtractConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.AliasProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public class MetadataExtract extends TableSource implements IExtract {

	private Properties properties;

	private static final Logger log = LogManager.getLogger(MetadataExtract.class);

	public MetadataExtract() {
		setConfigurator(new MetadataExtractConfigurator());
	}

	public MetadataExtractConfigurator getConfigurator() {
		return (MetadataExtractConfigurator) super.getConfigurator();
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new AliasProcessor(getConnection().getMetadata(properties), getAliasMap()), Facets.OUTPUT);
		processor.setLastRow(size);
		return processor;

	}

	public void init() throws InitializationException {
		try {
			super.init();
			properties = getConfigurator().getProperties();
			String selector = properties.getProperty("selector");
			MetadataCriteria criteria = getConnection().getMetadataCriteria(selector);
			if (criteria == null)
				throw new InitializationException("Given selector " + selector + " is not valid");
			criteria.checkFilters(properties);
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}
}

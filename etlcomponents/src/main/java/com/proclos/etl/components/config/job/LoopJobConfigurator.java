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

package com.proclos.etl.components.config.job;

import com.proclos.etl.core.util.Errors;

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.ViewSource;

/**
 * @author Kais Haddadin
 *
 */
public class LoopJobConfigurator extends ParallelJobConfigurator {

	private ISource loopsource;

	public ISource getLoopSource() throws ConfigurationException {
		if (loopsource == null) {

			Element datasources = getXML().getChild("loops");
			List<Element> ds = datasources.getChildren("loop");
			if (ds.size() != 1) {
				throw new ConfigurationException("Only one loop source is allowed.");
			}
			for (int j = 0; j < ds.size(); j++) {
				Element e = ds.get(j);
				try {
					ISource viewSource = SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), getContext(), getContext(), e);
					loopsource = viewSource;
				} catch (CreationException ex) {
					throw new ConfigurationException(Errors.describe(ex), ex);
				}
			}
		}
		return loopsource;
	}

	public Boolean enableCrossContextCaching() {
		return Boolean.valueOf(getXML().getChildTextNormalize("enableCCC"));
	}

	public int getBulkSize() throws ConfigurationException {
		Element bulkSize = getXML().getChild("bulksize");
		if (bulkSize != null) {
			if (getParallelLocators().size() == 0) {
				throw new ConfigurationException("BulkSize can only be given if parallel job/load is used in the loop.");
			}
			int size = Integer.parseInt(bulkSize.getValue().trim());
			if (size < 1) {
				throw new ConfigurationException("Bulksize must be at least 1: " + size);
			}
			return size;
		}
		return Runtime.getRuntime().availableProcessors();
	}

}

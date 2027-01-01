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

package com.proclos.etl.components.load;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.components.config.load.DimensionConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.joc.IDimension;

public abstract class AbstractDimensionLoad extends AbstractOlapLoad {

	private static final Logger log = LogManager.getLogger(AbstractDimensionLoad.class);
	private String dimensionName;

	public DimensionConfigurator getConfigurator() {
		return (DimensionConfigurator) super.getConfigurator();
	}

	protected String getDimensionName() {
		return dimensionName;
	}

	/**
	 * gets the dimension object
	 * 
	 * @return
	 */
	protected IDimension getDimension() throws ComponentRuntimeException {
		IDimension dimension = getDatabase().getDimensionByName(getDimensionName());
		if (dimension == null) {
			getContext().fail(log, "Dimension " + getDimensionName() + " not found in database " + getDatabaseName(), null);
		}
		return dimension;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			dimensionName = getConfigurator().getDimensionName();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

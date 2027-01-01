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

package com.proclos.etl.components.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.List;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.Row;

public class SQLConfigurator extends TableSourceConfigurator implements ITransformConfigurator {

	private Row row = new Row();
	private TransformConfigUtil util;

	public Row getRow() throws ComponentRuntimeException {
		return row;
	}

	public List<IComponent> getSources() throws ConfigurationException {
		return util.getSources();
	}

	public List<IComponent> getFunctions() throws ConfigurationException {
		return util.getFunctions();
	}

	public boolean isPersistent() {
		return getXML().getChild("query").getAttributeValue("persist", "false").equalsIgnoreCase("true");
	}

	public void configure() throws ConfigurationException {
		super.configure();
		try {
			util = new TransformConfigUtil(getXML(), getLocator(), getContext());
		} catch (Exception e) {
			throw new ConfigurationException("Failed to configure transform " + getName() + ": " + Errors.describe(e), e);
		}
	}
}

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

package com.proclos.etl.components.config.load;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.load.LoadConfigurator;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.persistence.PersistorDefinition.AggregateModes;

public class RelationalConfigurator extends LoadConfigurator {

	public String getTableName() throws ConfigurationException {
		Element table = getXML().getChild("table");
		if (table != null) {
			String name = table.getAttributeValue("name", getName()).trim();
			return name;
		}
		return getName();
	}

	public String getSchemaName() throws ConfigurationException {
		Element table = getXML().getChild("table");
		if (table != null) {
			String schema = table.getAttributeValue("schema", "").trim();
			return schema;
		}
		return null;
	}

	public Map<String, UpdateModes> getUpateStrategy() throws ConfigurationException {
		HashMap<String, UpdateModes> result = new HashMap<String, UpdateModes>();
		Element update = getXML().getChild("table");
		if (update != null) {
			List<Element> columns = update.getChildren("column");
			for (int i = 0; i < columns.size(); i++) {
				Element c = columns.get(i);
				String name = c.getAttributeValue("nameref");
				String m = c.getAttributeValue("mode");
				UpdateModes mode = UpdateModes.none;
				if (m != null) {
					if (m.equalsIgnoreCase("numeric"))
						m = UpdateModes.sum.toString();
					if (m.equalsIgnoreCase("text"))
						m = UpdateModes.last.toString();
					mode = UpdateModes.valueOf(m);
				}
				result.put(name, mode);
			}
		}
		return result;
	}

	public boolean usePlainNames() throws ConfigurationException {
		Element table = getXML().getChild("table");
		if (table != null) {
			return table.getAttributeValue("plain", "false").equalsIgnoreCase("true");
		}
		return false;
	}

	public AggregateModes getAggregationMode() throws ConfigurationException {
		boolean doAggregate = false;
		Element table = getXML().getChild("table");
		if (table != null) {
			doAggregate = !table.getAttributeValue("aggregate", "false").equalsIgnoreCase("false");
		}
		return (doAggregate ? AggregateModes.bulk : AggregateModes.none);
	}

}

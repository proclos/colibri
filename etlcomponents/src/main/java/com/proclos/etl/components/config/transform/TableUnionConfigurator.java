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

package com.proclos.etl.components.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.Row;

public class TableUnionConfigurator extends TableSourceConfigurator implements ITransformConfigurator {

	private Row row;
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

	public List<Element> getLoopElements() throws ConfigurationException {
		List<Element> loops = getChildren(getXML(), "loop");
		if (loops.size() > 1)
			throw new ConfigurationException("Only one Loop Source allowed.");
		return loops;
	}

	public int getParallel() {
		String p = getXML().getChildTextNormalize("parallel");
		if (p != null) {
			return Integer.parseInt(p);
		}
		return 1;
	}

	public boolean isStreaming() {
		String p = getXML().getChildTextNormalize("streaming");
		if (p != null) {
			return Boolean.parseBoolean(p);
		}
		return false;
	}

	public Boolean enableCrossContextCaching() {
		return Boolean.valueOf(getXML().getChildTextNormalize("enableCCC"));
	}

	public void configure() throws ConfigurationException {
		try {
			setName(getXML().getAttributeValue("name"));
			util = new TransformConfigUtil(getXML(), getLocator(), getContext());
			if (getXML().getChild("target") != null) {
				row = new Row();
				List<Element> coordinate = getChildren(getXML().getChild("target"), "coordinate");
				for (Element column : coordinate) {
					util.setCoordinate(row, column, "none");
				}
			}
			setAliasMap(new AliasMap());
		} catch (Exception e) {
			throw new ConfigurationException("Failed to configure transform " + getName() + ": " + Errors.describe(e), e);
		}
	}
}

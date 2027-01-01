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

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.NamingUtil;

public class TreeLEConfigurator extends TreePCConfigurator implements ITransformConfigurator {

	protected Row setColumns() throws ConfigurationException {
		Row manager = new Row();
		setCoordinate(manager, getTarget().getChild("level"), NamingUtil.getElementnameLevel());
		setCoordinate(manager, getTarget().getChild("element"), NamingUtil.getElementnameElement());
		setWeight(manager, getTarget().getChild("weight"));
		setType(manager, getTarget().getChild("type"));
		List<Element> attributes = getChildren(getTarget(), "attribute");
		for (Element a : attributes)
			setAttribute(manager, a);
		return manager;
	}

	public Views getFormat() throws ConfigurationException {
		return Views.LEWTA;
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}

}

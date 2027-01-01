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

package com.proclos.etl.core.config.source;

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.filter.RowFilter;

/**
 * Configurator Class for particular Views on Sources, which enables the (largely) unified handling of table based and tree based sources
 * 
 * @author Christian Schwarzinger
 *
 */
public class ViewSourceConfigurator extends TreeSourceConfigurator {

	protected void setName() throws ConfigurationException {
		setName(getXML().getAttributeValue("nameref"));
	}

	/**
	 * gets the underlying source to be viewed.
	 * 
	 * @return the underlying source
	 * @throws ConfigurationException
	 */
	public ISource getSource() throws ConfigurationException {
		ISource datasource = null;
		String name = getXML().getAttributeValue("nameref");
		datasource = (ISource) getContext().getComponent(getLocator().getRootLocator().add(ITypes.Sources).add(name));
		return datasource;
	}

	protected String getSorter() throws ConfigurationException {
		Element sorter = getXML().getChild("sorter");
		StringBuffer orderString = new StringBuffer();
		if (sorter != null) {
			orderString.append(" order by");
			List<Element> inputs = sorter.getChildren("input");
			for (int i = 0; i < inputs.size(); i++) {
				Element input = inputs.get(i);
				if (input != null) {
					String order = input.getAttributeValue("order", "asc");
					String alias = input.getAttributeValue("nameref");
					orderString.append(" " + escapeName(alias) + " " + order);
					if (i < inputs.size() - 1)
						orderString.append(",");
				}
			}
		}
		return orderString.toString();
	}

	/**
	 * gets the filter to be applied on the underlying source
	 * 
	 * @return the filter object
	 * @throws ConfigurationException
	 */
	public RowFilter getFilter() throws ConfigurationException {
		FilterConfigurator util = new FilterConfigurator(getContext(), getParameter());
		return util.getFilter(getXML().getChild("filter"));
	}

	protected void setSortQuery() throws ConfigurationException {
		String query = getQuery();
		String sorter = getSorter();
		Locator loc = getLocator().clone().add(getName());
		if (!sorter.equals("")) {
			if (query == null) {
				setQuery("select * from " + loc.getPersistentName() + sorter);
			} else {
				int pos = query.lastIndexOf("order by");
				if (pos == -1)
					setQuery(query + sorter);
				else
					setQuery(query.substring(0, pos) + sorter);
			}
		}
	}

	/**
	 * gets the format an underlying tree source should be rendered in
	 */
	public Views getFormat() throws ConfigurationException {
		return getFormat(getXML().getAttributeValue("format"), Views.NONE.toString());
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setSortQuery();
	}

}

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

package com.proclos.etl.components.config.extract;

import org.jdom2.Element;

import com.proclos.etl.components.common.JsonQuery;
import com.proclos.etl.components.common.JsonQuery.QueryTree;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;

public class JsonExtractConfigurator extends TableSourceConfigurator {

	private QueryTree queryTree;

	protected void setQueryData() throws ConfigurationException {

		Element query = getXML().getChild("query");
		queryTree = new JsonQuery().parseQuery(query);
	}

	public QueryTree getQueryTree() {
		return queryTree;
	}

	/**
	 * configure the source by configuring the super class, and setting the level and the fields
	 */
	public void configure() throws ConfigurationException {
		super.configure();
		setQueryData();
	}

}

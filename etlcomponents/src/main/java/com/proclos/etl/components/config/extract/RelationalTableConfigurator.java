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

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.util.NamingUtil;

public class RelationalTableConfigurator extends TableSourceConfigurator {

	public class OutputColumn {
		public String name;
		public String aggregate;
	}

	private String tableName;
	private String schemaName;
	private String querySuffix;
	private List<OutputColumn> coordinates;
	private List<OutputColumn> measures;
	private String quote;

	private boolean isDistinct;

	public List<OutputColumn> getCoordinates() {
		return coordinates;
	}

	public List<OutputColumn> getMeasures() {
		return measures;
	}

	public String getSchemaName() {
		return schemaName;
	}

	public String getTableName() {
		return tableName;
	}

	public String getQuerySuffix() {
		return querySuffix;
	}

	public boolean isDisctinct() {
		return isDistinct;
	}

	public String getFixQuote() {
		return quote;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		// Table and Schema
		Element tableEl = getXML().getChild("table");
		tableName = tableEl.getAttributeValue("name").trim();
		if (tableEl.getAttributeValue("schema") != null)
			schemaName = tableEl.getAttributeValue("schema");
		isDistinct = tableEl.getAttributeValue("distinct", "false").equals("true");
		// Characteristic
		coordinates = new ArrayList<OutputColumn>();
		for (Element chaElement : getChildren(getXML(), "column")) {
			OutputColumn col = new OutputColumn();
			col.name = chaElement.getAttributeValue("name").trim();
			coordinates.add(col);
		}
		// KeyFigures
		measures = new ArrayList<OutputColumn>();
		for (Element kyfElement : getChildren(getXML(), "measure")) {
			OutputColumn col = new OutputColumn();
			col.name = kyfElement.getAttributeValue("name").trim();
			col.aggregate = kyfElement.getAttributeValue("aggregate");
			if (col.aggregate != null) {
				col.aggregate = col.aggregate.trim().toUpperCase();
			}
			measures.add(col);
		}
		querySuffix = getQuery();
		// In general quote should be retrieved from connection directly
		quote = getXML().getChildTextNormalize("quote");
		if (quote != null) {
			quote = quote.replaceAll(NamingUtil.spaceValue(), " ");
		}

	}

}

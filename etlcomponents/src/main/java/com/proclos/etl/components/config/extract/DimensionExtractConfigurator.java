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

package com.proclos.etl.components.config.extract;

import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.util.NamingUtil;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class DimensionExtractConfigurator extends TreeSourceConfigurator {

	private String dimName;
	private boolean withAttributes;
	private boolean filterWithAttributes;

	public DimensionFilterDefinition getDimensionFilterDefinition() throws ConfigurationException {
		Element query = getXML().getChild("query");
		Element dimension = null;
		if (query != null)
			dimension = query.getChild("dimension");
		DimensionFilterDefinition dfd = new DimensionFilterDefinition(getContext(), dimension, null, FilterModes.rootToBases);
		for (TreeCondition c : dfd.getAllConditions()) {
			if (!c.getFieldName().equals(NamingUtil.getElementnameElement())) {
				filterWithAttributes = true;
				break;
			}
		}
		return dfd;
	}

	protected void setDimension() {
		Element dimension = null;
		Element query = getXML().getChild("query");
		if (query != null)
			dimension = query.getChild("dimension");
		dimName = getName();
		if (dimension != null)
			dimName = dimension.getAttributeValue("name").trim();

		Element withAtt = getXML().getChild("withAttributes");
		if (withAtt != null) {
			if (withAtt.getValue().equals("false")) {
				withAttributes = false;
			}
		}
	}

	public boolean getWithAttributes() throws ConfigurationException {
		return withAttributes;
	}

	public boolean hasAttributesFilter() throws ConfigurationException {
		return filterWithAttributes;
	}

	public String getDimensionName() throws ConfigurationException {
		return dimName;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		withAttributes = true;
		setDimension();
	}

	public Element convertXml(Element xml) {
		Element query = xml.getChild("query");
		if (query != null) {
			List<Element> dimensions = getChildren(query, "dimension");
			for (Element d : dimensions) {
				ConfigConverter.wrapFilterConditions(d); // conditions directly under the dimension: the notation before blocks
				for (Element block : d.getChildren("conditions", d.getNamespace())) {
					ConfigConverter.convertFilterCondition(block);
				}
			}
		}
		return xml;
	}

}

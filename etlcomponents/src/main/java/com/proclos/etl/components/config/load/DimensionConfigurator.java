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

import java.util.LinkedHashMap;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.load.LoadConfigurator;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.util.DimensionMetadataUtil;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class DimensionConfigurator extends LoadConfigurator {

	public String getDimensionName() throws ConfigurationException {
		String name = getName();
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			name = dimension.getAttributeValue("name", name).trim();
		}
		return name;
	}

	public String getRestrictionAttribute() {
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			return dimension.getAttributeValue("master", "").trim();
		}
		return "";
	}

	public boolean deactivateRules() throws ConfigurationException {
		boolean deactivateRules = false;
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			deactivateRules = Boolean.valueOf(dimension.getAttributeValue("deactivateRules", "false"));
		}
		return deactivateRules;
	}

	private Modes getImplicitMode() throws ConfigurationException {
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			return (dimension.getChildren().size() > 0) ? null : getMode();
		} else
			return getMode();
	}

	public Modes getElementsMode() throws ConfigurationException {
		Modes result = getImplicitMode();
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			Element elements = dimension.getChild("elements");
			if (elements != null) {
				String mode = elements.getAttributeValue("mode", getMode().toString());
				result = parseMode(mode);
			}
		}
		return result;
	}

	public Modes getHierarchyMode() throws ConfigurationException {
		Modes result = getImplicitMode();
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			Element elements = dimension.getChild("consolidations");
			if (elements != null) {
				String mode = elements.getAttributeValue("mode", getMode().toString());
				result = parseMode(mode);
			}
		}
		return result;
	}

	public Modes getAttributesMode() throws ConfigurationException {
		Modes result = getImplicitMode();
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			Element elements = dimension.getChild("attributes");
			if (elements != null) {
				String mode = elements.getAttributeValue("mode", getMode().toString());
				result = parseMode(mode);
			}
		}
		return result;
	}

	public int getElementBulkSize() throws ConfigurationException {
		return Integer.parseInt(getParameter("elementBulkSize", String.valueOf(10000)));
	}

	public int getAttributeBulkSize() throws ConfigurationException {
		return Integer.parseInt(getParameter("attributeBulkSize", String.valueOf(10000)));
	}

	// not used anymore
	public int getConsolidateBulkSize() throws ConfigurationException {
		return Integer.parseInt(getParameter("consolidateBulkSize", String.valueOf(10000)));
	}

	public String getDimensionType() {
		String type = DimensionMetadataUtil.DimensionTypes.NORMAL.toString();
		Element dimension = getXML().getChild("dimension");
		if (dimension != null) {
			type = dimension.getAttributeValue("type", type).trim();
		}
		return type;
	}

	/**
	 * The meanings the designer gives per element ({@code <meanings><meaning element="…">text</meaning></meanings>}, at
	 * the load's level: a child of {@code <dimension>} would change {@link #getImplicitMode()}), in their order; blank
	 * ones left out.
	 */
	public Map<String, String> getMeanings() {
		Map<String, String> result = new LinkedHashMap<>();
		Element meanings = getXML().getChild("meanings");
		if (meanings != null) {
			for (Element m : meanings.getChildren("meaning")) {
				String element = m.getAttributeValue("element", "").trim();
				String text = m.getTextNormalize();
				if (!element.isEmpty() && !text.isEmpty()) {
					result.put(element, text);
				}
			}
		}
		return result;
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}
}

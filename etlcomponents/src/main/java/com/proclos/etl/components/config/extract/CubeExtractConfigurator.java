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

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.source.filter.RegexEvaluator;
import com.proclos.etl.core.util.NamingUtil;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class CubeExtractConfigurator extends TableSourceConfigurator {

	protected String cubeName;
	protected String valueName = NamingUtil.internal("Value");
	private boolean useRules;
	private boolean ignoreEmptyCells;
	private CellType celltype = CellType.BOTH;
	public String blockDefinition;
	private boolean isDrillthrough;
	private boolean mapDrillthroughIds;
	private FilterModes defaultMode;

	// equivalent to palojlib.interfaces.ICube.CellsExportType but required for CubeExtractLegacy
	public static enum CellType {
		BOTH, ONLY_NUMERIC, ONLY_STRING
	}

	public List<DimensionFilterDefinition> getFilterDefinitions() throws ConfigurationException {
		ArrayList<DimensionFilterDefinition> definitions = new ArrayList<DimensionFilterDefinition>();
		Element query = getXML().getChild("query");
		if (query != null) {
			List<Element> dimensions = getChildren(query, "dimension");
			for (Element e : dimensions) {
				DimensionFilterDefinition definition = new DimensionFilterDefinition(getContext(), e, null, getDefaultConditionMode());
				// if there is no filter in this dimension, a new filter is added that keeps only the base cells
				if (definition.getAllConditions().size() == 0) {
					definition.addTreeCondition("ACCEPT", new RegexEvaluator(".", false), FilterModes.onlyNodes, NamingUtil.getElementnameElement());
				}
				// else{
				// check if the filters return only base cells, if not set baseCellsOnly to false
				// for(ConditionExtended ce : definition.getConditionsExtended())
				// if( !ce.getFilterMode().equals(FilterModes.onlyBases) || !defaultFilterMode.equals(FilterModes.onlyBases))
				// baseCellsOnly = false;
				// }
				definitions.add(definition);
			}
		}
		return definitions;
	}

	/** The mode of conditions without one, as declared in the component's XSD. */
	protected FilterModes getDefaultConditionMode() {
		return FilterModes.onlyBases;
	}

	protected void setCube() {
		Element cube = null;
		Element query = getXML().getChild("query");
		if (query != null) {
			useRules = Boolean.parseBoolean(query.getAttributeValue("useRules", "false"));
			ignoreEmptyCells = Boolean.parseBoolean(query.getAttributeValue("ignoreEmptyCells", "true"));
			isDrillthrough = Boolean.parseBoolean(query.getAttributeValue("drillthrough", "false"));
			mapDrillthroughIds = Boolean.parseBoolean(query.getAttributeValue("mapDrillthroughIds", "false"));

			if (query.getAttribute("celltype") != null) {
				String celltypevalue = query.getAttribute("celltype").getValue().toUpperCase();
				celltype = CellType.valueOf(celltypevalue);
			}
			defaultMode = FilterModes.valueOf(query.getAttributeValue("defaultMode", "onlyBases"));
			blockDefinition = query.getChildTextTrim("blocksize");
			cube = query.getChild("cube");
		}
		cubeName = getName();
		if (cube != null) {
			cubeName = cube.getAttributeValue("name").trim();
			valueName = cube.getAttributeValue("valuename", valueName).trim();
		}
	}

	public String getCubeName() {
		return cubeName;
	}

	public boolean getUseRules() {
		return useRules;
	}

	public boolean getIgnoreEmptyCells() {
		return ignoreEmptyCells;
	}

	public String getValueName() {
		return valueName;
	}

	public CellType getCellType() {
		return celltype;
	}

	public String getBlockDefinition() {
		return blockDefinition;
	}

	public boolean isDrillthrough() {
		return isDrillthrough;
	}

	public boolean isMapDrillthroughIds() {
		return mapDrillthroughIds;
	}

	public FilterModes getDefaultMode() {
		return defaultMode;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setCube();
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
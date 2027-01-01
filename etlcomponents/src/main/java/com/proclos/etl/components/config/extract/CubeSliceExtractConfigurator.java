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

import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import com.proclos.etl.core.util.Errors;

import java.util.Random;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;

public class CubeSliceExtractConfigurator extends CubeExtractConfigurator {

	Random rand = null;
	int min = 0;
	int max = 0;

	public enum NO_FILTER_MODE {
		generateRoots, generateBases, exclude, emptySource
	}

	NO_FILTER_MODE mode;
	private String fixValue = "0";
	private boolean isRandomPaths;

	@Override
	protected FilterModes getDefaultConditionMode() {
		return FilterModes.onlyNodes;
	}

	public NO_FILTER_MODE getNoFilterMode() {
		return mode;
	}

	public boolean isRandomPaths() {
		return isRandomPaths;
	}

	public String getFixValue() {
		if (rand != null) {
			return String.valueOf(rand.nextDouble() * ((double) max - (double) min) + min);
		}
		return fixValue;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		Element cube = null;
		Element query = getXML().getChild("query");
		if (query != null) {
			mode = NO_FILTER_MODE.valueOf(query.getAttributeValue("mode", "exclude"));
			isRandomPaths = Boolean.parseBoolean(query.getAttributeValue("randomPaths", "false"));
			cube = query.getChild("cube");
		}
		cubeName = getName();
		if (cube != null) {
			cubeName = cube.getAttributeValue("name").trim();
			valueName = cube.getAttributeValue("valuename", valueName).trim();
			fixValue = cube.getAttributeValue("fixValue", "0").trim();
			if (fixValue.startsWith("#random")) {
				try {
					min = Integer.parseInt(fixValue.substring(8, fixValue.indexOf(',')));
					max = Integer.parseInt(fixValue.substring(fixValue.indexOf(',') + 1, fixValue.length() - 1));
					if (min >= max) {
						throw new Exception("the minimum value is greater or equal to the maximum one");
					}
					rand = new Random();
				} catch (Exception e) {
					throw new ConfigurationException("Error while evaluating the " + fixValue + " expression: " + Errors.describe(e), e);
				}
			}
		}
	}

}
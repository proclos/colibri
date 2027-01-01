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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ConsolidationMode;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * Basic Configurator class for Sources based on trees and thus providing multiple rendering possibilities as tables.
 * 
 * @author Christian Schwarzinger
 *
 */
public class TreeSourceConfigurator extends TableSourceConfigurator {

	private static final Logger log = LogManager.getLogger(TreeSourceConfigurator.class);
	private TreeManager manager;

	private double parseWeight(String element, String weight) throws ConfigurationException {
		try {
			return Double.parseDouble(weight.trim());
		} catch (NumberFormatException e) {
			throw new ConfigurationException("The weight of element " + element + " is not a number: " + weight, e);
		}
	}

	protected ElementType getElementType(String name) {
		if ("string".equalsIgnoreCase(name) || "text".equalsIgnoreCase(name) || "alias".equalsIgnoreCase(name))
			return ElementType.ELEMENT_STRING;
		return ElementType.ELEMENT_NUMERIC;
	}

	private void processNodeAttributes(ITreeManager manager, IElement node, List<Element> attributes) throws ConfigurationException {
		for (int j = 0; j < attributes.size(); j++) {
			Element attribute = attributes.get(j);
			String name = attribute.getAttributeValue("name", attribute.getName());
			String type = attribute.getAttributeValue("type", "string");
			Attribute a = manager.addAttribute(name, getElementType(type));
			manager.addAttributeValue(a, node, attribute.getTextTrim());
		}
	}

	private void processNodes(List<Element> children, ITreeManager manager, IElement parent) throws ConfigurationException {
		for (int i = 0; i < children.size(); i++) {
			Element child = children.get(i);
			String name = child.getAttributeValue("name");
			String weightString = child.getAttributeValue("weight", "1");
			IElement c = manager.addBaseElement(name, getElementType(child.getAttributeValue("type")));
			manager.addConsolidation(parent, c, parseWeight(name, weightString));
			processNodeAttributes(manager, c, child.getChildren("attribute"));
			processNodeAttributes(manager, c, child.getChildren("rule"));
			processNodes(child.getChildren("constant"), manager, c);
		}
		manager.commitConsolidations();
		manager.commitAttributeValues();
	}

	protected void setNodes() throws ConfigurationException {
		processNodes(getChildren(getXML(), "constant"), manager, null);
	}

	/**
	 * gets the Tree Node Manager, which manages the internal tree representation
	 * 
	 * @return the Tree Node Manager
	 */
	public ITreeManager getNodeManager() {
		return manager;
	}

	/**
	 * return the default format the tree should be rendered in
	 */
	public Views getFormat() throws ConfigurationException {
		return Views.FH;
	}

	public ConsolidationMode getConsolidationMode() {
		String mode = getXML().getChildTextNormalize("consolidationMode");
		if (mode != null) {
			try {
				return ConsolidationMode.valueOf(mode.toUpperCase());
			} catch (Exception e) {
				log.warn("Invalid consolidation mode: " + mode);
			}
		}
		return ConsolidationMode.MULTIPLE;
	}

	public Map<String, Boolean> getSorterDefintion() {
		Map<String, Boolean> result = new LinkedHashMap<String, Boolean>();
		Element sorter = getXML().getChild("sorter");
		if (sorter != null) {
			for (Element input : getChildren(sorter, "input")) {
				String direction = input.getAttributeValue("order", "asc");
				if (!"none".equalsIgnoreCase(direction)) {
					result.put(input.getAttributeValue("name"), input.getAttributeValue("order", "asc").equalsIgnoreCase("desc"));
				}
			}
		}
		return result;
	}

	public boolean isSortPositions() {
		Element sorter = getXML().getChild("sorter");
		if (sorter != null)
			return Boolean.parseBoolean(sorter.getAttributeValue("sortPositions", "false"));
		return false;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		manager = new TreeManager(getName());
		manager.setConsolidationMode(getConsolidationMode());
		boolean autocommit = manager.isAutoCommit();
		manager.setAutoCommit(false);
		setNodes();
		manager.setAutoCommit(autocommit);
	}

}

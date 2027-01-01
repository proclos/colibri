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

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.config.transform.ColumnConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.LevelNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement.ElementType;

public class TreeConfigurator extends TreeSourceConfigurator implements ITransformConfigurator, IAttributeProvider {

	private Row row;
	private TransformConfigUtil util;
	private LinkedHashMap<String, Attribute> attributesMap = new LinkedHashMap<String, Attribute>();

	public Row getRow() {
		return row;
	}

	public List<IComponent> getSources() throws ConfigurationException {
		return util.getSources();
	}

	public List<IComponent> getFunctions() throws ConfigurationException {
		return util.getFunctions();
	}

	private Element getTarget() {
		return getXML().getChild("target");
	}

	protected void setAttributes(Row row, String levelName, List<Element> attributes) throws ConfigurationException {
		ColumnConfigurator conf = new ColumnConfigurator(getName());
		for (int k = 0; k < attributes.size(); k++) {
			Element attribute = attributes.get(k);
			String ainputName = conf.getInputName(attribute);
			String aname = conf.getColumnName(attribute, ainputName);
			if (row.getColumn(levelName, LevelNode.class).getAttribute(aname) != null) {
				throw new ConfigurationException("Attribute " + aname + " has more than one input assigned at " + levelName);
			}
			String avalue = conf.getInputValue(attribute);
			Attribute definition = attributesMap.get(aname);
			if (definition == null) {
				throw new ConfigurationException("Attribute " + aname + " is not defined in the attributes list.");
			}

			AttributeNode acolumn = ColumnNodeFactory.getInstance().createAttributeNode(definition, new Column(ainputName));
			row.getColumn(levelName, LevelNode.class).setAttribute(acolumn);
			// value is not null if and only if attribute is constant
			if (avalue != null)
				acolumn.setValue(avalue);
		}
	}

	private Double getWeight(String weight) throws ConfigurationException {
		try {
			return Double.parseDouble(weight);
		} catch (NumberFormatException e) {
			throw new ConfigurationException("Constant weight in transform " + getName() + " is not numeric.", e);
		}
	}

	public ElementType getGlobalElementType() {
		return getTarget().getAttributeValue("type", "numeric").equalsIgnoreCase("numeric") ? ElementType.ELEMENT_NUMERIC : ElementType.ELEMENT_STRING;
	}

	protected Row setLevels() throws ConfigurationException {
		Row row = new Row();
		ColumnConfigurator conf = new ColumnConfigurator(getName());
		List<Element> columns = getChildren(getTarget(), "level");
		for (int j = 0; j < columns.size(); j++) {
			Element column = columns.get(j);
			String inputName = conf.getInputName(column);
			String name = conf.getColumnName(column, "level" + (j + 1));
			String value = conf.getInputValue(column);
			if (inputName.equals(NamingUtil.skipColumn()))
				continue;
			LevelNode l = ColumnNodeFactory.getInstance().createLevelNode(name, new Column(inputName));
			l.setElementType(getGlobalElementType());
			// value is not null if and only if column is constant
			if (value != null)
				l.setValue(value);
			// l.setFallbackDefault(ldefault);
			// special notation for weight
			Element weight = column.getChild("weight");
			if (weight != null) {
				if (weight.getAttributeValue("nameref") != null)
					l.setWeight(weight.getAttributeValue("nameref"));
				if (weight.getAttributeValue("constant") != null)
					l.setWeight(getWeight(weight.getAttributeValue("constant")));
			}
			row.addColumn(l);
			// attributes for Level-Nodes
			setAttributes(row, name, getChildren(column, "attribute", "attributes"));
		}
		return row;
	}

	public Views getFormat() throws ConfigurationException {
		return Views.FH;
	}

	public String getDefaultElement() {
		return getTarget().getAttributeValue("default");
	}

	public Boolean getSkipEmptyLevel() {
		return Boolean.parseBoolean(getTarget().getAttributeValue("skipEmpty", "true"));
	}

	public String getDefaultParentElement() {
		return getTarget().getAttributeValue("parent");
	}

	public void configure() throws ConfigurationException {
		super.configure();
		util = new TransformConfigUtil(getXML(), getLocator(), getContext());
		calculateAttributes();
		row = setLevels();

	}

	public Collection<Attribute> getAttributes() {
		return attributesMap.values();
	}

	public Collection<Attribute> calculateAttributes() throws ConfigurationException {

		List<Element> columns = getChildren(getTarget().getChild("attributes"), "attribute");
		for (int j = 0; j < columns.size(); j++) {
			Element attcolumn = columns.get(j);
			ElementType elementType = ElementType.ELEMENT_STRING;
			if (attcolumn.getAttributeValue("type", "string").equalsIgnoreCase("numeric")) {
				elementType = ElementType.ELEMENT_NUMERIC;
			}
			String name = attcolumn.getAttributeValue("name");
			if (attributesMap.containsKey(name))
				throw new ConfigurationException("Attribute \"" + name + "\" exists more than once.");

			Attribute definition = new Attribute(name, elementType);
			attributesMap.put(name, definition);
		}
		return attributesMap.values();
	}
}

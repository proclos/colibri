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
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.config.transform.ColumnConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement.ElementType;

public class TreePCConfigurator extends TreeSourceConfigurator implements ITransformConfigurator {

	private Row row;
	private TransformConfigUtil util;

	public Row getRow() {
		return row;
	}

	public List<IComponent> getSources() throws ConfigurationException {
		return util.getSources();
	}

	public List<IComponent> getFunctions() throws ConfigurationException {
		return util.getFunctions();
	}

	protected Element getTarget() {
		return getXML().getChild("target");
	}

	protected AttributeNode setAttribute(Row row, Element element) throws ConfigurationException {
		ColumnConfigurator conf = new ColumnConfigurator(getName());
		String inputName = conf.getInputName(element);
		String name = conf.getColumnName(element, inputName);
		String value = conf.getInputValue(element);

		ElementType elementType = element.getAttributeValue("type", "string").equalsIgnoreCase("numeric") ? ElementType.ELEMENT_NUMERIC
				: ElementType.ELEMENT_STRING;
		;
		// define as attribute
		Attribute definition = new Attribute(name, elementType);
		AttributeNode acolumn = ColumnNodeFactory.getInstance().createAttributeNode(definition, new Column(inputName));
		if (value != null)
			acolumn.setValue(value);
		row.addColumn(acolumn);
		return acolumn;
	}

	protected CoordinateNode setCoordinate(Row manager, Element element, String name) throws ConfigurationException {
		ColumnConfigurator conf = new ColumnConfigurator(getName());
		String inputName = conf.getInputName(element);
		String value = conf.getInputValue(element);
		if (element.getName().equals("type") && conf.isInputConstant(element) && (!value.equalsIgnoreCase("N") && !value.equalsIgnoreCase("S")))
			throw new ConfigurationException("Type can only have values N or S.");
		CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode(name, new Column(inputName));
		// value is not null if and only if column is constant
		if (value != null)
			c.setValue(value);
		manager.addColumn(c);
		return c;
	}

	protected CoordinateNode setWeight(Row manager, Element weight) throws ConfigurationException {
		if (weight != null)
			return setCoordinate(manager, weight, NamingUtil.getElementnameWeight());
		CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameWeight(), null);
		c.setValue(1);
		manager.addColumn(c);
		return c;
	}

	protected CoordinateNode setType(Row manager, Element type) throws ConfigurationException {
		if (type != null)
			return setCoordinate(manager, type, NamingUtil.getElementnameNodeType());
		CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameNodeType(), null);
		c.setValue("N");
		manager.addColumn(c);
		return c;
	}

	protected Row setColumns() throws ConfigurationException {
		Row manager = new Row();
		setCoordinate(manager, getTarget().getChild("parent"), NamingUtil.getElementnameParent());
		setCoordinate(manager, getTarget().getChild("child"), NamingUtil.getElementnameChild());
		setWeight(manager, getTarget().getChild("weight"));
		setType(manager, getTarget().getChild("type"));
		List<Element> attributes = getChildren(getTarget(), "attribute");
		for (Element a : attributes)
			setAttribute(manager, a);
		return manager;
	}

	public Views getFormat() throws ConfigurationException {
		return Views.PCWA;
	}

	public String getDefaultElement() {
		return getTarget().getAttributeValue("default");
	}

	public String getDefaultParentElement() {
		return getTarget().getAttributeValue("parent");
	}

	public void configure() throws ConfigurationException {
		super.configure();
		util = new TransformConfigUtil(getXML(), getLocator(), getContext());
		row = setColumns();
	}

}

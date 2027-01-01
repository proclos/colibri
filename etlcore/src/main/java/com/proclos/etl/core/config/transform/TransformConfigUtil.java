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

package com.proclos.etl.core.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.CoordinateNode.Orders;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.ViewSource;
import com.proclos.etl.core.util.NamingUtil;

/**
 * Helper class for the configuration of transforms.
 * 
 * @author Christian Schwarzinger
 *
 */
public class TransformConfigUtil {

	private Element xml;
	private Locator locator;
	private IContext context;
	private HashMap<String, IComponent> sources;
	private ArrayList<IComponent> functions;
	private ArrayList<IComponent> orderedSources;

	public TransformConfigUtil(Element xml, Locator locator, IContext context) {
		this.xml = xml;
		this.locator = locator.clone().add(xml.getAttributeValue("name"));
		this.context = context;
	}

	protected Locator getLocator() {
		return locator.clone();
	}

	protected Element getXML() {
		return xml;
	}

	/**
	 * gets the sources specified as input for this transform. Order is as specified in the XML
	 * 
	 * @return the sources
	 * @throws ConfigurationException
	 */
	public List<IComponent> getSources() throws ConfigurationException {
		getSourcesLookup();
		return orderedSources;
	}

	/**
	 * gets the sources used as input mapped by their original name. This is useful, when views use other names than the underlying sources. At the moment this is not the case
	 * 
	 * @return the sources mapped by their original name
	 * @throws ConfigurationException
	 */
	public HashMap<String, IComponent> getSourcesLookup() throws ConfigurationException {
		if (sources == null) {
			orderedSources = new ArrayList<IComponent>();
			sources = new HashMap<String, IComponent>();
			Element datasources = getXML().getChild("sources");
			List<Element> ds = datasources.getChildren("source");
			for (int j = 0; j < ds.size(); j++) {
				Element e = ds.get(j);
				String sourceName = e.getAttributeValue("nameref");
				if (locator.getName().equals(sourceName))
					throw new ConfigurationException("Circular reference in transform " + locator.getName());
				try {
					ISource viewSource = SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), context, context, e);
					sources.put(sourceName, viewSource);
					orderedSources.add(viewSource);
				} catch (CreationException ex) {
					throw new ConfigurationException(Errors.describe(ex), ex);
				}
			}
		}
		return sources;
	}

	/**
	 * gets the functions defined for this transform
	 * 
	 * @return the functions
	 * @throws ConfigurationException
	 */
	public List<IComponent> getFunctions() throws ConfigurationException {
		if (functions == null) {
			functions = new ArrayList<IComponent>();
			Element transforms = getXML().getChild("functions");
			if (transforms != null) {
				List<Element> ds = transforms.getChildren("function");
				for (int j = 0; j < ds.size(); j++) {
					Element transformer = ds.get(j);
					String name = transformer.getAttributeValue("name");
					IComponent function = context.getComponent(getLocator().add(ITypes.Functions).add(name));
					if (functions.contains(function))
						throw new ConfigurationException("Function " + name + " is defined more than once.");
					functions.add(function);
				}
			}
		}
		return functions;
	}

	public void setCoordinate(Row manager, Element column, String defaultAggregate) throws ConfigurationException {
		ColumnConfigurator conf = new ColumnConfigurator(getLocator().getName());
		String inputName = conf.getInputName(column);
		String name = conf.getColumnName(column, inputName);
		String value = conf.getInputValue(column);
		// Skip coordinates with name #skipColumn
		if (name.equals(NamingUtil.skipColumn()))
			return;
		if (manager.getColumn(name) != null)
			throw new ConfigurationException("Coordinate \"" + name + "\" exists more than once.");
		CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode(name, new Column(inputName));
		if (value != null)
			c.setValue(value);
		String order = column.getAttributeValue("order", "NONE");
		c.setOrder(Orders.valueOf(order.toUpperCase()));
		manager.addColumn(c);
	}

}

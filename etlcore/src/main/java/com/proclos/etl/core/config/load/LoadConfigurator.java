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

package com.proclos.etl.core.config.load;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.ViewSource;

/**
 * Basic Configurator class for Loads, writing data to external resources.
 * 
 * @author Christian Schwarzinger
 *
 */
public class LoadConfigurator extends BasicConfigurator {

	public LoadConfigurator() {
	}

	/**
	 * determines if this load depends on a source. Default is true
	 * 
	 * @return true, if this load depends on a source.
	 */
	public boolean hasSource() {
		return true;
	}

	/**
	 * gets the Input Source of this Load
	 * 
	 * @return the Input Source
	 * @throws CreationException
	 */
	public ISource getSource() throws CreationException {
		Element source = getXML().getChild("source");
		ISource viewSource = SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), this, getContext(), source);
		return viewSource;
	}

	/**
	 * gets the connection for writing data to the external resource.
	 * 
	 * @return the Connection
	 * @throws ConfigurationException
	 */
	public IConnection getConnection() throws ConfigurationException {
		Element connection = getXML().getChild("connection");
		if (connection != null) {
			String connectionID = connection.getAttributeValue("nameref");
			return (IConnection) getContext().getComponent(getLocator().getRootLocator().add(ITypes.Connections).add(connectionID));
		}
		return null;
	}

	protected void setDefaultName() throws ConfigurationException {
		if (getName() == null)
			setName(getXML().getChild("source").getAttributeValue("nameref"));
	}

	private String printModes() {
		StringBuffer output = new StringBuffer();
		for (Modes mode : Modes.values()) {
			output.append(mode.toString() + " ");
		}
		return output.toString();
	}

	protected Modes parseMode(String name) throws ConfigurationException {
		Modes mode;
		try {
			mode = Modes.valueOf(name.toUpperCase());
		} catch (Exception e) {
			String message = "Load Mode has to be set to either " + printModes() + ".";
			throw new ConfigurationException(message, e);
		}
		return mode;
	}

	/**
	 * gets the Mode this Load operates in.
	 * 
	 * @return the Load operation mode
	 * @throws ConfigurationException
	 */
	public Modes getMode() throws ConfigurationException {
		return parseMode(getParameter("mode", "update"));
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setDefaultName();
	}

}

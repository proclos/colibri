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

package com.proclos.etl.core.config.connection;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.connection.IConnection.FetchModes;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.XMLUtil;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * Basic Configurator class for all types of Connections
 * 
 * @author Christian Schwarzinger
 *
 */
public class ConnectionConfigurator extends BasicConfigurator {

	private static final Logger log = LogManager.getLogger(BasicConfigurator.class);

	/**
	 * gets the host name of the connection
	 * 
	 * @return the host name
	 * @throws ConfigurationException
	 */
	public String getHost() throws ConfigurationException {

		return getXML().getChildTextTrim("host");
	}

	/**
	 * gets the port of the connection
	 * 
	 * @return the port number
	 * @throws ConfigurationException
	 */
	public String getPort() throws ConfigurationException {
		return getXML().getChildTextTrim("port");
	}

	/**
	 * gets the username of the connection
	 * 
	 * @return the username
	 * @throws ConfigurationException
	 */
	public String getUser() throws ConfigurationException {
		String user = getXML().getChildTextTrim("user");
		if (user == null)
			return "";
		return user;
	}

	/**
	 * gets the username of the connection
	 * 
	 * @return the username
	 * @throws ConfigurationException
	 */
	public String getDriver() throws ConfigurationException {
		String driver = getXML().getChildTextTrim("driver");
		if (driver == null)
			return "";
		return driver;
	}

	/**
	 * gets the (decrypted) password for the given username of this connection
	 * 
	 * @return the password
	 * @throws ConfigurationException
	 */
	public String getPassword() throws ConfigurationException {
		Element passwordElement = getXML().getChild("password");
		String password = "";
		if (passwordElement != null) {
			try {
				password = XMLUtil.parseEncryptedElement(passwordElement);
			} catch (Exception e) {
				log.warn("Connection " + getName() + ": the stored password can't be decrypted, the login goes on without one: " + Errors.describe(e));
			}
		}
		return password;
	}

	/**
	 * gets the database accessed via this connection
	 * 
	 * @return the database name
	 * @throws ConfigurationException
	 */
	public String getDatabase() throws ConfigurationException {
		String database = getXML().getChildTextTrim("database");
		return database;
	}

	/**
	 * gets the connection timout value in seconds
	 * 
	 * @return the timeout value in seconds
	 * @throws ConfigurationException
	 */
	public int getTimeout() throws ConfigurationException {
		String timeout = getXML().getChildTextTrim("timeout");
		if (timeout != null) {
			return Integer.parseInt(getXML().getChildTextTrim("timeout"));
		}
		return Integer.parseInt(getParameter("Timeout", "1200"));
	}

	/**
	 * gets the protocol of this connection
	 * 
	 * @return the protocol name
	 * @throws ConfigurationException
	 */
	public String getProtocol() throws ConfigurationException {
		String protocol = getXML().getChildTextTrim("driver");
		return protocol;
	}

	/**
	 * gets the type of this connection mapping to the implementing class
	 * 
	 * @return the connection type
	 * @throws ConfigurationException
	 */
	public String getType() throws ConfigurationException {
		String type = getXML().getAttributeValue("type", "unknown");
		return type;
	}

	/**
	 * gets the URL of this connection
	 * 
	 * @return the connection URL
	 * @throws ConfigurationException
	 */
	public String getURL() throws ConfigurationException {
		return getXML().getChildTextTrim("url");
	}

	/**
	 * gets the encoding of text sent via this connection
	 * 
	 * @return the text encoding
	 * @throws ConfigurationException
	 */
	public String getEncoding() throws ConfigurationException {
		return getXML().getChildTextTrim("encoding");
	}

	/**
	 * gets the locale of connection if exists from component.xml
	 * 
	 * @return the localization
	 * @throws ConfigurationException
	 */
	public String getLocale() throws ConfigurationException {
		return getParameter("locale", "");
	}

	private String printFetchModes() {
		StringBuffer output = new StringBuffer();
		for (FetchModes mode : FetchModes.values()) {
			output.append(mode.toString() + " ");
		}
		return output.toString();
	}

	/**
	 * gets the fetch mode of this connection.
	 * 
	 * @return the fetch mode
	 * @throws ConfigurationException
	 */
	public FetchModes getFetchMode() throws ConfigurationException {
		String mode = getParameter("fetch", "buffered");
		try {
			return FetchModes.valueOf(mode.toUpperCase());
		} catch (Exception e) {
			throw new ConfigurationException("Attribute 'fetch' has to be set to either " + printFetchModes() + ".", e);
		}
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}
}

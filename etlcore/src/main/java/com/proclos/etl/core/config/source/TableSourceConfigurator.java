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

import org.jdom2.Element;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.AliasMapFactory;
import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.source.ISource.CacheTypes;
import com.proclos.etl.core.source.IView.Views;

/**
 * Basic Configurator Class for table based sources
 * 
 * @author Christian Schwarzinger
 *
 */
public class TableSourceConfigurator extends BasicConfigurator {

	private String query;
	private IAliasMap map;

	/**
	 * gets the Connection of this source for reading data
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

	protected void setAliasMap(IAliasMap map) {
		this.map = map;
	}

	protected void setAliasMap() throws ConfigurationException {
		map = new AliasMap();
		Element aliasMap = getXML().getChild("alias_map");
		if (aliasMap != null) {
			try {
				map = AliasMapFactory.getInstance().newAliasMap(AliasMap.class.getCanonicalName(), this, getContext(), aliasMap);
			} catch (CreationException e) {
				throw new ConfigurationException(e);
			}
		}
	}

	/**
	 * gets the specified AliasMap for this source, mapping columns to names for use in project XMLs.
	 * 
	 * @return the AliasMap
	 */
	public IAliasMap getAliasMap() {
		return map;
	}

	protected void setQuery(String query) {
		if (query != null)
			this.query = query;
	}

	protected void setQuery() {
		query = getXML().getChildTextTrim("query");
	}

	/**
	 * Determines if this Configurator provides a query
	 * 
	 * @return true, if so.
	 */
	public boolean hasQuery() {
		return getXML().getChild("query") != null;
	}

	/**
	 * gets the query for querying data via the given Connection
	 * 
	 * @return the Query as String
	 * @throws ConfigurationException
	 */
	public String getQuery() throws ConfigurationException {
		String result = query;
		// special file source default
		IConnection connection = getConnection();
		if ((connection != null) && (connection instanceof IFileConnection)) {
			if (result != null) {
				// remove all "tablename." before columns because they are not needed and will make the an error later
				result = result.replace(escapeName(connection.getLocator().getName()) + ".", "");
				// cschw 16.7.15: not necessary any more, because we do not use schemas on internal connection any more. also related to issue 22391
				// result = result.replace(escapeName(connection.getLocator().getName()), NamingUtil.internalDatastoreName());
			}
		}
		return result;
	}

	private String printViews() {
		StringBuffer output = new StringBuffer();
		for (Views view : Views.values()) {
			output.append(view.toString() + " ");
		}
		return output.toString();
	}

	protected Views getFormat(String format, String defaultFormat) throws ConfigurationException {
		String f = (format == null) ? defaultFormat : format;
		try {
			return Views.valueOf(f.toUpperCase());
		} catch (Exception e) {
			throw new ConfigurationException("Attribute 'format' has to be set to either " + printViews() + ".", e);
		}
	}

	/**
	 * gets the format of the source, when multiple formats are available
	 * 
	 * @return the format
	 * @throws ConfigurationException
	 */
	public Views getFormat() throws ConfigurationException {
		return getFormat(getXML().getAttributeValue("format"), Views.NONE.toString());
	}

	/**
	 * gets the fetch mode of this source.
	 * 
	 * @return the fetch mode
	 * @throws ConfigurationException
	 */

	public CacheTypes getCacheType() {
		CacheTypes result = CacheTypes.none;
		String value = getXML().getChildTextTrim("cache");
		if (value == null) {
			try {
				value = getParameter("cache", result.toString());
			} catch (ConfigurationException e) {
				// none, as without the parameter
			}
		}
		if (value != null) {
			try {
				result = CacheTypes.valueOf(value);
			} catch (IllegalArgumentException e) {
				// none; the schema refuses other values than those of CacheTypes
			}
		}
		return result;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setAliasMap();
		setQuery();
	}

}

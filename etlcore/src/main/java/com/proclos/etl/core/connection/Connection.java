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

package com.proclos.etl.core.connection;

import java.nio.charset.Charset;
import java.util.Properties;

import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.connection.ConnectionConfigurator;
import com.proclos.etl.core.util.Recoder;

/**
 * Basic abstract Class for unified Connection handling Contains the connections metadata and the connection object
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Connection extends Component implements IConnection {
	private String driver;
	private String database;
	private String type;
	private String user;
	private String password;
	private String host;
	private String port;
	private String url;
	private String protocol;
	private String encoding;
	private FetchModes fetchMode;
	private Properties parameters;
	private boolean keepOpen = false;
	private int timeout;

	public Connection() {
		setConfigurator(new ConnectionConfigurator());
	}

	public ConnectionConfigurator getConfigurator() {
		return (ConnectionConfigurator) super.getConfigurator();
	}

	/**
	 * gets the database accessed via this connection
	 */
	public String getDatabase() {
		return database;
	}

	protected String getHost() {
		return host;
	}

	protected String getPort() {
		return port;
	}

	public int getTimeout() {
		return timeout;
	}

	public String getPassword() {
		return password;
	}

	protected void setPassword(String password) {
		this.password = password;
	}

	protected String getDBType() {
		return type;
	}

	public String getUser() {
		return user;
	}

	protected void setUser(String user) {
		this.user = user;
	}

	protected String getURL() {
		return url;
	}

	protected String getProtocol() {
		return protocol;
	}

	public FetchModes getFetchMode() {
		return fetchMode;
	}

	public Properties getConnectionParameters() {
		return parameters;
	}

	public void setDriver(String driver) {
		this.driver = driver;
	}

	public void setProtocol(String jdbc) {
		this.protocol = "jdbc:" + jdbc + ":";
	}

	protected String getDriver() {
		return driver;
	}

	public void keep(boolean keepOpen) {
		this.keepOpen = keepOpen;
	}

	protected boolean isKept() {
		return keepOpen;
	}

	public String getEncoding() {
		if (encoding != null) {
			return encoding;
		}
		return Recoder.internalCoding;
	}

	protected void setHost(String host) {
		this.host = host;
	}

	protected void setPort(String port) {
		this.port = port;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			database = getConfigurator().getDatabase();
			type = getConfigurator().getType();
			user = getConfigurator().getUser();
			port = getConfigurator().getPort();
			password = getConfigurator().getPassword();
			timeout = getConfigurator().getTimeout();
			host = getConfigurator().getHost();
			url = getConfigurator().getURL();
			fetchMode = getConfigurator().getFetchMode();
			if (getConfigurator().getDriver() != "")
				driver = getConfigurator().getDriver();

			// this handles the case if the driver is given by the user
			// if not handled, then it should be already set
			String givenProtocol = getConfigurator().getProtocol();
			if (givenProtocol != null) {
				protocol = givenProtocol;
			}
			parameters = getConfigurator().getOwnParameters();
			encoding = getConfigurator().getEncoding();
			if (encoding != null && !encoding.isEmpty()) {
				if (!Charset.isSupported(encoding)) {
					throw new InitializationException("Encoding " + encoding + " is not supported.");
				}
			}
			keepOpen = getParameter("#keep", "false").equalsIgnoreCase("true");
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	public String getServerName() {
		return "Unknown";
	}

	public int compareTo(IConnection connection) {
		return 0;
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		open();
	}

	public void close() {
	}

	protected String getMetadataSelectorValues() {
		StringBuffer result = new StringBuffer();
		for (MetadataCriteria s : getMetadataCriterias())
			result.append(s.getName() + ",");
		result.deleteCharAt(result.length() - 1);
		return result.toString();
	}


}

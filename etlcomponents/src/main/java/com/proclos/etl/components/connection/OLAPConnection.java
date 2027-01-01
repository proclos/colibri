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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.AbstractOLAPConnection;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IConnection;
import com.proclos.joc.IConnectionConfiguration;
import com.proclos.joc.IConnectionInfo;
import com.proclos.joc.IDimension;
import com.proclos.joc.ClientInfo;
import com.proclos.joc.JocCapability;
import com.proclos.joc.JocDriver;
import com.proclos.joc.JocDriverManager;
import com.proclos.etl.core.olap.OlapConnectionConfiguration;
import com.proclos.etl.core.olap.ConnectionManager;

public class OLAPConnection extends AbstractOLAPConnection implements IOLAPConnection {

	private static final Logger log = LogManager.getLogger(OLAPConnection.class);
	protected IConnection connection;
	private boolean sslPreferred;

	/* version info no longer required as olap version check is done in palojlib */
	private int versionMajor = 0;
	private int versionMinor = 0;
	private int versionBuild = 0;

	/** The Palo driver's HTTP settings (parameters acceptGzip, reuseSockets), passed on as driver properties. */
	private boolean acceptGzip = true;
	private boolean reuseSockets = false;

	protected IConnectionConfiguration getConnectionConfiguration() throws ConfigurationException {
		OlapConnectionConfiguration cc = new OlapConnectionConfiguration();
		// the Palo driver's HTTP settings (process-wide in its client); the flux driver ignores them
		cc.setDriverProperty("acceptGzip", String.valueOf(acceptGzip));
		cc.setDriverProperty("reuseSockets", String.valueOf(reuseSockets));
		cc.setHost(getHost());
		cc.setPort(getPort());
		cc.setUsername(getUser());
		cc.setPassword(getPassword());
		cc.setTimeout(getTimeout() * 1000);
		cc.setSslPreferred(sslPreferred);
		cc.setClientInfo(new ClientInfo("Colibri ETL", "connection " + getName() + " in " + getLocator().getRootName()));
		// a connection that sets its own connectionType wins; otherwise the application default (property colibri.olap.connectionType)
		String type = getParameter("connectionType", null);
		if (type != null && !type.isBlank()) {
			try {
				cc.setConnectionType(IConnectionConfiguration.ConnectionType.parse(type));
			} catch (IllegalArgumentException e) {
				throw new ConfigurationException("Connection " + getName() + ": " + Errors.describe(e), e);
			}
		} else {
			cc.setConnectionType(OlapConnectionConfiguration.applicationDefault());
		}
		return cc;
	}

	/** The capabilities of the driver this connection's type selects (flux or palo); null if unknown. */
	@Override
	public Set<JocCapability> driverCapabilities() {
		try {
			return JocDriverManager.findDriver(ConnectionManager.urlOf(getConnectionConfiguration())).map(JocDriver::capabilities).orElse(null);
		} catch (Exception e) {
			return null;
		}
	}

	/**
	 * Internal connection creation
	 * 
	 * @param prop
	 * @return
	 */
	protected IConnection connect2OLAP() throws ComponentRuntimeException {
		try {
			log.debug("Opening connection " + getName());
			IConnectionConfiguration connConfig = getConnectionConfiguration();
			log.debug("OLAP Connection Timeout set to " + getTimeout() + " seconds.");
			connection = ConnectionManager.getInstance().getConnection(connConfig);
			connection.open();
			log.debug("Connection " + getName() + " is open.");
			setVersion(connection);
			return connection;
		} catch (Exception e) {
			log.debug("Opening OLAP connection " + getName() + " failed", e);
			throw new ComponentRuntimeException("Failed to open OLAP connection " + getName() + ". Please check your connection specification. " + Errors.describe(e), e);
		}
	}

	public synchronized com.proclos.joc.IConnection open() throws ComponentRuntimeException {
		if (!isOpen())
			connection = connect2OLAP();
		return connection;
	}

	public void setVersion(IConnection conn) {
		if (conn != null) {
			IConnectionInfo info = conn.getServerInfo();
			versionMajor = Integer.parseInt(info.getMajorVersion());
			versionMinor = Integer.parseInt(info.getMinorVersion().toString());
			versionBuild = Integer.parseInt(info.getBuildNumber().toString());
		}
	}

	public String getServerName() {
		return "palo";
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		/* uncomment this to force database to be existent in palo server */
		if (open().getDatabaseByName(getDatabase()) == null)
			log.warn("Database " + getDatabase() + " not found in connection " + getName()
					+ ". If the database is created in a Dimension-Load, the warning can be ignored.");
	}

	public void init() throws InitializationException {
		try {
			super.init();
			String defaultHost = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.host");
			String defaultPort = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.port");
			String defaultUser = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.user");
			String defaultPassword = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.password");
			if (defaultHost != null)
				setHost(defaultHost);
			if (defaultPort != null)
				setPort(defaultPort);
			if (defaultUser != null)
				setUser(defaultUser);
			if (defaultPassword != null)
				setPassword(defaultPassword);
			acceptGzip = Boolean.parseBoolean(getParameter("acceptGzip", "true"));
			sslPreferred = Boolean.parseBoolean(getParameter("sslPreferred", "false"));
			reuseSockets = Boolean.parseBoolean(getParameter("reuseSockets", "false"));
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	/* version info no longer required as olap version check is done in palojlib */
	public boolean isOlderVersion(int major, int minor, int buildNumber) {
		return ((major > versionMajor) || ((major == versionMajor) && (minor > versionMinor))
				|| ((major == versionMajor) && (minor == versionMinor) && (buildNumber > versionBuild)));
	}

	protected Object getMetaDataObject(IDimension dimension, String key) throws Exception {
		DimensionMetadataUtil util = new DimensionMetadataUtil(getDatabase(false, true), dimension.getName());
		Map<String, Object> metaValues = util.getDimensionMetaValues();
		return metaValues.get(key);
	}

	protected DimensionMetadataUtil.DimensionTypes getDimensionType(IDimension dimension) {
		try {
			Object t = getMetaDataObject(dimension, DimensionMetadataUtil.MetaKeys.TYPE.toString());
			if (t != null && !t.toString().isEmpty()) {
				return DimensionMetadataUtil.DimensionTypes.valueOf(t.toString().toUpperCase());
			} else {
				return DimensionMetadataUtil.DimensionTypes.NORMAL;
			}
		} catch (Exception e) {
			log.error(Errors.describe(e), Errors.internal(e));
			return DimensionMetadataUtil.DimensionTypes.NORMAL;
		}
	}

	protected String getRestrictionAttribute(IDimension dimension) {
		try {
			Object t = getMetaDataObject(dimension, DimensionMetadataUtil.MetaKeys.MASTER.toString());
			if (t != null && !t.toString().isEmpty()) {
				return t.toString();
			}
		} catch (Exception e) {
			log.error(Errors.describe(e), Errors.internal(e));
		}
		return "";
	}

	@Override
	public boolean isOpen() {
		return !(connection == null || !connection.isConnected());
	}

}

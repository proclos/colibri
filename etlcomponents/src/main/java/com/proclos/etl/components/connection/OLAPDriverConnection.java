/*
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

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.connection.AbstractOLAPConnection;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDimension;
import com.proclos.joc.JocCapability;
import com.proclos.joc.JocConnectionProperties;
import com.proclos.joc.JocDriver;
import com.proclos.joc.JocDriverManager;
import com.proclos.joc.JocTls;
import com.proclos.joc.JocUrl;

/**
 * A connection to an external OLAP server through a JOC driver: a remote Palo server, an XMLA server (Jedox, LucaNet,
 * Mondrian…). One class for all of them; each registration in {@code component.xml} presets it with fixed parameters:
 * <ul>
 * <li>{@value #DRIVER}: the driver's name ({@code palo}, {@code xmla});</li>
 * <li>{@value #URL}: the rest of the driver URL after {@code joc:<driver>:}, with the placeholders {@code ${host}},
 * {@code ${:port}} ({@code :} and the port, or nothing without a port), {@code ${port}}, {@code ${database}} and
 * {@code ${scheme}} ({@code http} when {@code ssl} is {@code off}, else {@code https}). A {@code host} that already is a
 * URL ({@code ://}) is taken as it is;</li>
 * <li>{@value #CATALOG}: the option that names the database the extracts and loads address (default {@code database});</li>
 * <li>{@value #SLICING}: whether cube reads may be split into slices.</li>
 * </ul>
 * Unlike {@code Olap} (the installation's own engine, shared), the connection has the lifecycle of this component:
 * opened on first use, closed with the component when the execution ends. Whether it may be written to is the driver's
 * answer ({@link #driverCapabilities()}, {@code JocCapability.WRITE}).
 */
public class OLAPDriverConnection extends AbstractOLAPConnection implements IOLAPConnection {

	private static final Logger log = LogManager.getLogger(OLAPDriverConnection.class);

	/** Registry parameter: the JOC driver's name ({@code #driver} is taken: the descriptor reads it as a JDBC driver class). */
	public static final String DRIVER = "#joc";
	/** Registry parameter: the URL template after {@code joc:<driver>:}. */
	public static final String URL = "#url";
	/** Registry parameter: the option naming the database (catalog) addressed. */
	public static final String CATALOG = "#catalog";
	/** Registry parameter: cube reads may be sliced. */
	public static final String SLICING = "#slicing";

	private IConnection connection;
	private String driver;

	@Override
	public void init() throws InitializationException {
		super.init();
		try {
			driver = getParameter(DRIVER, null);
		} catch (ConfigurationException e) {
			throw new InitializationException(e);
		}
		if (driver == null || driver.isBlank()) {
			throw new InitializationException("Connection " + getName() + ": its registration names no OLAP driver (" + DRIVER + ").");
		}
		if ("flux".equals(driver)) {
			throw new InitializationException("Connection " + getName() + ": the embedded OLAP engine is reached through an Olap connection.");
		}
	}

	/** The database (catalog) addressed: the option the registration names in {@value #CATALOG}. */
	@Override
	public String getDatabase() {
		try {
			String option = getParameter(CATALOG, "database");
			return "database".equals(option) ? super.getDatabase() : getParameter(option, "");
		} catch (ConfigurationException e) {
			return super.getDatabase();
		}
	}

	/** This connection's driver URL: {@code joc:<driver>:} and the registration's template filled in. */
	public String getDriverUrl() {
		String template;
		try {
			template = getParameter(URL, "${host}");
		} catch (ConfigurationException e) {
			template = "${host}";
		}
		return JocUrl.of(driver, endpoint(template, getHost(), getPort(), super.getDatabase(), isSslOff()));
	}

	private boolean isSslOff() {
		try {
			return SSLModes.off.toString().equals(getParameter("ssl", SSLModes.verify.toString()));
		} catch (ConfigurationException e) {
			return false;
		}
	}

	/**
	 * Fills an URL template (see the class comment). A host that already is a URL is the endpoint as it is.
	 */
	static String endpoint(String template, String host, String port, String database, boolean sslOff) {
		if (host != null && host.contains("://")) {
			return host;
		}
		String p = port == null ? "" : port.trim();
		Map<String, String> values = Map.of("${host}", host == null ? "" : host, "${:port}", p.isEmpty() ? "" : ":" + p, "${port}", p,
				"${database}", database == null ? "" : database, "${scheme}", sslOff ? "http" : "https");
		String result = template;
		for (Map.Entry<String, String> v : values.entrySet()) {
			result = result.replace(v.getKey(), v.getValue());
		}
		return result;
	}

	/** The driver's capabilities, known without connecting; null if the driver isn't there. */
	@Override
	public Set<JocCapability> driverCapabilities() {
		try {
			return JocDriverManager.findDriver(getDriverUrl()).map(JocDriver::capabilities).orElse(null);
		} catch (Exception e) {
			return null;
		}
	}

	private JocConnectionProperties properties() throws ComponentRuntimeException {
		return JocConnectionProperties.empty()
				.with(JocConnectionProperties.SSL, SSLModes.trust.equals(getSSLMode()) ? JocTls.TRUST : null).with(JocConnectionProperties.USER, getUser())
				.with(JocConnectionProperties.PASSWORD, getPassword())
				.with(JocConnectionProperties.TIMEOUT, getTimeout() > 0 ? String.valueOf(getTimeout() * 1000L) : null)
				.with(JocConnectionProperties.CLIENT, "Colibri ETL")
				.with(JocConnectionProperties.CLIENT_DESCRIPTION, "connection " + getName() + " in " + getLocator().getRootName());
	}

	/** Opens the connection on first use; later calls get the same one until {@link #close()}. */
	@Override
	public synchronized IConnection open() throws ComponentRuntimeException {
		if (!isOpen()) {
			IConnection created = null;
			try {
				log.debug("Opening connection " + getName());
				String url = getDriverUrl();
				created = JocDriverManager.getConnection(url, properties());
				created.open();
				connection = created;
				log.debug("Connection " + getName() + " is open.");
			} catch (ComponentRuntimeException e) {
				closeQuietly(created);
				throw e;
			} catch (RuntimeException e) {
				closeQuietly(created);
				throw new ComponentRuntimeException("Failed to open OLAP connection " + getName() + ". " + describe(e), e);
			}
		}
		return connection;
	}

	private static void closeQuietly(IConnection c) {
		if (c != null) {
			try {
				c.close();
			} catch (RuntimeException e) {
				log.debug("Closing a connection that failed to open: " + e.getMessage());
			}
		}
	}

	/** A message that names the likely cause (unknown host, authentication, certificates, an unreachable server). */
	private String describe(Throwable e) {
		Throwable cause = e;
		while (cause.getCause() != null) {
			cause = cause.getCause();
		}
		String message = e.getMessage();
		if (cause instanceof UnknownHostException) {
			return "Host " + cause.getMessage() + " is unknown.";
		} else if (message != null && message.contains("HTTP 401")) {
			return "Please check username, password and the connection url: " + message;
		} else if (cause instanceof java.security.cert.CertPathBuilderException || cause instanceof javax.net.ssl.SSLHandshakeException) {
			return "Cannot verify ssl certificate path - consider using ssl=trust: " + cause.getMessage();
		} else if (cause instanceof ConnectException) {
			return "Cannot connect to the OLAP server: " + cause.getMessage();
		} else if (cause instanceof IOException) {
			return message + ": " + cause.getMessage();
		}
		return message;
	}

	@Override
	public boolean isOpen() {
		return connection != null && connection.isConnected();
	}

	/** Closes the driver's connection (a Palo server's session ends), unless the component is kept open. */
	@Override
	public synchronized void close() {
		if (!isKept() && connection != null) {
			log.debug("Closing connection " + getName());
			closeQuietly(connection);
			connection = null;
		}
		super.close();
	}

	@Override
	public void test() throws ComponentRuntimeException {
		super.test();
		getDatabase(false, true);
	}

	@Override
	public String getServerName() {
		return driver;
	}

	@Override
	public boolean isOlderVersion(int major, int minor, int buildNumber) {
		return false;
	}

	@Override
	public boolean supportsSlicing() {
		try {
			return Boolean.parseBoolean(getParameter(SLICING, "false"));
		} catch (ConfigurationException e) {
			return false;
		}
	}

	/** colibri's dimension metadata exists only where colibri can write it (a Palo server, not XMLA). */
	private boolean hasMetadata() {
		Set<JocCapability> c = driverCapabilities();
		return c != null && c.contains(JocCapability.WRITE);
	}

	private Object getMetaDataObject(IDimension dimension, String key) throws Exception {
		DimensionMetadataUtil util = new DimensionMetadataUtil(getDatabase(false, true), dimension.getName());
		return util.getDimensionMetaValues().get(key);
	}

	@Override
	protected DimensionMetadataUtil.DimensionTypes getDimensionType(IDimension dimension) {
		if (hasMetadata()) {
			try {
				Object t = getMetaDataObject(dimension, DimensionMetadataUtil.MetaKeys.TYPE.toString());
				if (t != null && !t.toString().isEmpty()) {
					return DimensionMetadataUtil.DimensionTypes.valueOf(t.toString().toUpperCase());
				}
			} catch (Exception e) {
				log.debug("No dimension metadata for " + dimension.getName() + ": " + e.getMessage());
			}
		}
		return DimensionMetadataUtil.DimensionTypes.NORMAL;
	}

	@Override
	protected String getRestrictionAttribute(IDimension dimension) {
		if (hasMetadata()) {
			try {
				Object t = getMetaDataObject(dimension, DimensionMetadataUtil.MetaKeys.MASTER.toString());
				if (t != null) {
					return t.toString();
				}
			} catch (Exception e) {
				log.debug("No dimension metadata for " + dimension.getName() + ": " + e.getMessage());
			}
		}
		return "";
	}
}

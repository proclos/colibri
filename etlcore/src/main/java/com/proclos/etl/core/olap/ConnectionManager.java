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

package com.proclos.etl.core.olap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import com.proclos.joc.JocDriverUnavailableException;
import java.util.Optional;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.execution.Executor;
import com.proclos.joc.JocConnectionProperties;
import com.proclos.joc.JocDriverManager;
import com.proclos.joc.JocTls;
import com.proclos.joc.JocUrl;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IConnection;
import com.proclos.joc.IConnectionConfiguration;
import com.proclos.joc.IConnectionConfiguration.ConnectionType;
import com.proclos.joc.IConnectionManager;
import com.proclos.joc.IDatabase;
import com.proclos.joc.ClientInfo;

public class ConnectionManager implements IConnectionManager {

	private static final Logger log = LogManager.getLogger(ConnectionManager.class);
	private static ConnectionManager manager;

	/**
	 * The embedded fluxolap engine's JOC URL. Its driver ({@code joc-flux-embedded}) is a runtime dependency found by
	 * {@link JocDriverManager}; etlcore never names it.
	 */
	public static final String FLUX_URL = JocUrl.of("flux");

	/**
	 * The settings passed to the flux driver, as {@code colibri.flux.<name>} (the driver's property {@code <name>}; each
	 * is described in {@code application.properties} and at the constants of {@code FluxolapConnection}).
	 */
	/**
	 * The settings {@code colibri.flux.<name>} passed to the embedded driver. {@code licence-key} and
	 * {@code licence-server} are its subscription (else the environment variables {@code COLIBRI_LICENCE_KEY},
	 * {@code COLIBRI_LICENCE_SERVER}; joc-flux-embedded-architecture.md §1.2).
	 */
	public static final List<String> FLUX_SETTINGS = List.of("data-dir", "splash-limit", "api-port", "cube-cursor", "preload", "licence-key",
			"licence-server");

	/** How long an "unreachable" licence server keeps the embedded engine out of the default before it is asked again. */
	static final java.time.Duration UNREACHABLE_RETRY = java.time.Duration.ofMinutes(5);
	private volatile JocDriverUnavailableException embeddedRefusal;
	private volatile java.time.Instant embeddedRefusalAt;

	/**
	 * What a server connection is shared by. Every part that decides whether the login succeeds and how the way is protected
	 * belongs to it, or a connection with a wrong password would get the open one of another. Settings that don't (timeout,
	 * batch) are left out: two connections to one server keep their dimensions apart, and one wouldn't see the other's changes.
	 */
	private record ConnectionKey(ConnectionType type, String host, String port, String user, String password, boolean sslPreferred, String ssl) {

		@Override
		public String toString() {
			return type + " " + host + ":" + port + "|" + user;
		}
	}

	private final Map<ConnectionKey, IConnection> lookup = new ConcurrentHashMap<>();
	private IConnection fluxConnection;

	private ConnectionManager() {
	}

	public static ConnectionManager getInstance() {
		if (manager != null)
			return manager;

		manager = new ConnectionManager();
		return manager;
	}

	private static ConnectionKey getKey(IConnectionConfiguration config) {
		String ssl = config instanceof OlapConnectionConfiguration olap ? olap.getDriverProperties().get(JocConnectionProperties.SSL) : null;
		ssl = ssl == null || ssl.isBlank() ? JocTls.VERIFY : ssl.trim().toLowerCase();
		if (config.getConnectionType() == ConnectionType.FLUX_HTTP) { // has no users
			return new ConnectionKey(ConnectionType.FLUX_HTTP, config.getHost(), config.getPort(), null, null, false, ssl);
		}
		return new ConnectionKey(ConnectionType.PALO, config.getHost(), config.getPort(), config.getUsername(), config.getPassword(), config.isSslPreferred(), ssl);
	}

	/** The driver URL of a configuration: {@link #FLUX_URL} for {@code FLUX}, else {@code joc:palo://host:port}. */
	public static String urlOf(IConnectionConfiguration config) {
		if (config.getConnectionType() == ConnectionType.FLUX) {
			return FLUX_URL;
		}
		if (config.getConnectionType() == ConnectionType.FLUX_HTTP) {
			return JocUrl.of(FLUX_HTTP, "//" + config.getHost() + ":" + config.getPort());
		}
		return JocUrl.of("palo", "//" + config.getHost() + ":" + config.getPort());
	}

	public synchronized IConnection getConnection(IConnectionConfiguration config) throws OlapException, JocException {
		if (config == null) {
			config = new OlapConnectionConfiguration();
			config.setHost(Settings.getInstance().getExternalProperties().getProperty("colibri.olap.host"));
			config.setPassword(Settings.getInstance().getExternalProperties().getProperty("colibri.olap.password"));
			config.setPort(Settings.getInstance().getExternalProperties().getProperty("colibri.olap.port"));
			config.setUsername(Settings.getInstance().getExternalProperties().getProperty("colibri.olap.user"));
			config.setClientInfo(new ClientInfo("Colibri ETL", "Admin"));
		}

		if (config.getConnectionType() == ConnectionType.FLUX) {
			return getFluxConnection();
		}
		if (config.getConnectionType() == ConnectionType.FLUX_HTTP) {
			return getFluxServerConnection(config);
		}
		return getLegacyConnection(config);
	}

	/**
	 * The embedded fluxolap connection, opened on first use, whatever the application default is: the target of
	 * OLAP.migrateToFlux and OLAP.compareStructures, whose Palo side is a {@code Palo} connection of the project.
	 */
	public IConnection getEmbeddedConnection() throws OlapException, JocException {
		return getFluxConnection();
	}

	/**
	 * The installation's Palo server connection from the Palo driver ({@code joc:palo://host:port}), one per server and
	 * user, kept here until {@link #shutdown()} (the driver hands out a new connection on every connect). The `Olap`
	 * connections share it; a project's own connection to a remote Palo server has its own (`OLAPDriverConnection`).
	 */
	private IConnection getLegacyConnection(IConnectionConfiguration config) throws OlapException, JocException {
		IConnection cached = lookup.get(getKey(config));
		if (cached != null) {
			return cached;
		}
		String url = urlOf(config);
		if (JocDriverManager.findDriver(url).isEmpty()) {
			throw new JocException("No OLAP driver for " + url + ": the Palo connector is not available (joc-palo is not on the class "
					+ "path). Use connection type FLUX, or check the application's dependencies.");
		}
		IConnection con = JocDriverManager.getConnection(url, paloProperties(config));
		lookup.put(getKey(config), con);
		return con;
	}

	/** The Palo driver's properties for a configuration: its fields, the preload settings and the configuration's driver properties. */
	/** The JOC driver name of a fluxolap server ({@code joc-flux-http}). */
	public static final String FLUX_HTTP = "flux-http";

	/**
	 * A fluxolap server's connection: one per server, like a Palo server's, kept until {@link #shutdown()} (which saves
	 * and closes it). The server has no users: only the connection's own driver properties go to the driver.
	 */
	private IConnection getFluxServerConnection(IConnectionConfiguration config) throws OlapException, JocException {
		IConnection cached = lookup.get(getKey(config));
		if (cached != null) {
			return cached;
		}
		String url = urlOf(config);
		if (JocDriverManager.findDriver(url).isEmpty()) {
			throw new JocException("No OLAP driver for " + url + ": the fluxolap server driver is not available (joc-flux-http is not on the class "
					+ "path). Check the application's dependencies.");
		}
		Map<String, String> values = new HashMap<>();
		if (config instanceof OlapConnectionConfiguration olap) {
			values.putAll(olap.getDriverProperties());
		}
		IConnection con = JocDriverManager.getConnection(url, JocConnectionProperties.of(values));
		lookup.put(getKey(config), con);
		return con;
	}

	static JocConnectionProperties paloProperties(IConnectionConfiguration config) {
		Map<String, String> values = new HashMap<>(paloProperties().asMap());
		values.put(JocConnectionProperties.USER, config.getUsername());
		values.put(JocConnectionProperties.PASSWORD, config.getPassword());
		values.put(JocConnectionProperties.TIMEOUT, String.valueOf(config.getTimeout()));
		values.put(JocConnectionProperties.SSL_PREFERRED, String.valueOf(config.isSslPreferred()));
		if (config.getClientInfo() != null) {
			values.put(JocConnectionProperties.CLIENT, config.getClientInfo().getClient());
			values.put(JocConnectionProperties.CLIENT_DESCRIPTION, config.getClientInfo().getClientDesc());
		}
		if (config instanceof OlapConnectionConfiguration olap) {
			values.putAll(olap.getDriverProperties());
		}
		return JocConnectionProperties.of(values);
	}

	/**
	 * One embedded fluxolap connection per JVM (not keyed by host/user like the
	 * legacy connection -- fluxolap has exactly one {@code AppState} per
	 * process regardless of configuration, see project memory), created lazily
	 * on first "flux" use.
	 */
	private synchronized IConnection getFluxConnection() throws OlapException, JocException {
		if (fluxConnection == null) {
			if (JocDriverManager.findDriver(FLUX_URL).isEmpty()) {
				throw new JocException("No OLAP driver for " + FLUX_URL + ": the embedded fluxolap engine is not available (joc-flux-embedded is not "
						+ "on the class path; it is part of colibri's premium edition). Use connection type flux-http (a fluxolap server) or palo.");
			}
			fluxConnection = JocDriverManager.getConnection(FLUX_URL, fluxProperties());
		}
		return fluxConnection;
	}

	/**
	 * Whether the embedded engine may be used, asked without opening it ({@code JocDriver.check}: its licence). A refusal
	 * is kept until a restart (a new key needs one anyway), except {@code unreachable}, asked again after
	 * {@link #UNREACHABLE_RETRY}. For {@link OlapConnectionConfiguration#applicationDefault()}: without a usable embedded
	 * engine the default is a fluxolap server.
	 */
	public synchronized boolean embeddedUsable() {
		if (fluxConnection != null) {
			return true;
		}
		var driver = JocDriverManager.findDriver(FLUX_URL);
		if (driver.isEmpty()) {
			return false;
		}
		JocDriverUnavailableException known = embeddedRefusal;
		if (known != null && !("unreachable".equals(known.getState()) && java.time.Instant.now().isAfter(embeddedRefusalAt.plus(UNREACHABLE_RETRY)))) {
			return false;
		}
		try {
			driver.get().check(FLUX_URL, fluxProperties());
			embeddedRefusal = null;
			return true;
		} catch (JocDriverUnavailableException e) {
			embeddedRefusal = e;
			embeddedRefusalAt = java.time.Instant.now();
			LogManager.getLogger(ConnectionManager.class).warn("The embedded fluxolap engine can't be used (" + e.getState() + "): " + e.getMessage()
					+ " -- connections without a type of their own use a fluxolap server (flux-http) at colibri.olap.host.");
			return false;
		}
	}

	/** Why the embedded engine can't be used, if it was refused: for the System page. */
	public Optional<JocDriverUnavailableException> embeddedRefusal() {
		return Optional.ofNullable(embeddedRefusal);
	}

	/** A setting, null if unset or if there are no settings at all (a test without a settings provider). */
	private static String setting(String name) {
		var settings = Settings.getInstance().getExternalProperties();
		return settings == null ? null : settings.getProperty(name, null);
	}

	/**
	 * The Palo connection's properties: {@code colibri.olap.preload} and {@code colibri.olap.preloadDelay} as
	 * {@code preload} and {@code preload-delay}.
	 */
	static JocConnectionProperties paloProperties() {
		Map<String, String> values = new HashMap<>();
		values.put("preload", setting("colibri.olap.preload"));
		values.put("preload-delay", setting("colibri.olap.preloadDelay"));
		return JocConnectionProperties.of(values);
	}

	/**
	 * The flux driver's properties: the settings {@code colibri.flux.<name>} of {@link #FLUX_SETTINGS} as {@code <name>};
	 * {@code preload} falls back to {@code colibri.olap.preload}, so one list serves both backends.
	 */
	static JocConnectionProperties fluxProperties() {
		Map<String, String> values = new HashMap<>();
		for (String name : FLUX_SETTINGS) {
			values.put(name, setting("colibri.flux." + name));
		}
		String preload = values.get("preload");
		if (preload == null || preload.isBlank()) {
			values.put("preload", setting("colibri.olap.preload"));
		}
		values.put("colibri-version", ConnectionManager.class.getPackage().getImplementationVersion());
		return JocConnectionProperties.of(values);
	}

	/**
	 * Mirrors {@code Connection.checkPreload}'s startup-preload mechanism for
	 * the embedded fluxolap connector: after {@code delaySeconds}, opens the
	 * flux connection (if not already open) and eagerly loads only the
	 * databases named in {@code colibri.flux.preload} (comma-separated) --
	 * unlike the legacy connector's always-fully-loaded model, fluxolap
	 * databases are per-database load/unload now (see the M12 per-database
	 * load/unload plan), so this must load databases by name explicitly
	 * rather than just opening the connection. Blank/unset falls back to
	 * {@code colibri.olap.preload}, so one list serves both backends; both
	 * blank means nothing is eagerly loaded -- a database still loads
	 * transparently on first real access. Does nothing at all without a flux driver (running without
	 * {@code joc-flux-embedded} on the class path).
	 */
	public void checkFluxPreload(int delaySeconds) {
		if (JocDriverManager.findDriver(FLUX_URL).isEmpty()) {
			return;
		}
		String fluxConfig = Settings.getInstance().getExternalProperties().getProperty("colibri.flux.preload", "");
		String config = fluxConfig.isBlank() ? Settings.getInstance().getExternalProperties().getProperty("colibri.olap.preload", "") : fluxConfig;
		if (config.isBlank()) {
			return;
		}
		var executor = CompletableFuture.delayedExecutor(delaySeconds, TimeUnit.SECONDS, Executor.getIoPool());
		CompletableFuture.runAsync(() -> {
			try {
				IConnection conn = getFluxConnection();
				for (String dbName : config.split(",")) {
					dbName = dbName.trim();
					if (dbName.isEmpty()) {
						continue;
					}
					IDatabase db = conn.getDatabaseByName(dbName);
					if (db == null) {
						log.warn("colibri.flux.preload names unknown database: " + dbName);
						continue;
					}
					if (!db.isLoaded()) {
						db.load();
						log.info("Preloaded embedded fluxolap database: " + dbName);
					}
				}
			} catch (Exception e) {
				log.error("Failed to preload embedded fluxolap connector: " + e.getMessage(), e);
			}
		}, executor);
	}

	public void save() {
		for (IConnection c : lookup.values()) {
			c.save();
		}
		if (fluxConnection != null) {
			fluxConnection.save();
		}
	}

	public void shutdown() {
		for (IConnection c : lookup.values()) {
			try {
				c.save(true);
			} catch (Exception e) {
				log.error("Failed to save olap databases: " + e.getMessage(), e);
			}
			c.close();
		}
		lookup.clear();
		if (fluxConnection != null) {
			try {
				fluxConnection.save(true);
			} catch (Exception e) {
				log.error("Failed to save flux olap databases: " + e.getMessage(), e);
			}
			fluxConnection = null;
		}
		// Every driver releases what it holds; the flux driver closes its connection, which frees the native engine: without
		// this only the Java reference would be dropped, which native FFM memory does not follow the way JVM heap does.
		JocDriverManager.shutdown();
	}

	public void cleanup(long dbExpiry, long dimExpiry) {
		for (IConnection c : lookup.values()) {
			try {
				c.checkCleanup(dbExpiry, dimExpiry);
			} catch (Exception e) {
				log.error("Failed to cleanup olap databases: " + e.getMessage(), e);
			}
		}
		if (fluxConnection != null) {
			try {
				fluxConnection.checkCleanup(dbExpiry, dimExpiry);
			} catch (Exception e) {
				log.error("Failed to cleanup flux olap databases: " + e.getMessage(), e);
			}
		}
	}

}

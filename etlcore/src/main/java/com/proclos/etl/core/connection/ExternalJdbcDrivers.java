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
package com.proclos.etl.core.connection;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Logger;

import org.apache.logging.log4j.LogManager;

import com.proclos.etl.core.util.Errors;

/**
 * JDBC drivers an administrator adds to an installation: the jars in a directory ({@code COLIBRI_JDBC_DRIVERS_DIR}, or
 * the system property {@code colibri.jdbc.drivers.dir}; the image sets {@code /opt/colibri/jdbc-drivers}). colibri bundles
 * only drivers under licences that allow shipping them; others (Oracle, Db2, MaxDB, Ingres) are placed there by the
 * administrator, who obtains them under the vendor's terms (2026-12-17).
 * <p>
 * The jars are read into a class loader of their own, and every driver they declare ({@code META-INF/services/java.sql.Driver})
 * or a connection names is registered with {@link DriverManager} through a {@link Shim}: DriverManager hands out only
 * drivers whose class the caller's class loader can see. A changed directory (a jar added, replaced or removed) is read
 * again at the next connection, without a restart.
 */
public final class ExternalJdbcDrivers {

	public static final String ENVIRONMENT = "COLIBRI_JDBC_DRIVERS_DIR";
	public static final String PROPERTY = "colibri.jdbc.drivers.dir";

	private static final org.apache.logging.log4j.Logger log = LogManager.getLogger(ExternalJdbcDrivers.class);

	private static String signature = "";
	private static URLClassLoader loader;
	private static final List<Shim> registered = new ArrayList<>();

	private ExternalJdbcDrivers() {
	}

	/** The directory, or null if none is set. */
	public static File directory() {
		String dir = System.getProperty(PROPERTY);
		if (dir == null || dir.isBlank()) {
			dir = System.getenv(ENVIRONMENT);
		}
		return dir == null || dir.isBlank() ? null : new File(dir.trim());
	}

	/**
	 * Makes the driver class available before a connection is opened: from the application's own drivers, else from
	 * the directory. {@code driverClass} may be null (a driver found by its URL alone, JDBC 4).
	 *
	 * @throws ClassNotFoundException naming the directory, if neither has the class
	 */
	public static synchronized void load(String driverClass) throws ClassNotFoundException {
		refresh();
		if (driverClass == null || driverClass.isBlank()) {
			return;
		}
		try {
			Class.forName(driverClass);
			return;
		} catch (ClassNotFoundException e) {
			// not bundled: the directory's
		}
		if (loader != null) {
			try {
				Class<?> c = Class.forName(driverClass, true, loader);
				if (registered.stream().noneMatch(s -> s.driver.getClass() == c)) {
					register((Driver) c.getDeclaredConstructor().newInstance(), "named by the connection");
				}
				return;
			} catch (ClassNotFoundException e) {
				// below
			} catch (ReflectiveOperationException | ClassCastException e) {
				throw new ClassNotFoundException("JDBC driver " + driverClass + " in " + directory() + " can't be created: " + Errors.describe(e), e);
			}
		}
		File dir = directory();
		throw new ClassNotFoundException(driverClass + ": the JDBC driver is not part of colibri. "
				+ (dir == null ? "Set " + ENVIRONMENT + " to a directory and place the driver's jar there"
						: "Place the driver's jar in " + dir + (jars(dir).length == 0 ? " (empty)" : " (its jars don't contain it)")));
	}

	/** The names of the drivers registered from the directory, with their versions, e.g. for a log or a status page. */
	public static synchronized List<String> registeredDrivers() {
		refresh();
		return registered.stream().map(s -> s.driver.getClass().getName() + " " + s.driver.getMajorVersion() + "." + s.driver.getMinorVersion()).toList();
	}

	/** Reads the directory again if its jars changed (names, sizes, times). */
	private static void refresh() {
		File dir = directory();
		File[] jars = dir == null ? new File[0] : jars(dir);
		String now = String.join("|", Arrays.stream(jars).map(f -> f.getName() + ":" + f.length() + ":" + f.lastModified()).toList());
		if (now.equals(signature)) {
			return;
		}
		signature = now;
		for (Shim s : registered) {
			try {
				DriverManager.deregisterDriver(s);
			} catch (SQLException e) {
				log.warn("JDBC driver " + s.driver.getClass().getName() + " not deregistered: " + Errors.describe(e));
			}
		}
		registered.clear();
		if (loader != null) {
			try {
				loader.close();
			} catch (IOException e) {
				log.debug("Class loader of the JDBC drivers not closed: " + Errors.describe(e));
			}
			loader = null;
		}
		if (jars.length == 0) {
			return;
		}
		List<URL> urls = new ArrayList<>();
		for (File jar : jars) {
			try {
				urls.add(jar.toURI().toURL());
			} catch (IOException e) {
				log.warn("JDBC driver file " + jar + " skipped: " + Errors.describe(e));
			}
		}
		loader = new URLClassLoader("colibri-jdbc-drivers", urls.toArray(URL[]::new), ExternalJdbcDrivers.class.getClassLoader());
		try {
			for (Driver d : ServiceLoader.load(Driver.class, loader)) {
				if (d.getClass().getClassLoader() == loader) {
					register(d, "declared by its jar");
				}
			}
		} catch (ServiceConfigurationError e) {
			log.warn("JDBC drivers in " + dir + " not all read: " + Errors.describe(e));
		}
		log.info("JDBC drivers from " + dir + ": " + (registered.isEmpty() ? "none declared (" + jars.length + " jars)" : registeredDriverNames()));
	}

	private static String registeredDriverNames() {
		return String.join(", ", registered.stream().map(s -> s.driver.getClass().getName()).toList());
	}

	private static void register(Driver driver, String how) {
		try {
			Shim shim = new Shim(driver);
			DriverManager.registerDriver(shim);
			registered.add(shim);
			log.debug("JDBC driver " + driver.getClass().getName() + " registered (" + how + ")");
		} catch (SQLException e) {
			log.warn("JDBC driver " + driver.getClass().getName() + " not registered: " + Errors.describe(e));
		}
	}

	private static File[] jars(File dir) {
		File[] jars = dir.listFiles(f -> f.isFile() && f.getName().toLowerCase().endsWith(".jar"));
		if (jars == null) {
			return new File[0];
		}
		Arrays.sort(jars);
		return jars;
	}

	/** A driver of the directory, registered under a class the application's class loader can see. */
	static final class Shim implements Driver {

		final Driver driver;

		Shim(Driver driver) {
			this.driver = driver;
		}

		@Override
		public Connection connect(String url, Properties info) throws SQLException {
			return driver.connect(url, info);
		}

		@Override
		public boolean acceptsURL(String url) throws SQLException {
			return driver.acceptsURL(url);
		}

		@Override
		public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) throws SQLException {
			return driver.getPropertyInfo(url, info);
		}

		@Override
		public int getMajorVersion() {
			return driver.getMajorVersion();
		}

		@Override
		public int getMinorVersion() {
			return driver.getMinorVersion();
		}

		@Override
		public boolean jdbcCompliant() {
			return driver.jdbcCompliant();
		}

		@Override
		public Logger getParentLogger() throws SQLFeatureNotSupportedException {
			return driver.getParentLogger();
		}
	}
}

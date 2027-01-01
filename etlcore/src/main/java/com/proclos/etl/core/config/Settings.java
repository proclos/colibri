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

package com.proclos.etl.core.config;

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.IOException;
import java.util.Set;


import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.NamingUtil;

/**
 * Accessor for global settings. Every setting is read through whatever
 * {@link ISettingsProvider} the host application wires in via
 * {@link #setExternalProperties}, under the {@code colibri.settings.<section>.<name>}
 * namespace in application.properties -- that file is the authoritative
 * source of current values. This class itself has no dependency on any
 * particular config source (colibriweb bridges it to Quarkus config in
 * {@code TaskController}), so it stays usable from etlcore/etlcomponents
 * without pulling in a Quarkus dependency there.
 *
 * <p>Formerly backed by a "config.xml" file parsed with JDOM (persistence/
 * encryption/projects/executions sections of arbitrary {@code <parameter>}
 * elements) -- migrated away since, of the ~34 properties that file ever
 * defined, only 10 were actually read by any code path (typed getters below;
 * encryption.sslContext since removed, 2026-12-17: the ssl option's
 * {@code trust} no longer builds its own context); the rest (an entire unparsed "directories" section
 * included) were dead. {@link #isKnownExecutionParameter} replaces the old
 * generic "copy every #-prefixed key present" seeding in
 * {@code ContextFactory.addExecutionParameters} with an explicit list of the
 * three that are genuinely consumed ({@code failStatus} was one until 2026-12-28: a job reads its own option, else the setting).
 */
public class Settings {

	private static final Logger log = LogManager.getLogger(Settings.class);

	private static final Set<String> KNOWN_EXECUTION_PARAMETERS = Set.of(NamingUtil.internal("syncMode"),
			NamingUtil.internal("forceEval"), NamingUtil.internal("cacheReuse"));

	/*
	 * The directories are set once by the host application at startup (initDirectories) and then stay fixed; only an
	 * explicit changeDirectories may change them afterwards. They are independent of the singleton instance: until
	 * 2026-11 the setters silently did nothing once anything had called getInstance(), so one early getInstance() during
	 * startup left the data directory unset for the whole run (stage, 2026-11-19: every file connection failed).
	 */
	private static volatile String configDir = null;
	private static volatile String rootDir = null;
	private static volatile String globalDataDir = null;
	private static volatile boolean directoriesInitialized = false;
	private boolean autoSave = true;
	private ISettingsProvider externalSettings;

	private Settings() {
	}

	private static final class Holder {
		private static final Settings INSTANCE = new Settings();
	}

	/**
	 * Sets the application's directories once, at startup. Later calls are refused (with a warning) so that the
	 * directories stay as the host application set them; use {@link #changeDirectories} for a deliberate change.
	 * Calling {@link #getInstance()} before this method does no harm.
	 *
	 * @param root the root directory of the application, or null for the default "."
	 * @param data the data directory where file connections read and write (external file data, e.g. *.csv), or null
	 * @param config the configuration directory, or null for {@code <root>/config}
	 * @return true if the directories were set, false if they had been set before (nothing changed)
	 * @throws IOException if a path cannot be made canonical (nothing changed)
	 */
	public static synchronized boolean initDirectories(String root, String data, String config) throws IOException {
		if (directoriesInitialized) {
			log.warn("Directories already set (root " + rootDir + ", data " + globalDataDir + ", config " + configDir + "); ignored a second initialisation to root "
					+ root + ", data " + data + ", config " + config);
			return false;
		}
		apply(root, data, config);
		log.info("Directories: root " + rootDir + ", data " + globalDataDir + ", config " + getConfigDir());
		return true;
	}

	/**
	 * Changes directories after {@link #initDirectories}: only for something that really has to move them while the
	 * application runs. Logged with the reason. A null argument keeps that directory as it is.
	 *
	 * @param root the new root directory, or null to keep it
	 * @param data the new data directory, or null to keep it
	 * @param config the new configuration directory, or null to keep it
	 * @param reason why the directories change (logged)
	 * @throws IOException if a path cannot be made canonical (nothing changed)
	 */
	public static synchronized void changeDirectories(String root, String data, String config, String reason) throws IOException {
		String before = "root " + rootDir + ", data " + globalDataDir + ", config " + configDir;
		apply(root != null ? root : rootDir, data != null ? data : globalDataDir, config != null ? config : configDir);
		log.warn("Directories changed (" + reason + ") from " + before + " to root " + rootDir + ", data " + globalDataDir + ", config " + configDir);
	}

	private static void apply(String root, String data, String config) throws IOException {
		// canonicalise all first, so that a failure leaves every directory as it was
		String newRoot = canonical(root);
		String newData = canonical(data);
		String newConfig = canonical(config);
		rootDir = newRoot;
		globalDataDir = newData;
		configDir = newConfig;
		directoriesInitialized = true;
	}

	private static String canonical(String path) throws IOException {
		return path != null ? new File(path).getCanonicalPath() : null;
	}

	/** Test support: the directories back to their state before {@link #initDirectories}. */
	static synchronized void resetDirectoriesForTest() {
		rootDir = null;
		globalDataDir = null;
		configDir = null;
		directoriesInitialized = false;
	}

	/** Test support: the current directories (root, data, config) and whether they are initialised. */
	static synchronized Object[] directoriesForTest() {
		return new Object[] { rootDir, globalDataDir, configDir, directoriesInitialized };
	}

	/**
	 * gets the base config directory, where config files are stored on disk.
	 *
	 * @return the config directory
	 */
	public static String getConfigDir() {
		if (configDir != null) {
			return configDir;
		}
		return getRootDir() + File.separator + "config";
	}

	/**
	 * gets the root directory of the application. default is "."
	 *
	 * @return the root directory of the application config tree
	 */
	public static String getRootDir() {
		if (rootDir != null) {
			return FileUtil.convertPath(rootDir);
		}
		return ".";
	}

	/**
	 * gets the data directory relative to the projects directory, where external file data (e.g. *.csv files) for projects is stored.
	 *
	 * @return the data directory
	 */
	public String getDataDir() {
		String dir = globalDataDir;
		if (dir == null) {
			throw new IllegalStateException("The data directory is not set (the application sets it at startup)");
		}
		return FileUtil.convertPath(dir);
	}

	/**
	 * gets the directory for all temporary files generated from server.
	 *
	 * @return the temp directory
	 * @throws ConfigurationException
	 * @throws IOException
	 */
	public String getTempDir() throws ConfigurationException, IOException {

		String tempPath = System.getProperty("java.io.tmpdir");
		if (!tempPath.endsWith(File.separator)) {
			tempPath = tempPath + File.separator;
		}

		if (FileUtil.isRelativ(tempPath)) {
			// In tomcat server mode: use ./tomcat/temp (./tomcat/webapps/etlserver/../../temp) if this directory exists
			String tempServerPath = Settings.getRootDir() + File.separator + tempPath;
			File tempServerFile = new File(tempServerPath);
			if (!tempServerFile.exists()) {
				tempServerFile.mkdirs();
			}
			return tempServerPath;
		}
		return tempPath;

	}

	/**
	 * gets the instance of this settings class.
	 *
	 * @return the Settings class
	 */
	public static Settings getInstance() {
		return Holder.INSTANCE;
	}

	/**
	 * Reads a setting through {@link #getExternalProperties}, falling back to
	 * {@code defaultValue} if no provider is wired yet (e.g. in a standalone
	 * Java harness with no host application bootstrap) or the key is unset.
	 * Exposed publicly for the rare one-off lookup that doesn't warrant its
	 * own typed getter below.
	 */
	public String getSetting(String key, String defaultValue) {
		if (externalSettings == null) {
			return defaultValue;
		}
		return externalSettings.getProperty(key, defaultValue);
	}

	/**
	 * The backend {@code TableSource}'s default cache type resolves against
	 * ({@code disk}/{@code memory}/...). Was config.xml's persistence.storage.
	 */
	public String getStorage() {
		return getSetting("colibri.settings.persistence.storage", "disk");
	}

	/** Seconds to wait for a server to accept a connection (files by URL or SFTP). */
	public int getConnectTimeout() {
		return Integer.parseInt(getSetting("colibri.settings.connections.connectTimeout", "30"));
	}

	/** Seconds to wait for a server that sends nothing (files by URL), 0: no limit. */
	public int getReadTimeout() {
		return Integer.parseInt(getSetting("colibri.settings.connections.readTimeout", "600"));
	}

	/**
	 * Whether {@code ConfigValidator} validates component XML against its
	 * schema. Was config.xml's projects.validate.
	 */
	public boolean isValidationEnabled() {
		return Boolean.parseBoolean(getSetting("colibri.settings.projects.validate", "true"));
	}

	/**
	 * Purely informational -- surfaced via {@code ETLRestResource}'s
	 * {@code /status} endpoint, not applied as an active log level anywhere.
	 * Was config.xml's projects.loglevel.
	 */
	public String getLogLevel() {
		return getSetting("colibri.settings.projects.loglevel", "info");
	}

	public int getCompiledScriptMaxCache() {
		return Integer.parseInt(getSetting("colibri.settings.executions.compiledScriptMaxCache", "1000"));
	}

	/**
	 * Default {@code FailStatus} for a job/execution that hasn't set its own.
	 * Was config.xml's executions.#failStatus.
	 */
	public String getFailStatus() {
		return getSetting("colibri.settings.executions.failStatus", "ERROR");
	}

	/**
	 * Default {@code SyncModes} for a new execution. Was config.xml's
	 * executions.#syncMode.
	 */
	public String getSyncMode() {
		return getSetting("colibri.settings.executions.syncMode", "single");
	}

	/**
	 * Default force-evaluation flag consulted by {@code Function} when a
	 * function's own XML doesn't set one. Was config.xml's
	 * executions.#forceEval.
	 */
	public boolean getForceEval() {
		return Boolean.parseBoolean(getSetting("colibri.settings.executions.forceEval", "true"));
	}

	/**
	 * Default {@code CacheReuse} for a job/execution that hasn't set its own
	 * (see {@code Context.getCacheReuse()}). Was config.xml's
	 * executions.#cacheReuse.
	 */
	public String getCacheReuse() {
		return getSetting("colibri.settings.executions.cacheReuse", "all");
	}

	public boolean getParallelStreams() {
		return Boolean.parseBoolean(getSetting("colibri.settings.executions.parallelStreams", "true"));
	}

	/**
	 * Whether {@code key} (already {@code NamingUtil.internal(...)}-prefixed)
	 * is one of the well-known execution parameters seeded from these
	 * settings (see {@code ContextFactory.addExecutionParameters}), as
	 * opposed to an unrecognized/mistyped internal-looking variable name.
	 */
	public boolean isKnownExecutionParameter(String key) {
		return KNOWN_EXECUTION_PARAMETERS.contains(key);
	}

	/**
	 * Activates the writing of added projects to disk. In Server-Mode it should be true, in Standalone-Mode false
	 *
	 * @param autoSave
	 */
	public void setAutoSave(boolean autoSave) {
		this.autoSave = autoSave;
	}

	/**
	 * are added projects written to disk
	 *
	 * @return
	 */
	public boolean getAutoSave() {
		return autoSave;
	}

	public ISettingsProvider getExternalProperties() {
		return externalSettings;

	}

	public void setExternalProperties(ISettingsProvider externalProperties) {
		this.externalSettings = externalProperties;

	}

}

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

package com.proclos.etl.components.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.IOUtils;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IFileLocationHolder;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.file.FileDescriptor;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.scriptapi.Scanable;
import com.proclos.etl.core.scriptapi.ScriptAPI;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.components.connection.OLAPDriverConnection;
import com.proclos.etl.components.connection.PaloToFluxMigrator;
import com.proclos.etl.components.connection.StructureComparator;
import com.proclos.joc.JocCapability;
import com.proclos.joc.OlapException;
import com.proclos.joc.ICell;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.etl.core.olap.ConnectionManager;

public class OlapAPI extends ScriptAPI {

	public static enum Levels {
		ERROR, WARN, INFO, DEBUG, OFF
	};

	private static String paloShared;
	private static final String CURRENCY_TIME = "Time";
	private static final String CURRENCY_CURRENCIES = "Currencies";
	private static final String CURRENCY_REFERENCE = "EUR";

	private Levels loglevel = Levels.ERROR;

	private static File removeCorruptedEntities(String downloadFile) throws Exception {
		File tempFile = File.createTempFile(downloadFile, "");
		try (ZipFile zipFile = new ZipFile(downloadFile); OutputStream os = new FileOutputStream(tempFile); ZipOutputStream zos = new ZipOutputStream(os);) {
			List<ZipEntry> entries = zipFile.stream().filter(z -> (!z.getName().endsWith("corrupt") && !z.getName().endsWith("tmp")))
					.collect(Collectors.toList());
			for (ZipEntry z : entries) {
				zos.putNextEntry(z);
				IOUtils.copy(zipFile.getInputStream(z), zos);
				zos.closeEntry();
			}
			zos.finish();
			zos.flush();
			zos.close();
			os.flush();
		}
		return Files.move(tempFile.toPath(), new File(downloadFile).toPath(), StandardCopyOption.REPLACE_EXISTING).toFile();
	}

	/**
	 * Name of the single zip entry holding an embedded engine's database file. An embedded
	 * engine (fluxolap) writes its own snapshot format, not a zip like legacy Palo; wrapping
	 * it keeps the backup a {@code .zip} download and restore upload for both backends.
	 */
	private static final String EMBEDDED_BACKUP_ENTRY = "database.fluxolap";

	public static File prepareOlapBackup(String dbName, IConnection olap, String paloShared) throws Exception {
		File downloadFile = null;
		String path = null;
		// get suffix for backup file
		IDatabase database = olap.getDatabaseByName(dbName);
		if (database == null) {
			throw new ComponentRuntimeException("OLAP database " + dbName + " does not exist.");
		}
		String suffix = ".zip";
		String filename = database.getName() + System.currentTimeMillis();
		String[] mount = paloShared.split(":");
		if (olap.supports(JocCapability.LOCAL_FILES)) {
			// the driver writes the file itself (the embedded engine, or a fluxolap server's file fetched over HTTP): local
			// paths only, colibri.olap.shared's server half (the path inside a separate Palo container) does not exist here.
			return prepareEmbeddedBackup(database, new File(mount[0], filename + suffix));
		}
		path = mount[1] + File.separator + filename + suffix;
		File paloTarget = new File(path); // delete left over files. if file exists, palo will not export.
		if (paloTarget.exists()) {
			paloTarget.delete();
		}
		boolean done = false;
		int retry = 0;
		int maxRetry = 5;
		while (!done && retry < maxRetry) {
			try {
				database.backup(path);
				done = true;
			} catch (OlapException e) {
				if (!e.getMessage().endsWith("1034)")) { // there somehow is sometimes a timing problem. We just retry and normally it works then
					throw e;
				} else {
					retry++;
				}
			}
		}
		if (retry >= maxRetry) {
			throw new ComponentRuntimeException("Backup failed.");
		}
		downloadFile = new File(mount[0] + File.separator + filename + suffix);
		return removeCorruptedEntities(downloadFile.getAbsolutePath());
	}

	private static File prepareEmbeddedBackup(IDatabase database, File zip) throws Exception {
		File raw = File.createTempFile(database.getName(), ".fluxolap");
		try {
			database.backup(raw.getAbsolutePath());
			try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
				zos.putNextEntry(new ZipEntry(EMBEDDED_BACKUP_ENTRY));
				Files.copy(raw.toPath(), zos);
				zos.closeEntry();
			}
			return zip;
		} finally {
			raw.delete();
		}
	}

	public static boolean restoreOlapBackup(String dbName, IConnection backend, InputStream input, String paloShared) throws Exception {
		if (backend.supports(JocCapability.LOCAL_FILES)) {
			return restoreEmbeddedBackup(dbName, backend, input);
		}
		File tmpFile = null;
		try {
			String filename = dbName + System.currentTimeMillis() + ".zip";
			String[] mount = paloShared.split(":");
			tmpFile = new File(mount[0] + File.separator + filename);
			try (InputStream _ = input) {
				Files.copy(input, tmpFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
				tmpFile = removeCorruptedEntities(tmpFile.getAbsolutePath());
			}
			backend.restoreDatabase(dbName, DatabaseType.DATABASE_NORMAL, mount[1] + File.separator + filename);
			log.info("Restore of olap database " + dbName + " done.");
			return true;
		} finally {
			if (tmpFile != null) {
				tmpFile.delete();
			}
		}
	}

	private static boolean restoreEmbeddedBackup(String dbName, IConnection backend, InputStream input) throws Exception {
		File zip = File.createTempFile(dbName, ".zip");
		File raw = File.createTempFile(dbName, ".fluxolap");
		try {
			try (InputStream _ = input) {
				Files.copy(input, zip.toPath(), StandardCopyOption.REPLACE_EXISTING);
			}
			try (ZipFile zipFile = new ZipFile(zip)) {
				ZipEntry entry = zipFile.getEntry(EMBEDDED_BACKUP_ENTRY);
				if (entry == null) {
					throw new IllegalArgumentException("Not a fluxolap database backup (no " + EMBEDDED_BACKUP_ENTRY + " entry). Backups of the legacy OLAP server cannot be restored here.");
				}
				try (InputStream in = zipFile.getInputStream(entry)) {
					Files.copy(in, raw.toPath(), StandardCopyOption.REPLACE_EXISTING);
				}
			}
			backend.restoreDatabase(dbName, DatabaseType.DATABASE_NORMAL, raw.getAbsolutePath());
			log.info("Restore of olap database " + dbName + " done.");
			return true;
		} finally {
			zip.delete();
			raw.delete();
		}
	}

	private IOLAPConnection getOlapConnection(@Scanable(type = ITypes.Managers.connections) String connection) throws ConfigurationException {
		try {
			String locatorstr = getProjectName() + ".connections." + connection;
			Locator locator = Locator.parse(locatorstr);
			IOLAPConnection olapConnection = (IOLAPConnection) getComponentContext().getComponent(locator);
			return olapConnection;
		} catch (Exception e) {
			throw new ConfigurationException(Errors.describe(e), e);
		}
	}

	public IConnection getConnection(@Scanable(type = ITypes.Managers.connections) String connection) throws ConfigurationException, ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(connection);
			return (IConnection) olapConn.open();
		} catch (Exception e) {
			errorHandling("Could not get connection " + connection + ": " + e.getMessage());
			return null;
		} finally {
		}
	}

	public IDatabase getDatabase(@Scanable(type = ITypes.Managers.connections) String connection) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(connection);
			return olapConn.getDatabase(false, true);
		} catch (Exception e) {
			errorHandling("Could not get database from connection " + connection + ": " + e.getMessage());
			return null;
		} finally {
			// this can not be done since the OLAP connection maybe reused (e.g. CubeLoad)
			// if(olapConn!=null)
			// olapConn.close();
		}

	}

	/**
	 * Structurally compares a Palo server's databases with the embedded fluxolap engine's (dimensions: element sets and
	 * hierarchy; cubes: cell values, matched by path element names since ids aren't shared across backends). Called
	 * explicitly from a script step wherever the job wants to check fluxolap actually matches the Palo server.
	 *
	 * @param connection        the name of a {@code Palo} connection (the Palo server, with user and password); compared
	 *                          with the embedded fluxolap engine. Until 2026-11-16 an {@code Olap} connection read as Palo
	 * @param databaseNameRegex full-match regex against candidate database names, comparing every matched {@code DATABASE_NORMAL} database (e.g. to verify a whole {@code migrateToFlux} batch at once); if null/empty, only the single database this connection is configured for is compared
	 * @param cube              compare only this cube, or every cube if null/empty
	 * @param dimension         compare only this dimension, or every dimension if null/empty
	 * @return a report of every difference found; empty if none
	 */
	public String compareStructures(@Scanable(type = ITypes.Managers.connections) String connection, String databaseNameRegex, String cube,
			String dimension) throws ComponentRuntimeException {
		try {
			IOLAPConnection olapConn = getOlapConnection(connection);
			IConnection legacy = openPalo(olapConn, connection);
			IConnection flux = ConnectionManager.getInstance().getEmbeddedConnection();
			if (databaseNameRegex != null && !databaseNameRegex.isBlank()) {
				return StructureComparator.compare(legacy, flux, databaseNameRegex, dimension, cube, 1e-6);
			}
			String dbName = olapConn.getDatabase();
			IDatabase legacyDb = legacy.getDatabaseByName(dbName);
			IDatabase fluxDb = flux.getDatabaseByName(dbName);
			if (legacyDb == null) {
				throw new ComponentRuntimeException("Database " + dbName + " does not exist on the legacy backend of connection " + connection + ".");
			}
			if (fluxDb == null) {
				throw new ComponentRuntimeException("Database " + dbName + " does not exist on the flux backend of connection " + connection + ".");
			}
			return StructureComparator.compare(legacyDb, fluxDb, dimension, cube, 1e-6);
		} catch (ComponentRuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to compare structures for connection " + connection + ": " + Errors.describe(e), e);
		}
	}

	/**
	 * One-time, direct migration of existing legacy Palo databases into the
	 * embedded fluxolap engine -- for databases that must be carried over
	 * as-is (e.g. historical archives whose original ETL logic has since
	 * changed and must not be rerun). Uses the same two connections as
	 * {@link #compareStructures}, so use {@link #compareStructures}
	 * afterwards to verify structure, and consider a cell-value spot check
	 * too -- there is no automated cell-value reconciliation in this project
	 * (see the fluxolap architecture docs), and a frozen archive only gets
	 * migrated once.
	 *
	 * @param connection        the name of a {@code Palo} connection: the Palo server to copy from (until 2026-11-16 an {@code Olap} connection read as Palo). The destination is the embedded fluxolap engine
	 * @param databaseNameRegex full-match regex against each candidate database's name; only {@code DATABASE_NORMAL} databases are ever considered, regardless of match (system/userinfo databases like Palo's own "System" are never migrated)
	 * @param overwrite         if true, an already-existing destination database is destroyed and recreated from scratch; if false, it is left untouched and reported as skipped
	 * @return a human-readable per-database report
	 */
	public String migrateToFlux(@Scanable(type = ITypes.Managers.connections) String connection, String databaseNameRegex, boolean overwrite)
			throws ComponentRuntimeException {
		try {
			IOLAPConnection olapConn = getOlapConnection(connection);
			IConnection legacy = openPalo(olapConn, connection);
			IConnection flux = ConnectionManager.getInstance().getEmbeddedConnection();
			String report = PaloToFluxMigrator.migrate(legacy, flux, databaseNameRegex, overwrite, line -> log.info(line));
			log.info("migrateToFlux for connection " + connection + " done:\n" + report);
			return report;
		} catch (ComponentRuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to migrate databases for connection " + connection + ": " + Errors.describe(e), e);
		}
	}

	/**
	 * The Palo side of {@link #compareStructures} and {@link #migrateToFlux}: the named {@code Palo} connection, opened
	 * through its own component (closed with the execution).
	 */
	private IConnection openPalo(IOLAPConnection olapConn, String connection) throws ComponentRuntimeException {
		if (!(olapConn instanceof OLAPDriverConnection palo) || !"palo".equals(palo.getServerName())) {
			throw new ComponentRuntimeException("Connection " + connection + " must be a Palo connection (type Palo: the Palo server with host, port, "
					+ "user and password). Since 2026-11-16 an Olap connection is no longer read as a Palo server.");
		}
		return palo.open();
	}

	/**
	 * set the log level for exceptions in OLAP requests
	 *
	 * @param level Loglevel (ERROR, WARN, INFO, DEBUG, OFF)
	 */
	public void setLogLevel(String level) {
		try {
			loglevel = Levels.valueOf(level);
		} catch (Exception e) {
			fail("Invalid Log Level " + level + ". Allowed values are ERROR, WARN, INFO, DEBUG, OFF", null);
		}
	}

	/**
	 * gets the log level for exceptions in OLAP requests
	 * 
	 * @return
	 */
	public Levels getLogLevel() {
		return loglevel;
	}

	/**
	 * raises log message with globally set LogLevel, if LogLevel is OFF raises a ComponentRuntimeException
	 * 
	 * @param message text of log message
	 * @throws ComponentRuntimeException
	 */
	private void errorHandling(String message) throws ComponentRuntimeException {
		switch (loglevel) {
		case ERROR:
			fail(message, null);
			break;
		case WARN:
			log.warn(message);
			break;
		case INFO:
			log.info(message);
			break;
		case DEBUG:
			log.debug(message);
			break;
		case OFF:
			throw new ComponentRuntimeException(message);
		}
	}

	/**
	 * gets the cell value of a Palo cube
	 * 
	 * @param connection  name of the palo connection in the ETL project
	 * @param cube        name of the cube
	 * @param coordinates list of elmenents for the cube dimensions
	 * @return cube cell value
	 * @throws ComponentRuntimeException
	 */
	public Object data(@Scanable(type = ITypes.Managers.connections) String connection, String cube, String[] coordinates) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(connection);
			IDatabase db = olapConn.getDatabase(false, true);
			ICube c = db.getCubeByName(cube);
			if (c == null) {
				throw new ComponentRuntimeException("Cube " + cube + " does not exist.");
			}
			IDimension[] dims = c.getDimensions();
			// check for correct number of dimensions
			if (dims.length != coordinates.length) {
				throw new ComponentRuntimeException("Number of dimensions does not match");
			}
			IElement[] elements = new IElement[coordinates.length];
			for (int i = 0; i < coordinates.length; i++) {
				elements[i] = dims[i].getElementByName(coordinates[i]);
				if (elements[i] == null) {
					throw new ComponentRuntimeException("Element " + coordinates[i] + " does not exist in dimension " + dims[i].getName());
				}
			}
			ICell cell = c.getCell(elements);
			return cell.getValue();

		} catch (Exception e) {
			errorHandling("Could not get cell data from cube " + cube + ": " + e.getMessage());
			return null;
		} finally {
			// this can not be done since the OLAP connection maybe reused (e.g. CubeLoad)
			// if(olapConn!=null)
			// olapConn.close();
		}
	}

	public IElement getElementByName(@Scanable(type = ITypes.Managers.connections) String connection, String dimension, String element)
			throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(connection);
			IDatabase db = olapConn.getDatabase(false, true);
			IDimension d = db.getDimensionByName(dimension);
			if (d == null) {
				throw new ComponentRuntimeException("Dimension " + dimension + " does not exist.");
			}
			return d.getElementByName(element);

		} catch (Exception e) {
			errorHandling("Could not element from dimension " + dimension + ": " + e.getMessage());
			return null;
		} finally {
		}
	}

	public IElement getElementById(@Scanable(type = ITypes.Managers.connections) String connection, String dimension, int id) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(connection);
			IDatabase db = olapConn.getDatabase(false, true);
			IDimension d = db.getDimensionByName(dimension);
			if (d == null) {
				throw new ComponentRuntimeException("Dimension " + dimension + " does not exist.");
			}
			IElement e = d.getElementById(id);
			return e;
		} catch (Exception e) {
			errorHandling("Could not element from dimension " + dimension + ": " + e.getMessage());
			return null;
		} finally {
		}
	}

	/**
	 * Renames an element of a dimension
	 * 
	 * @param connection
	 * @param dimension
	 * @param oldName
	 * @param newName
	 * @throws ComponentRuntimeException
	 */
	public void erename(@Scanable(type = ITypes.Managers.connections) String connection, String dimension, String oldName, String newName)
			throws ComponentRuntimeException {
		erename(connection, dimension, new String[] { oldName }, new String[] { newName });
	}

	/**
	 * Renames a list of elements of a dimension
	 * 
	 * @param connection
	 * @param dimension
	 * @param oldNames
	 * @param newNames
	 * @throws ComponentRuntimeException
	 */
	public void erename(@Scanable(type = ITypes.Managers.connections) String connection, String dimension, String[] oldNames, String[] newNames)
			throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(connection);
			IDatabase db = olapConn.getDatabase(false, true);
			IDimension dim = db.getDimensionByName(dimension);
			if (dim == null) {
				throw new ComponentRuntimeException("Dimension " + dimension + " does not exist.");
			}
			for (int i = 0; i < oldNames.length; i++) {
				if (!oldNames[i].equals(newNames[i])) {
					dim.renameElement(oldNames[i], newNames[i]);
				}
			}
		} catch (Exception e) {
			errorHandling("Could not rename elements in dimension " + dimension + ": " + e.getMessage());
		}
	}

	/**
	 * Saves the database and all of its cubes in an aggregated form to disk
	 * 
	 * @param connection name of the palo connection in the ETL project
	 * @return true if the database save has been successful, otherwise false
	 * @throws ComponentRuntimeException
	 */
	public boolean backupDatabase(@Scanable(type = ITypes.Managers.connections) String olapConnection, String database,
			@Scanable(type = ITypes.Managers.connections) String fileConnection) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		File downloadFile = null;
		try {
			olapConn = getOlapConnection(olapConnection);
			String suffix = ".zip";
			String filename = database + suffix;
			log.info("Backup Jedox database  " + database);
			downloadFile = prepareOlapBackup(database, olapConn.open(), paloShared);
			String locatorstr = new Locator().add(getProjectName()).add(ITypes.Connections).add(fileConnection).toString();
			Locator locator = Locator.parse(locatorstr);
			IComponent component = getComponentContext().getComponent(locator);
			if (component instanceof IFileLocationHolder) {
				IFileLocationHolder holder = (IFileLocationHolder) component;
				IFileLocation location = holder.getLocation();
				try (InputStream is = new FileInputStream(downloadFile);
						OutputStream os = location.getOutputStream(holder.getDatabase() + File.separator + filename, SSLModes.verify, holder.getUser(),
								holder.getPassword())) {
					IOUtils.copy(is, os);
				}
			} else {
				errorHandling("Connection " + fileConnection + " not found or not suitable for files");
				return false;
			}
		} catch (Exception e) {
			errorHandling("Backup of Jedox database via connection " + olapConnection + " failed: " + e.getMessage());
			return false;
		} finally {
			if (downloadFile != null) {
				downloadFile.delete();
			}
		}
		return true;
	}

	public boolean restoreDatabase(@Scanable(type = ITypes.Managers.connections) String olapConnection, String database,
			@Scanable(type = ITypes.Managers.connections) String fileConnection) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		File tmpFile = null;
		try {
			olapConn = getOlapConnection(olapConnection);
			log.info("Restore Jedox database  " + database);
			String filename = database + ".zip";
			String locatorstr = new Locator().add(getProjectName()).add(ITypes.Connections).add(fileConnection).toString();
			Locator locator = Locator.parse(locatorstr);
			IComponent component = getComponentContext().getComponent(locator);
			if (component instanceof IFileLocationHolder) {
				IFileLocationHolder holder = (IFileLocationHolder) component;
				IFileLocation location = holder.getLocation();
				try (InputStream is = location.getInputStream(holder.getDatabase() + File.separator + filename, SSLModes.verify, holder.getUser(),
						holder.getPassword())) {
					return restoreOlapBackup(database, olapConn.open(), is, paloShared);
				}
			} else {
				errorHandling("Connection " + fileConnection + " not found or not suitable for files");
				return false;
			}
		} catch (Exception e) {
			errorHandling("Restore of Jedox database via connection " + olapConnection + " failed: " + e.getMessage());
			return false;
		} finally {
			if (tmpFile != null) {
				tmpFile.delete();
			}
		}
	}

	public static String getPaloShared() {
		return paloShared;
	}

	public static void setPaloShared(String paloShared) {
		OlapAPI.paloShared = paloShared;
	}

	public void backupDatabases(@Scanable(type = ITypes.Managers.connections) String olapConnection,
			@Scanable(type = ITypes.Managers.connections) String fileConnection, boolean dirtyOnly) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(olapConnection);
			for (IDatabase d : olapConn.open().getDatabases()) {
				if (IDatabase.DatabaseType.DATABASE_NORMAL.equals(d.getType()) && (d.isChangedSinceBackup() || !dirtyOnly)) {
					long covered = d.writes();
					if (backupDatabase(olapConnection, d.getName(), fileConnection)) {
						d.setBackedUp(covered);
					}
				}
			}
		} catch (Exception e) {
			errorHandling("Failed to backup dirty databases:" + e.getMessage());
		}
	}

	public void restoreDatabases(@Scanable(type = ITypes.Managers.connections) String olapConnection,
			@Scanable(type = ITypes.Managers.connections) String fileConnection) throws ComponentRuntimeException {
		try {
			String locatorstr = getProjectName() + ".connections." + fileConnection;
			Locator locator = Locator.parse(locatorstr);
			IComponent component = getComponentContext().getComponent(locator);
			if (component instanceof IFileLocationHolder) {
				IFileLocationHolder holder = (IFileLocationHolder) component;
				IFileLocation location = holder.getLocation();
				for (FileDescriptor d : location.getFiles(holder.getDatabase(), true, ".zip", false, SSLModes.trust, holder.getUser(), holder.getPassword())) {
					if (!d.getName().startsWith("Config")) {
						restoreDatabase(olapConnection, d.getName().substring(0, d.getName().indexOf('.')), fileConnection);
					}
				}
			}
		} catch (Exception e) {
			errorHandling("Failed to restore saved databases:" + e.getMessage());
		}
	}

	public void clearCube(@Scanable(type = ITypes.Managers.connections) String connection, String cube) {
		try {
			IOLAPConnection olapConn = getOlapConnection(connection);
			ICube olapCube = olapConn.getDatabase(false, true).getCubeByName(cube);
			if (olapCube != null) {
				olapCube.clear();
				log.info("Cleared successfully cube " + cube);
			} else {
				fail("Cube " + cube + " not found via connection " + connection, null);
			}
		} catch (Exception e) {
			fail("Failed to clear cube: " + Errors.describe(e), Errors.internal(e));
		}
	}

	/** An empty cell is no rate: it would make the amount 0, or infinite. */
	private static double rate(ICube cube, IElement[] coordinates) throws ComponentRuntimeException {
		Object value = cube.getCell(coordinates).getValue();
		double rate = value != null ? Double.parseDouble(value.toString()) : 0;
		if (rate == 0) {
			throw new ComponentRuntimeException("Cube " + cube.getName() + " has no rate for " + coordinates[1].getName() + " at " + coordinates[0].getName());
		}
		return rate;
	}

	public Double convertCurrency(@Scanable(type = ITypes.Managers.connections) String olapConnection, String cube, String date, String fromCurrency,
			String toCurrency, Double value) throws ComponentRuntimeException {
		IOLAPConnection olapConn = null;
		try {
			olapConn = getOlapConnection(olapConnection);
			ICube olapCube = olapConn.getDatabase(false, true).getCubeByName(cube);
			IDimension time = olapCube.getDimensionByName(CURRENCY_TIME);
			IDimension currencies = olapCube.getDimensionByName(CURRENCY_CURRENCIES);
			if (time == null) {
				throw new ComponentRuntimeException("Dimension " + CURRENCY_TIME + " not found in currency cube " + cube);
			}
			if (currencies == null) {
				throw new ComponentRuntimeException("Dimension " + CURRENCY_CURRENCIES + " not found in currency cube " + cube);
			}
			IElement dateElement = time.getElementByName(date);
			if (dateElement == null) {
				throw new ComponentRuntimeException("Element " + date + " not found in dimension " + CURRENCY_TIME + " of cube " + cube);
			}
			IElement fromElement = null;
			if (!CURRENCY_REFERENCE.equalsIgnoreCase(fromCurrency)) {
				fromElement = currencies.getElementByName(fromCurrency);
				if (fromElement == null) {
					throw new ComponentRuntimeException("Element " + fromCurrency + " not found in dimension " + CURRENCY_CURRENCIES + " of cube " + cube);
				}
			}
			IElement toElement = null;
			if (!CURRENCY_REFERENCE.equalsIgnoreCase(toCurrency)) {
				toElement = currencies.getElementByName(toCurrency);
				if (toElement == null) {
					throw new ComponentRuntimeException("Element " + toCurrency + " not found in dimension " + CURRENCY_CURRENCIES + " of cube " + cube);
				}
			}
			if (Objects.equals(fromElement, toElement)) {
				return value; // no conversion necessary
			} else {
				double convToHouse = 1;
				double convFromHouse = 1;
				IElement[] coords = new IElement[2];
				coords[0] = dateElement;
				if (fromElement != null) {
					coords[1] = fromElement;
					convToHouse = rate(olapCube, coords);
				}
				if (toElement != null) {
					coords[1] = toElement;
					convFromHouse = rate(olapCube, coords);
				}
				return value * convFromHouse / convToHouse;
			}
		} catch (Exception e) {
			errorHandling("Failed to convert currencies:" + e.getMessage());
			return null;
		}
	}

	public void shutdownServer(@Scanable(type = ITypes.Managers.connections) String connection) {
		try {
			IOLAPConnection olapConn = getOlapConnection(connection);
			IConnection olap = olapConn.open();
			olap.shutdownServer();
			if (olap.isEmbedded()) {
				log.info("Embedded Olap databases have been saved and unloaded, preload started.");
			} else if (olap.supports(JocCapability.LOCAL_FILES)) {
				log.info("The fluxolap server has saved its databases (it keeps them loaded; it is not restarted).");
			} else {
				log.info("Olap Server has been shutdown. You should have a restart policy in place..");
			}
		} catch (Exception e) {
			fail("Failed to shutdown Olap Server: " + Errors.describe(e), Errors.internal(e));
		}
	}

}

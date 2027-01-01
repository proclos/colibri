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

package com.proclos.colibriweb.olap.transfer;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jboss.logging.Logger;

import com.proclos.colibriweb.olap.OlapEngineStatistics;
import com.proclos.etl.components.scriptapi.OlapAPI;
import com.proclos.etl.core.config.Settings;
import com.proclos.joc.JocCapability;
import com.proclos.joc.ICube;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension;
import com.proclos.etl.core.olap.ConnectionManager;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

/**
 * Transfer of OLAP databases between installations (plan {@code olap-transfer.md}). The source side: which own databases may leave
 * this installation (shareable unless private), what they are (the catalog, a database's modification time and whether it is
 * settled) and their export. A database is <i>own</i> when it is not itself a copy taken from another installation
 * ({@link OlapTransfer}); copies are never offered on.
 */
@ApplicationScoped
public class OlapTransferService {

	private static final Logger log = Logger.getLogger(OlapTransferService.class);

	/** One export at a time: an export loads the database and writes a file of its size. */
	private static final Semaphore EXPORTS = new Semaphore(1);

	@Inject
	EntityManager em;

	/** A shareable own database in the catalog; {@code cells} only when it is loaded. */
	public record CatalogEntry(String name, boolean loaded, Long cells) {
	}

	/** One cube of a described database. */
	public record CubeInfo(String name, Long modified, long cells) {
	}

	/**
	 * A shareable own database in detail: {@code modified} the newest modification time of its cubes and dimensions (unix seconds,
	 * this installation's clock; null when none is known), {@code settled} no unsaved changes (no load into it running).
	 */
	public record DatabaseDescription(String name, Long modified, boolean settled, List<CubeInfo> cubes) {
	}

	/** An export: the backup zip (the caller deletes it), its sha-256 and the database's modification time when it was made. */
	public record Export(File file, String sha256, Long modified) {
	}

	/** Why a database can't be described or exported. */
	public static class TransferRefusedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public enum Reason {
			/** No such database, or it is private, or it is itself a copy. */
			NOT_SHAREABLE,
			/** Unsaved changes: a load into it runs. */
			NOT_SETTLED,
			/** Another export runs. */
			BUSY
		}

		private final Reason reason;

		public TransferRefusedException(Reason reason, String message) {
			super(message);
			this.reason = reason;
		}

		public Reason getReason() {
			return reason;
		}
	}

	// ---- sharing state ----------------------------------------------------------------------------------------------------

	private OlapSharing sharing(String databaseName) {
		return em.createQuery("from OlapSharing where databaseName = :name", OlapSharing.class).setParameter("name", databaseName).getResultStream().findFirst()
				.orElse(null);
	}

	public boolean isPrivate(String databaseName) {
		OlapSharing row = sharing(databaseName);
		return row != null && row.isPrivateDatabase();
	}

	/** Sets an own database private (never leaves this installation) or shareable again. */
	@Transactional
	public void setPrivate(String databaseName, boolean privateDatabase) {
		OlapSharing row = sharing(databaseName);
		if (privateDatabase) {
			if (row == null) {
				row = new OlapSharing();
				row.setDatabaseName(databaseName);
			}
			row.setPrivateDatabase(true);
			em.persist(row);
		} else if (row != null) {
			em.remove(row);
		}
		log.infof("OLAP database %s is now %s", databaseName, privateDatabase ? "private" : "shareable");
	}

	/** Keeps the sharing state and a copy's row with a database that was renamed. */
	@Transactional
	public void renamed(String oldName, String newName) {
		OlapSharing row = sharing(oldName);
		if (row != null) {
			row.setDatabaseName(newName);
		}
		OlapTransfer copy = transfer(oldName);
		if (copy != null) {
			copy.setDatabaseName(newName);
		}
	}

	/** Forgets a database that was deleted. */
	@Transactional
	public void deleted(String databaseName) {
		OlapSharing row = sharing(databaseName);
		if (row != null) {
			em.remove(row);
		}
		OlapTransfer copy = transfer(databaseName);
		if (copy != null) {
			em.remove(copy);
		}
	}

	OlapTransfer transfer(String databaseName) {
		return em.createQuery("from OlapTransfer where databaseName = :name", OlapTransfer.class).setParameter("name", databaseName).getResultStream().findFirst()
				.orElse(null);
	}

	/** Whether the database is a copy taken from another installation. */
	public boolean isTransferred(String databaseName) {
		return transfer(databaseName) != null;
	}

	/** The copy's row, or null for an own database. */
	public OlapTransfer getTransfer(String databaseName) {
		return transfer(databaseName);
	}

	// ---- availability: copies are part of the subscription ----------------------------------------------------------------

	/** Why copies are refused where {@link #available()} is false; the REST API answers it with 501. */
	public static final String NEEDS_EMBEDDED = "Copies of OLAP databases need the embedded engine (colibri subscription)";

	/**
	 * Whether this installation takes part in copies, as source or as target: only where its engine keeps a database read-only
	 * ({@link JocCapability#READ_ONLY_DATABASES}, the embedded engine of the subscription). Elsewhere (the public edition's
	 * fluxolap server, Palo) there are no copies, no sharing and no catalog. Never throws: without an engine it is false.
	 */
	public static boolean available() {
		try {
			return available(ConnectionManager.getInstance().getConnection(null));
		} catch (Exception e) {
			return false;
		}
	}

	/** {@link #available()} for a given connection: it keeps databases read-only. */
	static boolean available(IConnection connection) {
		return connection != null && connection.supports(JocCapability.READ_ONLY_DATABASES);
	}

	// ---- source: catalog, description, export -------------------------------------------------------------------------------

	static IConnection connection() {
		try {
			IConnection connection = ConnectionManager.getInstance().getConnection(null);
			connection.open();
			return connection;
		} catch (Exception e) {
			throw new IllegalStateException("The shared OLAP connection is not available: " + e.getMessage(), e);
		}
	}

	private static Map<String, OlapEngineStatistics.Database> statistics(IConnection connection) {
		OlapEngineStatistics stats = OlapEngineStatistics.parse(connection.getEngineStatistics());
		if (stats == null || stats.engine() == null || stats.engine().databases() == null) {
			return Map.of();
		}
		return stats.engine().databases().stream().collect(Collectors.toMap(OlapEngineStatistics.Database::name, Function.identity(), (a, b) -> a));
	}

	/** Shareable: a normal database of this installation's own, not private and not itself a copy. */
	public boolean isShareable(IDatabase db) {
		return db != null && db.getType() == DatabaseType.DATABASE_NORMAL && !isPrivate(db.getName()) && !isTransferred(db.getName());
	}

	/** The shareable own databases, without loading any. */
	public List<CatalogEntry> catalog() {
		IConnection connection = connection();
		Map<String, OlapEngineStatistics.Database> stats = statistics(connection);
		List<CatalogEntry> result = new ArrayList<>();
		for (IDatabase db : connection.getDatabases()) {
			if (isShareable(db)) {
				OlapEngineStatistics.Database s = stats.get(db.getName());
				boolean loaded = !connection.supports(JocCapability.ENGINE_STATISTICS) || s != null && s.loaded();
				result.add(new CatalogEntry(db.getName(), loaded, loaded && s != null ? s.cells() : null));
			}
		}
		return result;
	}

	private IDatabase shareable(IConnection connection, String name) {
		IDatabase db = connection.getDatabaseByName(name);
		if (!isShareable(db)) {
			throw new TransferRefusedException(TransferRefusedException.Reason.NOT_SHAREABLE, "No shareable database " + name + " here");
		}
		return db;
	}

	private static boolean isLoaded(IConnection connection, String name) {
		if (!connection.supports(JocCapability.ENGINE_STATISTICS)) {
			return true;
		}
		OlapEngineStatistics.Database s = statistics(connection).get(name);
		return s != null && s.loaded();
	}

	/** Unloads a database that was loaded only for this request; one the engine keeps (in use) stays loaded. */
	private static void unloadAgain(IDatabase db) {
		try {
			db.unload();
		} catch (Exception e) {
			log.debugf("OLAP database %s stays loaded: %s", db.getName(), e.getMessage());
		}
	}

	/** A shareable own database's modification time and state. Loads it if needed and unloads it again afterwards. */
	public DatabaseDescription describe(String name) {
		IConnection connection = connection();
		IDatabase db = shareable(connection, name);
		boolean wasLoaded = isLoaded(connection, name);
		try {
			return describe(db);
		} finally {
			if (!wasLoaded) {
				unloadAgain(db);
			}
		}
	}

	private static DatabaseDescription describe(IDatabase db) {
		if (!db.isLoaded()) {
			db.load(); // the Java side reads its cubes and dimensions only on load
		}
		Long modified = null;
		List<CubeInfo> cubes = new ArrayList<>();
		for (ICube cube : db.getCubes(true)) {
			Instant t = cube.getLastModified();
			Long seconds = t != null ? t.getEpochSecond() : null;
			modified = newer(modified, seconds);
			if (cube.getType() == ICube.CubeType.CUBE_NORMAL) {
				cubes.add(new CubeInfo(cube.getName(), seconds, cube.getNumberOfFilledCells().longValue()));
			}
		}
		for (IDimension dimension : db.getDimensions(true)) {
			Instant t = dimension.getLastModified();
			modified = newer(modified, t != null ? t.getEpochSecond() : null);
		}
		return new DatabaseDescription(db.getName(), modified, !db.isDirty(), cubes);
	}

	private static Long newer(Long a, Long b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		return Long.valueOf(Math.max(a, b));
	}

	/**
	 * Exports a shareable own database that is settled: the backup zip as the OLAP explorer's backup makes it. Refused while it has
	 * unsaved changes (also when a write came in during the export) and while another export runs.
	 */
	public Export export(String name) {
		if (!EXPORTS.tryAcquire()) {
			throw new TransferRefusedException(TransferRefusedException.Reason.BUSY, "Another export runs, try again later");
		}
		try {
			IConnection connection = connection();
			IDatabase db = shareable(connection, name);
			boolean wasLoaded = isLoaded(connection, name);
			try {
				DatabaseDescription before = describe(db);
				if (!before.settled()) {
					throw notSettled(name);
				}
				File file = OlapAPI.prepareOlapBackup(name, connection, Settings.getInstance().getExternalProperties().getProperty("colibri.olap.shared"));
				DatabaseDescription after = describe(db);
				if (!after.settled() || !java.util.Objects.equals(before.modified(), after.modified())) {
					file.delete();
					throw notSettled(name);
				}
				String sha256 = sha256(file);
				log.infof("OLAP database %s exported for a transfer: %d bytes, modified %s", name, file.length(), before.modified());
				return new Export(file, sha256, before.modified());
			} finally {
				if (!wasLoaded) {
					unloadAgain(db);
				}
			}
		} catch (TransferRefusedException e) {
			throw e;
		} catch (Exception e) {
			throw new IllegalStateException("Export of " + name + " failed: " + e.getMessage(), e);
		} finally {
			EXPORTS.release();
		}
	}

	private static TransferRefusedException notSettled(String name) {
		return new TransferRefusedException(TransferRefusedException.Reason.NOT_SETTLED, "Database " + name + " has unsaved changes (a load into it runs)");
	}

	static String sha256(File file) throws Exception {
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		try (InputStream in = Files.newInputStream(file.toPath())) {
			byte[] buffer = new byte[1 << 16];
			for (int n; (n = in.read(buffer)) > 0;) {
				digest.update(buffer, 0, n);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}
}

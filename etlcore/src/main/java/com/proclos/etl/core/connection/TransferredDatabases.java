package com.proclos.etl.core.connection;

import com.proclos.etl.core.util.Errors;

import java.util.function.Predicate;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Which OLAP databases of this installation are copies transferred from another installation (colibriweb's OLAP transfer): read-only,
 * refreshed from their source. OLAP loads skip such a database with a warning instead of failing on its read-only flag, so a
 * project can run unchanged on the installation that calculates the database and on those that only take copies. The
 * application that knows the copies sets the provider; without one no database is a copy.
 */
public final class TransferredDatabases {

	private static final Logger log = LogManager.getLogger(TransferredDatabases.class);

	private static volatile Predicate<String> provider = name -> false;

	private TransferredDatabases() {
	}

	public static void setProvider(Predicate<String> isTransferred) {
		provider = isTransferred != null ? isTransferred : name -> false;
	}

	/** Whether the database is a transferred copy; false when the provider can't tell. */
	public static boolean isTransferred(String databaseName) {
		if (databaseName == null) {
			return false;
		}
		try {
			return provider.test(databaseName);
		} catch (Exception e) {
			log.warn("Cannot tell whether OLAP database " + databaseName + " is a transferred copy: " + Errors.describe(e), Errors.internal(e));
			return false;
		}
	}
}

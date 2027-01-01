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

package com.proclos.etl.components.load;

import com.proclos.etl.core.util.Errors;

import java.sql.SQLException;
import java.sql.Statement;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.load.RelationalSQLConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.load.Load;

public class RelationalSQLLoad extends Load {

	private String query;
	private static final Logger log = LogManager.getLogger(RelationalSQLLoad.class);

	public RelationalSQLLoad() {
		setConfigurator(new RelationalSQLConfigurator());
	}

	public RelationalSQLConfigurator getConfigurator() {
		return (RelationalSQLConfigurator) super.getConfigurator();
	}

	public IRelationalConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IRelationalConnection && !(connection instanceof IFileConnection)))
			return (IRelationalConnection) connection;
		throw new ComponentRuntimeException("Relational connection is needed for source " + getName() + ".");
	}

	@Override
	public void executeLoad() {
		log.info("Start processing SQL statement of load " + getName());
		java.sql.Connection connection = null;
		try {
			connection = getConnection().open();
			long updated = executeAll(connection);
			if (!connection.getAutoCommit())
				connection.commit();
			if (updated > 0)
				log.info("Number of records updated: " + updated);
		} catch (SQLException e) {
			rollback(connection); // else the next user of the connection finds an aborted transaction
			getContext().fail(log, "Failed to execute statement: " + query + " - " + Errors.describe(e), null);
		} catch (ComponentRuntimeException e) {
			getContext().fail(log, "Failed to open connection: " + Errors.describe(e), null);
		}
		log.info("Finished load " + getName());
	}

	/** Executes all statements of the load. The results have to be gone through: a driver may report the error of a later statement only there. */
	private long executeAll(java.sql.Connection connection) throws SQLException {
		long updated = 0;
		try (Statement statement = connection.createStatement()) {
			boolean isResultSet = statement.execute(query);
			while (true) {
				if (!isResultSet) {
					int count = statement.getUpdateCount();
					if (count == -1) {
						return updated; // no more results
					}
					updated += count;
				}
				isResultSet = statement.getMoreResults();
			}
		}
	}

	private void rollback(java.sql.Connection connection) {
		try {
			if (connection != null && !connection.getAutoCommit())
				connection.rollback();
		} catch (SQLException e) {
			log.warn("Rollback failed: " + Errors.describe(e));
		}
	}

	public void test() throws ComponentRuntimeException {
		java.sql.Connection connection = null;
		boolean autoCommit = false;
		try {
			connection = getConnection().open();
			autoCommit = connection.getAutoCommit();
			connection.setAutoCommit(false);
			long updated = executeAll(connection);
			if (updated > 0)
				log.info("Number of records that will be updated: " + updated);
		} catch (SQLException e) {
			getContext().fail(log, "Failed to execute statement: " + query + " - " + Errors.describe(e), null);
		} catch (ComponentRuntimeException e) {
			getContext().fail(log, "Failed to open connection: " + Errors.describe(e), null);
		} finally {
			rollback(connection);
			if (autoCommit) {
				try {
					connection.setAutoCommit(true);
				} catch (SQLException e) {
					log.warn("Auto commit not set back: " + Errors.describe(e));
				}
			}
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			query = getConfigurator().getSQL();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

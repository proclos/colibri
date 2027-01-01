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

package com.proclos.etl.core.persistence.generic;

import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.StateManager;
import java.sql.Connection;
import com.proclos.etl.core.util.Errors;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.RelationalNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;

public class GenericBackend extends AbstractStoreBackend {

	private Locator temporaryLocator;
	private boolean hasBackupTable = false;
	private Row backupColumns;

	public GenericBackend(PersistorDefinition definition) throws ComponentRuntimeException {
		setDefinition(definition);
	}

	private Locator getTemporaryLocator() throws ComponentRuntimeException {
		if (temporaryLocator == null) {
			temporaryLocator = getDefinition().getLocator().clone().reduce().add(getDefinition().getLocator().getName() + NamingUtil.internal("temporary"));
			temporaryLocator.setPersistentTable(getPersistence().getPersistentName(getDefinition().getLocator()) + NamingUtil.internal("temporary"));
			temporaryLocator.setPersistentSchema(getDefinition().getLocator().getPersistentSchema()); // renaming doesn't move a table to another schema
		}
		return temporaryLocator;
	}

	private Row getInternalRow() throws ComponentRuntimeException {
		Row internalRow = new Row();
		if (!getDefinition().getColumnDefinition().containsColumn(NamingUtil.internalKeyName())) {
			RelationalNode key = ColumnNodeFactory.getInstance().createRelationalNode(NamingUtil.internalKeyName(), null);
			key.setRole(UpdateModes.primary);
			internalRow.addColumn(key);
		}
		internalRow.addColumns(getDefinition().getColumnDefinition());
		return internalRow;
	}

	protected Row getExternalRow() throws ComponentRuntimeException {
		Row externalRow = new Row();
		externalRow.addColumns(getDefinition().getColumnDefinition());
		return externalRow;
	}

	/**
	 * sets this Datastore writeable. Needs {@link #setDefinition(PersistorDefinition)} to be set.
	 * 
	 * @throws ComponentRuntimeException
	 */
	public void setWriteable() throws ComponentRuntimeException {
		if (getDefinition().isFailSave()) {
			if (!Arrays.asList(Modes.CREATE, Modes.UPDATE).contains(getDefinition().getMode())) {
				throw new ComponentRuntimeException("FailSave only supported with modes CREATE and UPDATE");
			}
			if (isAggregate()) {
				throw new ComponentRuntimeException("FailSave only supported without aggregation");
			}
			keepBackup();
		}
		try {
			super.setWriteable();
			// create and fill temporary store if necessary
			switch (getMode()) {
			case FILL:
				break;
			case TEMPORARY:
				break;
			case DELETE:
				break;
			default:
				if (isAggregate()) {
					// a copy, having an auto-generated primary key: the table keeps its rows until the aggregated ones replace them
					getPersistence().copyTable(getDefinition().getLocator(), getTemporaryLocator(), getInternalRow(), true);
				}
			}
		} catch (Exception e) {
			if (hasBackupTable) {
				try {
					restoreBackup();
				} catch (ComponentRuntimeException e2) {
					e.addSuppressed(e2); // the next run restores it
				}
			}
			throw new ComponentRuntimeException(e);
		}
	}

	/** The columns of a table as it is in the database, null if it can't be read. */
	private Row readColumns(Locator table) {
		try {
			IProcessor processor = initProcessor(getPersistence().getTableResult(table, 1));
			try {
				return processor.current();
			} finally {
				processor.close();
			}
		} catch (ComponentRuntimeException e) {
			log.debug("Table " + table.getPersistentTable() + " can't be read: " + Errors.describe(e));
			return null;
		}
	}

	private boolean hasRows(Locator table) throws ComponentRuntimeException {
		IProcessor processor = getPersistence().getTableResult(table, 1);
		try {
			return processor.next() != null;
		} finally {
			processor.close();
		}
	}

	/** Puts the table aside, under the temporary name. No load without it: a table that is there but can't be kept makes the load fail. */
	private void keepBackup() throws ComponentRuntimeException {
		getPersistence().getConnection(); // ensure connection
		restoreLeftBackup();
		backupColumns = readColumns(getDefinition().getLocator());
		if (backupColumns == null) {
			getPersistence().getTable(getDefinition().getLocator(), getExternalRow()); // a new table; refused if there is one after all
			return;
		}
		try {
			getPersistence().renameTable(getDefinition().getLocator(), getTemporaryLocator(), backupColumns, false);
		} catch (ComponentRuntimeException e) {
			throw new ComponentRuntimeException("The former table can't be kept for a fail-safe load, so nothing was loaded: " + Errors.describe(e), e);
		}
		hasBackupTable = true;
	}

	/**
	 * A run that broke off (a crash, a lost connection) leaves the complete former table under the temporary name and a part of
	 * the new rows in the table. An empty one is the start of a copy that was not made: the table still has its rows. One with
	 * a generated key is the work table of an aggregation, which leaves the table itself as it is.
	 */
	private void restoreLeftBackup() throws ComponentRuntimeException {
		Row columns = readColumns(getTemporaryLocator());
		if (columns == null) {
			return;
		}
		if (columns.containsColumn(NamingUtil.internalKeyName()) || !hasRows(getTemporaryLocator())) {
			getPersistence().dropTable(getTemporaryLocator());
			return;
		}
		backupColumns = columns;
		restoreBackup();
		log.warn("An earlier load to table " + getPersistence().getPersistentName(getDefinition().getLocator()) + " broke off. Its former rows were restored.");
	}

	private void restoreBackup() throws ComponentRuntimeException {
		try {
			getPersistence().dropTable(getDefinition().getLocator());
			getPersistence().renameTable(getTemporaryLocator(), getDefinition().getLocator(), backupColumns, false);
			hasBackupTable = false;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Error on restoring backup table: " + Errors.describe(e), e);
		}
	}

	private String getPrefix(RelationalNode column) {
		switch (column.getRole()) {
		case last:
			return "p.";
		case first:
			return "k.";
		default:
			return "a.";
		}
	}

	private String getColumnName(IColumn column) throws ComponentRuntimeException {
		return getPersistence().escapeName(column.getName()) + ",";
	}

	private String getSelectName(RelationalNode column) throws ComponentRuntimeException {
		String aggSelectName = getPrefix(column) + getPersistence().escapeName(NamingUtil.internal(column.getName())) + ",";
		switch (column.getRole()) {
		case sum:
			return aggSelectName;
		case min:
			return aggSelectName;
		case max:
			return aggSelectName;
		case count:
			return aggSelectName;
		case avg:
			return aggSelectName;
		default:
			return getPrefix(column) + getPersistence().escapeName(column.getName()) + ",";
		}
	}

	private String getAggregateName(RelationalNode column) throws ComponentRuntimeException {
		String aggName = column.getRole().toString() + "(" + getPersistence().escapeName(column.getName()) + ") as "
				+ getPersistence().escapeName(NamingUtil.internal(column.getName())) + ",";
		switch (column.getRole()) {
		case sum:
			return aggName;
		case min:
			return aggName;
		case max:
			return aggName;
		case count:
			return aggName;
		case avg:
			return aggName;
		case key:
			return getPersistence().escapeName(column.getName()) + ",";
		default:
			return "";
		}
	}

	private String getGroupByName(RelationalNode column) throws ComponentRuntimeException {
		switch (column.getRole()) {
		case key:
			return getPersistence().escapeName(column.getName()) + ",";
		default:
			return "";
		}
	}

	private void copyDataAggregated(Locator source, Locator target) throws ComponentRuntimeException {
		log.info("Inserting temporary data from " + source.getPersistentName() + " to " + target.getPersistentName());
		String sourceName = getPersistence().getPersistentName(source);
		String targetName = getPersistence().getPersistentName(target);
		String keyName = getPersistence().escapeName(NamingUtil.internalKeyName());
		String maxID = getPersistence().escapeName(NamingUtil.internal("maxID"));
		String minID = getPersistence().escapeName(NamingUtil.internal("minID"));
		StringBuffer columns = new StringBuffer(" ");
		Row row = getDefinition().getColumnDefinition();
		for (RelationalNode c : row.getColumns(RelationalNode.class)) {
			columns.append(getColumnName(c));
		}
		StringBuffer selects = new StringBuffer(" ");
		for (RelationalNode c : row.getColumns(RelationalNode.class)) {
			selects.append(getSelectName(c));
		}
		StringBuffer aggregates = new StringBuffer(" ");
		for (RelationalNode c : row.getColumns(RelationalNode.class)) {
			aggregates.append(getAggregateName(c));
		}
		StringBuffer groups = new StringBuffer(" ");
		for (RelationalNode c : row.getColumns(RelationalNode.class)) {
			groups.append(getGroupByName(c));
		}
		// separate columns to keep values and column to put / overwrite values
		Row puts = new Row();
		Row keeps = new Row();
		for (RelationalNode c : row.getColumns(RelationalNode.class)) {
			switch (c.getRole()) {
			case last:
				puts.addColumn(c);
				break;
			case first:
				keeps.addColumn(c);
				break;
			default:
			}
		}
		// build 2 separate joins for keeps (minID) and puts (maxID)
		StringBuffer putJoin = new StringBuffer(" ");
		StringBuffer keepJoin = new StringBuffer(" ");
		if (puts.size() > 0) {
			putJoin.append("inner join " + sourceName + " p on a." + maxID + " = p." + keyName);
			aggregates.append("max(" + keyName + ") as " + maxID + ",");
		}
		if (keeps.size() > 0) {
			keepJoin.append("inner join " + sourceName + " k on a." + minID + " = k." + keyName);
			aggregates.append("min(" + keyName + ") as " + minID + ",");
		}
		columns.setCharAt(columns.length() - 1, ' ');
		selects.setCharAt(selects.length() - 1, ' ');
		aggregates.setCharAt(aggregates.length() - 1, ' ');
		groups.setCharAt(groups.length() - 1, ' ');
		try {
			// TODO: cschw: MOVE query execution to generic persistence.
			Statement stm = getPersistence().getConnection().createStatement();
			String sql = "INSERT INTO " + targetName + " (" + columns.toString() + ") SELECT " + selects.toString() + " FROM (SELECT " + aggregates.toString()
					+ " FROM " + sourceName + " GROUP BY " + groups.toString() + ") a " + putJoin.toString() + keepJoin.toString();
			stm.execute(sql);
			log.debug("The number of updated row from \"" + sql + "\" is " + stm.getUpdateCount());
			stm.close();
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Failed to copy aggregated data from " + source + " to " + target + ": " + Errors.describe(e), e);
		}
	}

	/** Replaces the table's content by the aggregated rows of the temporary table, both or nothing. */
	private void replaceByAggregated() throws ComponentRuntimeException {
		Connection connection = getPersistence().getConnection();
		boolean autoCommit = false;
		try {
			autoCommit = connection.getAutoCommit();
			if (autoCommit) {
				connection.setAutoCommit(false);
			}
			try (Statement statement = connection.createStatement()) {
				statement.executeUpdate("delete from " + getPersistence().getPersistentName(getDefinition().getLocator()));
			}
			copyDataAggregated(getTemporaryLocator(), getDefinition().getLocator());
		} catch (Exception e) {
			try {
				connection.rollback();
			} catch (SQLException e2) {
				log.warn("Rollback failed: " + Errors.describe(e2));
			}
			log.warn("The table is left as it was. The former and the new rows are in table " + getPersistence().getPersistentName(getTemporaryLocator())
					+ " until the next load.");
			throw e instanceof ComponentRuntimeException c ? c : new ComponentRuntimeException(Errors.describe(e), e);
		} finally {
			if (autoCommit) {
				try {
					connection.setAutoCommit(true); // commits
				} catch (SQLException e) {
					throw new ComponentRuntimeException("The aggregated rows were not stored: " + Errors.describe(e), e);
				}
			}
		}
	}

	public void commit() throws ComponentRuntimeException {
		boolean needDropTable = hasBackupTable;
		try {
			switch (getMode()) {
			case FILL:
				break;
			case DELETE:
				break;
			case TEMPORARY:
				break;
			default:
				if (isAggregate()) {
					// copy back aggregated from temporary store
					getPersistence().commit(getTemporaryLocator());
					replaceByAggregated();
					needDropTable = true;
				}
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
			super.commit();
			StateManager.getInstance().flushLog(); // for the errors that are only logged: they reach the execution's state in batches
			IContext context = getDefinition().getConnection().getContext();
			if (hasBackupTable && (getPersistence().getFailure() != null || !getDefinition().isComplete() || (context != null && !context.isExecutable()))) {
				restoreBackup();
				log.info("Restored backup table. No changes done to original table.");
			} else {
				if (needDropTable)
					getPersistence().dropTable(getTemporaryLocator());
			}
		}
	}

	@Override
	protected void update() throws ComponentRuntimeException {
		getPersistence().insert(getTemporaryLocator(), getDefinition().getColumnDefinition());
	}

	protected void insert() throws ComponentRuntimeException {
		getPersistence().insert(getDefinition().getLocator(), getDefinition().getColumnDefinition());
	}

	protected void delete() throws ComponentRuntimeException {
		getPersistence().delete(getDefinition().getLocator(), getLogicalKeys(), false);
	}

}

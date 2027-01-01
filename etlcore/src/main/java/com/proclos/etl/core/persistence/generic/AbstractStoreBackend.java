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

package com.proclos.etl.core.persistence.generic;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.RelationalNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.IPersistence;
import com.proclos.etl.core.persistence.IStoreBackend;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public abstract class AbstractStoreBackend implements IStoreBackend {

	private IPersistence persistence;
	private PersistorDefinition definition;
	private long rowCountInitial = 0;
	private Modes mode;
	protected static final Logger log = LogManager.getLogger(AbstractStoreBackend.class);

	protected Row getLogicalKeys() {
		return (getDefinition().getKeys().size() == 0) ? getDefinition().getColumnDefinition() : getDefinition().getKeys();
	}

	protected boolean isAggregate() {
		return getDefinition().doAggregate();
	}

	protected abstract void insert() throws ComponentRuntimeException;

	protected abstract void delete() throws ComponentRuntimeException;

	protected abstract void update() throws ComponentRuntimeException;

	public void setMode(Modes mode) {
		this.mode = mode;
	}

	protected Row getExternalRow() throws ComponentRuntimeException {
		return getDefinition().getColumnDefinition();
	}

	public synchronized IPersistence getPersistence() throws ComponentRuntimeException {
		if (persistence == null) {
			persistence = PersistenceManager.getPersistence(getDefinition().getConnection());
			/*
			 * if(getDefinition().getChildrenMaps()!=null && !getDefinition().getChildrenMaps().isEmpty()) persistence.setChildrenMaps(getDefinition().getChildrenMaps());
			 */
			persistence.setPlainNames(getDefinition().isPlain());
			persistence.setBulkSize(getDefinition().getBulkSize());
			persistence.setLogging(getDefinition().isLogging());
		}
		return persistence;
	}

	public Modes getMode() {
		return mode;
	}

	protected IProcessor initProcessor(IProcessor processor) throws ComponentRuntimeException {
		return getDefinition().getConnection().initProcessor(processor, Facets.HIDDEN);
	}

	protected void checkDataCompatibility() throws ComponentRuntimeException {
		try {
			Row tableDefinition = initProcessor(getPersistence().getQueryResult(getDefinition().getLocator(),
					"select * from " + getPersistence().getPersistentName(getDefinition().getLocator()), 1)).current();
			Row dataDefinition = getExternalRow();
			List<IColumn> dataColumns = new ArrayList<IColumn>();
			dataColumns.addAll(dataDefinition.getColumns());
			log.debug("Adapting column types for persistence in table " + getDefinition().getLocator().getPersistentTable());
			for (IColumn c : dataColumns) {
				if (!tableDefinition.containsColumn(c.getName())) {
					String msg = "Data column '" + c.getName() + "' is not present in existing table '" + getDefinition().getLocator().getPersistentTable()
							+ "'.";
					if (getDefinition().isLogging())
						log.warn(msg);
					throw new ComponentRuntimeException(msg);
				} else {
					c.setValueType(tableDefinition.getColumn(c.getName()).getValueType());
					if (c instanceof RelationalNode && tableDefinition.getColumn(c.getName()) instanceof RelationalNode) {
						((RelationalNode) c).setScale(((RelationalNode) tableDefinition.getColumn(c.getName())).getScale());
					}
					log.debug("Column " + c.getName() + " exists, type is set to " + c.getValueType().getName());
				}
			}
			if (!getMode().equals(Modes.DELETE)) {
				for (IColumn c : tableDefinition.getColumns()) {
					if (!dataDefinition.containsColumn(c.getName())) {
						log.info("Existing column '" + c.getName() + "' in table '" + getDefinition().getLocator().getPersistentTable()
								+ "' is not present as data column. Null values will be written on insert instead.");
					}
				}
			}
		} catch (ComponentRuntimeException e) {
			log.debug("Table to check for compatibility not found / not yet created.");
		}
	}

	@Override
	public String getFailure() {
		return persistence != null ? persistence.getFailure() : null;
	}

	@Override
	public void write() throws ComponentRuntimeException {
		switch (getMode()) {
		case DELETE:
			delete();
			break;
		case FILL:
			insert();
			break;
		case TEMPORARY:
			insert();
			break;
		default: {
			if (isAggregate()) // use temporary table approach for aggregation
				update();
			else {
				// assume data is already aggregated and do a simple insert in original table
				insert();
			}
		}
		}
	}

	@Override
	public void commit() throws ComponentRuntimeException {
		getPersistence().commit(getDefinition().getLocator());
		if (getDefinition().isLogging())
			log.info("Number of rows in table " + persistence.getPersistentName(getDefinition().getLocator()) + " changed from " + rowCountInitial + " to "
					+ getCurrentRowCount());
		else if (log.isDebugEnabled()) // counting reads the whole table
			log.debug("Number of rows in datastore: " + getCurrentRowCount());
	}

	@Override
	public long getCurrentRowCount() {
		String tableName = "";
		try {
			tableName = getPersistence().getPersistentName(getDefinition().getLocator());
			PreparedStatement statement = getPersistence().getConnection().prepareStatement("select count(*) from " + tableName);
			ResultSet result = statement.executeQuery();
			result.next();
			long res = result.getLong(1);
			result.close();
			statement.close();
			if (!getPersistence().getConnection().getAutoCommit())
				getPersistence().getConnection().commit();
			return res;
		} catch (Exception e) {
			log.debug("Could not count rows of table " + tableName + ": " + e.getMessage());
			return 0;
		}
	}

	@Override
	public void close() throws ComponentRuntimeException {
		switch (getMode()) {
		case TEMPORARY: {
			if (!getDefinition().getConnection().checkDrop(false)) {
				// drop table only if whole database is not dropped at the end of use - performance optimization, see ticket 24605
				getPersistence().dropTable(getDefinition().getLocator());
			}
			getDefinition().getConnection().checkDrop(true);
			break;
		}
		default: {
			getDefinition().getConnection().keep(false);
			getDefinition().getConnection().close();
			break;
		}
		}
	}

	@Override
	public String getKey() {
		return getDefinition().getLocator().toString();
	}

	@Override
	public void setDefinition(PersistorDefinition definition) throws ComponentRuntimeException {
		this.definition = definition;
		setMode(definition.getMode()); // CSCHW: we use a local mode here, since we may change it internally
		if (definition.isLogging()) {
			rowCountInitial = getCurrentRowCount();
			log.debug("Initial number of rows in datastore: " + rowCountInitial);
		}
		setWriteable();
	}

	@Override
	public PersistorDefinition getDefinition() {
		return definition;
	}

	@Override
	public void setWriteable() throws ComponentRuntimeException {
		log.debug("Writing to table: " + getPersistence().getPersistentName(getDefinition().getLocator()));
		try {
			switch (getMode()) {
			case CREATE: { // create new backend table
				getPersistence().createTable(getDefinition().getLocator(), getExternalRow(), false);
				break;
			}
			case TEMPORARY: { // create new backend table
				// drop if not already in use
				getPersistence().dropTable(getDefinition().getLocator());
				// get it - create it new if drop succeeded
				getPersistence().getTable(getDefinition().getLocator(), getExternalRow());
				break;
			}
			case UPDATE: {// create backend table if needed and delete all data from existing table
				checkDataCompatibility();
				getPersistence().getTable(getDefinition().getLocator(), getExternalRow());
				getPersistence().clear(getDefinition().getLocator()); // not commit(): that ends the write, with the copy a fail-safe load keeps
				break;
			}
			case DELETE: {
				checkDataCompatibility();
				break;
			}
			default: { // ensure that there is a table
				checkDataCompatibility();
				getPersistence().getTable(getDefinition().getLocator(), getExternalRow());
			}
			}
			// check if we can change mode to FILL, which is faster, if no aggregation is specified.
			if (!isAggregate()) {
				Modes mode = getMode();
				if (mode.equals(Modes.CREATE) || mode.equals(Modes.ADD) || mode.equals(Modes.INSERT) || mode.equals(Modes.UPDATE)) {
					setMode(Modes.FILL);
				}
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public void populate(IProcessor processor) throws ComponentRuntimeException {
		getPersistence().populate(getDefinition().getLocator(), processor, false);
	}

}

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

package com.proclos.etl.components.load;

import java.util.ArrayList;
import java.util.Set;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.load.Load;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IRule;
import com.proclos.joc.JocCapability;
import com.proclos.etl.core.connection.TransferredDatabases;

import org.apache.logging.log4j.LogManager;

public abstract class AbstractOlapLoad extends Load {

	private static final Logger log = LogManager.getLogger(AbstractOlapLoad.class);

	public IOLAPConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IOLAPConnection))
			return (IOLAPConnection) connection;
		throw new ComponentRuntimeException("OLAP connection is needed for source " + getName() + ".");
	}

	/**
	 * Skips the load, with a warning, when its database is a copy transferred from another installation
	 * ({@link TransferredDatabases}): such a copy is read-only and refreshed from the installation that calculates it. The project
	 * runs unchanged everywhere; on the source the load writes as always.
	 */
	@Override
	public void execute() {
		if (isExecutable()) {
			String database = null;
			try {
				database = getDatabaseName();
			} catch (Exception e) {
				// no OLAP connection: the load reports that itself
			}
			if (TransferredDatabases.isTransferred(database)) {
				log.warn("Load " + getName() + " skipped: OLAP database " + database
						+ " is a copy transferred from another installation (read-only; it is refreshed from there)");
				return;
			}
		}
		super.execute();
	}

	protected String getDatabaseName() throws ComponentRuntimeException {
		return getConnection().getDatabase();
	}

	protected IDatabase getDatabase() throws ComponentRuntimeException {
		return getConnection().getDatabase(false, true);
	}

	protected IDatabase getDatabase(boolean throwExceptionIfNotExists) throws ComponentRuntimeException {
		return getConnection().getDatabase(false, throwExceptionIfNotExists);
	}

	protected void reactivateRules(ICube c, ArrayList<IRule> deactivatedRules) throws ComponentRuntimeException {
		if (deactivatedRules.size() != 0) {
			c.activateRules(deactivatedRules.toArray(new IRule[0]));
			log.info("Cube " + c.getName() + " rules activated again after loading: " + deactivatedRules.size());
		}
	}

	/** Deactivates the cube's active rules for a load; none where the backend has no rules ({@link JocCapability#RULES}). */
	protected ArrayList<IRule> deactivateRules(ICube c) throws ComponentRuntimeException {
		ArrayList<IRule> deactivatedRules = new ArrayList<IRule>();
		if (!c.supports(JocCapability.RULES)) {
			log.debug("Cube " + c.getName() + ": the OLAP backend has no rules; nothing to deactivate.");
			return deactivatedRules;
		}
		IRule[] rules = c.getRules();
		for (IRule r : rules) {
			if (r.isActive()) {
				deactivatedRules.add(r);
				// if (isOldRulesAPI)
				// c.updateRule(r.getIdentifier(), r.getDefinition(), false, r.getExternalIdentifier(),r.getComment());
				log.debug("Cube " + c.getName() + " rule " + r.getIdentifier() + " will be deactivated before load.");
			}
		}
		if (deactivatedRules.size() != 0) {
			c.deactivateRules(deactivatedRules.toArray(new IRule[0]));
			log.info("Cube " + c.getName() + " rules deactivated before loading: " + deactivatedRules.size());
		}

		return deactivatedRules;
	}

	public void init() throws InitializationException {
		try {
			super.init();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
		checkWritable();
	}

	/**
	 * Refuses the load while the project is initialized when its connection's driver can't write ({@link JocCapability#WRITE},
	 * an XMLA connection), instead of failing at the first write after the extract has run. Unknown capabilities refuse nothing.
	 */
	private void checkWritable() throws InitializationException {
		IConnection connection;
		try {
			connection = super.getConnection();
		} catch (ComponentRuntimeException e) {
			return; // no connection yet: the load reports that itself
		}
		if (connection instanceof IOLAPConnection olap) {
			Set<JocCapability> capabilities = olap.driverCapabilities();
			if (capabilities != null && !capabilities.contains(JocCapability.WRITE)) {
				throw new InitializationException("Load " + getName() + " cannot write to connection " + connection.getName()
						+ ": its OLAP backend is read-only.");
			}
		}
	}

}

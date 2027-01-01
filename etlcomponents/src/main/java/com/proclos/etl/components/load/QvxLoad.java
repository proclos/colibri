/*
 * Copyright (C) 2008-2016 Jedox AG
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

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.load.QvxConfigurator;
import com.proclos.etl.components.connection.QvxFileConnection;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.writer.QvxDefaultWriter;

public class QvxLoad extends Load {

	private static final Logger log = LogManager.getLogger(QvxLoad.class);

	private String tableName;

	public QvxLoad() {
		setConfigurator(new QvxConfigurator());
	}

	public QvxConfigurator getConfigurator() {
		return (QvxConfigurator) super.getConfigurator();
	}

	protected String getEncoding() throws ComponentRuntimeException {
		if (getConnection() != null) {
			return getConnection().getEncoding();
		}
		return null;
	}

	// get connection for writing.
	public QvxFileConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof QvxFileConnection)) {
			return (QvxFileConnection) connection;
		}
		throw new ComponentRuntimeException("QVX File connection is needed for load " + getName() + ".");
	}

	@Override
	public void executeLoad() {

		try {
			log.info("Starting QVX load " + getName());

			QvxDefaultWriter writer = getConnection().getWriter(false, 0);
			writer.setTableName(tableName);
			writer.write(getProcessor());
			log.info("Lines written to file " + getConnection().getDatabase() + ": " + writer.getLinesOut());
		} catch (Exception e) {
			getContext().fail(log, "Failed to write to file: " + Errors.describe(e), Errors.internal(e));
			log.debug("", e);
		}
		log.info("Finished load " + getName());

	}

	public void init() throws InitializationException {
		super.init();
		try {
			tableName = getConfigurator().getTableName();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

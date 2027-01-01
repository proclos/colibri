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

package com.proclos.etl.components.extract;

import com.proclos.etl.components.connection.SyslogConnection;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IStreamReadable;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

/**
 * 
 * @author Christian Schwarzinger License: GPLv2
 */

public class StreamExtract extends TableSource implements IExtract {

	private long timeout;
	private int columns;
	private int end;

	public StreamExtract() {
		setConfigurator(new TableSourceConfigurator());
	}

	public IStreamReadable getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IStreamReadable))
			return (IStreamReadable) connection;
		throw new ComponentRuntimeException("Streamable connection is needed for extract " + getName() + ".");
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = getConnection().getProcessor(getAliasMap(), size, timeout);
		if (processor.current().size() == 0 || getConnection() instanceof SyslogConnection) { // Syslog has its own columns, the message's follow
			for (int i = 1; i <= columns; i++) {
				processor.current().addColumn(new Column(getAliasMap().getAlias(i, "column" + Integer.toString(i))));
			}
		}
		processor.setLastRow(end);
		return initProcessor(processor, Facets.OUTPUT);
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return getAliasMap().getOutputDescription();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			columns = Integer.valueOf(getConfigurator().getParameter("columns", "1"));
			timeout = Long.valueOf(getConfigurator().getParameter("timeout", "0"));
			end = Integer.valueOf(getConfigurator().getParameter("end", "0"));
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

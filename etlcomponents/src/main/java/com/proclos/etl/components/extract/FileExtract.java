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

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.source.processor.IProcessor;

public class FileExtract extends SQLExtract {

	public IFileConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if (!(connection instanceof IFileConnection)) {
			throw new ComponentRuntimeException("File connection is needed for extract " + getName() + ".");
		} else {
			return (IFileConnection) connection;
		}

	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		try {
			IProcessor processor = super.getSourceProcessor(size);
			int end = Integer.parseInt(getParameter("end", "0"));
			if (end > 0) { // else the connection's own end stays
				processor.setLastRow(Math.min(processor.getLastRow(), end));
			}
			return processor;
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

}

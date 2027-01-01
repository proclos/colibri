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

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.load.LoadConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IStreamWritable;
import com.proclos.etl.core.load.Load;

import org.apache.logging.log4j.LogManager;

public class StreamLoad extends Load {

	private static final Logger log = LogManager.getLogger(StreamLoad.class);
	private int bufferSizeInKB = 0;

	public StreamLoad() {
		setConfigurator(new LoadConfigurator());
	}

	protected String getEncoding() throws ComponentRuntimeException {
		if (getConnection() != null) {
			return getConnection().getEncoding();
		}
		return null;
	}

	// get connection for writing.
	public IStreamWritable getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IStreamWritable)) {
			return (IStreamWritable) connection;
		}
		throw new ComponentRuntimeException("Stream writable connection is needed for load " + getName() + ".");
	}

	@Override
	public void executeLoad() {
		try {
			getConnection().getWriter(false, bufferSizeInKB).write(getProcessor());
		} catch (Exception e) {
			// pass the exception itself (not just getMessage()) so log4j records the full cause chain -
			// e.printStackTrace() alone only went to stdout/stderr, never into the actual log output.
			getContext().fail(log, "Failed to write to stream: " + e.getMessage(), e);
		}
	}

	public void init() throws InitializationException {
		super.init();
		try {

			bufferSizeInKB = 1024 * Integer.parseInt(getConfigurator().getParameter("bufferSizeInKB", "0"));
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

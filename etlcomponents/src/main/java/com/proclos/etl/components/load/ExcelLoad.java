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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.ss.usermodel.Workbook;

import com.proclos.etl.components.connection.ExcelConnection;
import com.proclos.etl.components.config.load.ExcelLoadConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public class ExcelLoad extends Load {

	String sheet; // the test sets it without a configuration
	private String area;
	private boolean autoSizeCells;
	private boolean addHeader;

	private static final Logger log = LogManager.getLogger(ExcelLoad.class);

	public ExcelLoad() {
		setConfigurator(new ExcelLoadConfigurator());
	}

	public ExcelLoadConfigurator getConfigurator() {
		return (ExcelLoadConfigurator) super.getConfigurator();
	}

	// get connection for writing.
	public ExcelConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof ExcelConnection)) {
			ExcelConnection c = (ExcelConnection) connection;
			return c;
		}
		throw new ComponentRuntimeException("Excel connection is needed for load " + getName() + ".");
	}

	@Override
	public void executeLoad() {
		try {
			IProcessor processor = addHeader ? initProcessor(new HeaderProcessor(getProcessor()), Facets.HIDDEN) : getProcessor();
			switch (getMode()) {
			case CREATE: {
				Workbook wb = ExcelOutput.create(getConnection().getDatabase());
				new ExcelWriter().exportProcessor(wb, sheet, area, processor, false, autoSizeCells);
				ExcelOutput.write(wb, getConnection());
				break;
			}
			case UPDATE: // fallthrough
			case INSERT: {
				try {
					Workbook wb = ExcelOutput.openOrCreate(getConnection());
					new ExcelWriter().exportProcessor(wb, sheet, area, processor, Modes.UPDATE.equals(getMode()), autoSizeCells);
					processor.close();
					ExcelOutput.write(wb, getConnection());
				} finally {
					getConnection().close();
				}
				break;
			}
			default: {
				getContext().fail(log, "Mode " + getMode() + " not supported.", null);
			}
			}
		} catch (Exception e) {
			getContext().fail(log, "Failed to load excel file: " + Errors.describe(e), e);
		}
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (!Modes.CREATE.equals(getMode()))
			getConnection().test();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			// TODO consider FILEMANGER (database)? Has to be same user only as creator of file... Special logic in ColibriFileManager needed, etc. no go for the moment
			if (!getConnection().isWriteable()) {
				throw new InitializationException(
						"Location " + getConnection().getLocation().getName() + " of connection " + getConnection().getName() + " is not writeable");
			}
			sheet = getConfigurator().getSheet();
			area = getConfigurator().getArea();
			if (area != null && !area.matches("\\$?[a-zA-Z]{1,}\\$?[0-9]{1,}:\\$?[a-zA-Z]{1,}\\$?[0-9]{1,}")) {
				throw new InitializationException("Area has invalid format: " + area);
			}
			autoSizeCells = getConfigurator().isAutoSizeCells();
			addHeader = getConfigurator().addHeader();
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

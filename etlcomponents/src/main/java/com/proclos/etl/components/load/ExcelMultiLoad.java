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

import java.util.Iterator;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.ss.usermodel.Workbook;

import com.proclos.etl.components.connection.ExcelConnection;
import com.proclos.etl.components.config.load.ExcelMultiLoadConfigurator;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

public class ExcelMultiLoad extends Component implements ILoad {

	private static final Logger log = LogManager.getLogger(ExcelMultiLoad.class);
	private IConnection connection;
	private boolean autoSizeCells;
	private boolean addHeader;

	private Map<String, ISource> sources;

	public ExcelMultiLoad() {
		setConfigurator(new ExcelMultiLoadConfigurator());
	}

	public ExcelMultiLoadConfigurator getConfigurator() {
		return (ExcelMultiLoadConfigurator) super.getConfigurator();
	}

	protected void executeLoad() {
		try {
			// enable this to silence warning: SAX Feature unsupported [log suppressed for 5 minutes] http://javax.xml.XMLConstants/property/accessExternalStylesheet
			// System.setProperty("javax.xml.transform.TransformerFactory","com.sun.org.apache.xalan.internal.xsltc.trax.TransformerFactoryImpl");
			Workbook wb = ExcelOutput.create(getConnection().getDatabase());
			Iterator<String> sheetNames = ExcelOutput.sheetNames(sources.keySet()).iterator();
			for (Map.Entry<String, ISource> source : sources.entrySet()) {
				String sheetName = sheetNames.next();
				if (!sheetName.equals(source.getKey())) {
					log.warn("The sheet for " + source.getKey() + " is named " + sheetName + ": Excel's sheet names are different, at most 31 characters, and without : \\ / ? * [ ]");
				}
				IProcessor rows = source.getValue().getProcessor();
				IProcessor processor = addHeader ? initProcessor(new HeaderProcessor(rows), Facets.HIDDEN) : rows;
				new ExcelWriter().exportProcessor(wb, sheetName, null, processor, false, autoSizeCells);
			}
			ExcelOutput.write(wb, getConnection());
		} catch (Exception e) {
			getContext().fail(log, "Failed to load excel file: " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public void execute() {
		if (isExecutable()) {
			ExecutionTimer.enter(getTimeAccount());
			try {
				getContext().registerLoad(this); // register as processable
				executeLoad();
			} finally {
				ExecutionTimer.exit();
			}
		}
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	@Override
	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	@Override
	// get connection for writing.
	public ExcelConnection getConnection() throws ComponentRuntimeException {
		if ((connection != null) && (connection instanceof ExcelConnection)) {
			ExcelConnection c = (ExcelConnection) connection;
			return c;
		}
		throw new ComponentRuntimeException("Excel connection is needed for load " + getName() + ".");
	}

	@Override
	public boolean hasConnection() {
		return false;
	}

	@Override
	public Modes getMode() {
		return Modes.CREATE;
	}


	public void test() throws ComponentRuntimeException {
		super.test();
		for (ISource s : sources.values()) {
			IProcessor processor = s.getProcessor(10);
			processor.run();
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			connection = getConfigurator().getConnection();
			if (connection != null) {
				ConnectionManager manager = new ConnectionManager();
				manager.add(connection);
				addManager(manager);
			}
			addManager(new SourceManager());
			sources = getConfigurator().getSources();
			for (String name : sources.keySet()) {
				getSourceManager().add(sources.get(name));
			}
			autoSizeCells = getConfigurator().isAutoSizeCells();
			addHeader = getConfigurator().addHeader();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

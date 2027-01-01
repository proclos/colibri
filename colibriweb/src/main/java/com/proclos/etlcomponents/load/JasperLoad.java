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

package com.proclos.etlcomponents.load;

import com.proclos.etl.core.util.Errors;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.components.connection.BinaryFileConnection;

import net.sf.jasperreports.engine.JRDataSource;
import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;

public class JasperLoad extends Component implements ILoad {

	private static final Logger log = LogManager.getLogger(JasperLoad.class);
	private String report;
	private Map<String, ISource> sources;
	private boolean firstSourceIsMain;
	private BinaryFileConnection connection;
	private Boolean cacheReport = false;

	public JasperLoad() {
		setConfigurator(new JasperLoadConfigurator());
	}

	public JasperLoadConfigurator getConfigurator() {
		return (JasperLoadConfigurator) super.getConfigurator();
	}

	private List<Map<String, ?>> getValues(IProcessor processor) throws ComponentRuntimeException {
		List<Map<String, ?>> result = new ArrayList<>();
		Row row = processor.next();
		while (row != null) {
			Map<String, Object> values = new HashMap<>();
			for (IColumn c : row.getColumns()) {
				values.put(c.getName(), c.getValue());
			}
			result.add(values);
			row = processor.next();
		}
		return result;
	}

	/** The namespace of the templates of JasperReports 6 and before, which version 7 can't read; the ones of 7 have none. */
	private static final String OLD_FORMAT = "http://jasperreports.sourceforge.net/jasperreports";

	static JasperReport compileReport(String template) throws JRException {
		if (template.contains(OLD_FORMAT)) {
			throw new JRException("The report template has the format of JasperReports 6 or before; open it in Jaspersoft Studio 7 and save it in the current format");
		}
		return JasperCompileManager.compileReport(new ByteArrayInputStream(template.getBytes(StandardCharsets.UTF_8)));
	}

	// static synchronized may be forces to globally synchronize report generation
	protected void createReport(JasperReport jreport, Map<String, Object> params, JRDataSource datasource, BinaryFileConnection connection) throws Exception {
		JasperPrint jprint = JasperFillManager.fillReport(jreport, params, datasource);
		try (OutputStream out = connection.getLocation().getOutputStream(connection.getDatabase(), connection.getSSLMode(), connection.getUser(),
				connection.getPassword())) {
			JasperExportManager.exportReportToPdfStream(jprint, out);
		}
	}

	protected void executeLoad() {
		Map<String, Object> params = new HashMap<>();
		try {
			checkCreate();
			JasperReport jreport = null;
			if (Boolean.TRUE.equals(cacheReport)) {
				String key = "JasperReport_" + getLocator().toString();
				jreport = (JasperReport) getContext().getState().getObjectCache().get(key);
				if (jreport == null) {
					Element rawXML = getContext().getConfigManager().get(this.getLocator());
					ConfigResolver resolver = new ConfigResolver();
					resolver.resolve(rawXML.getChildText("report"), getContext().getVariables());
					if (!resolver.getVariables().isEmpty()) {
						log.warn("Cannot cache report. Variables are in use: " + StringUtils.join(resolver.getVariables(), ", "));
						cacheReport = false;
					} else {
						jreport = compileReport(report);
						getContext().getState().getObjectCache().put(key, jreport);
					}
				}
			}
			if (jreport == null) { // not cached
				jreport = compileReport(report);
			}
			Iterator<String> sourceKeyIterator = sources.keySet().iterator();
			JRDataSource datasource = new JREmptyDataSource();
			if (firstSourceIsMain) {
				datasource = new JRMapCollectionDataSource(getValues(initProcessor(sources.get(sourceKeyIterator.next()).getProcessor(), Facets.INPUT)));
			}
			while (sourceKeyIterator.hasNext()) {
				String key = sourceKeyIterator.next();
				ISource s = sources.get(key);
				params.put(key, getValues(initProcessor(s.getProcessor(), Facets.INPUT)));
			}
			Locale locale = getConfigurator().getLocale();
			params.put(JRParameter.REPORT_LOCALE, locale);
			createReport(jreport, params, datasource, getConnection());
		} catch (Exception e) {
			getContext().fail(log, "Failed to execute Jasper load " + getName() + ": " + e.getMessage(), e);
		} finally {
			params.clear();
			report = null;
			sources.clear();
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
	public BinaryFileConnection getConnection() throws ComponentRuntimeException {
		return connection;
	}

	@Override
	public boolean hasConnection() {
		return false;
	}

	@Override
	public Modes getMode() {
		return Modes.CREATE;
	}

	protected void checkCreate() throws ComponentRuntimeException {
		if (FileLocation.FILESYSTEM.toString().equals(getConnection().getLocation().getName())) {
			String filePath = getConnection().getDatabase();
			File file = new File(filePath);
			if (file.exists()) {
				if (!file.canWrite()) {
					throw new ComponentRuntimeException("File path is present but not writable: " + filePath);
				}
			}
			if (!file.isDirectory())
				file = file.getParentFile();
			if (file != null && !file.exists()) {
				if (!file.mkdirs()) {
					try {
						Files.createDirectories(file.toPath());
					} catch (IOException e) {
						throw new ComponentRuntimeException("File Path is not present and cannot be created: " + filePath + " - " + Errors.describe(e), e);
					}
				}
			}
		}
	}

	protected boolean testFile() throws ComponentRuntimeException {
		if (FileLocation.FILESYSTEM.toString().equals(getConnection().getLocation().getName())) {
			checkCreate();
			String filePath = getConnection().getDatabase();
			String tempFilePath = filePath + ".temp";
			try {
				File file = new File(tempFilePath);
				file.createNewFile();
				file.delete();
				return true;
			} catch (Exception e) {
				return false;
			}
		}
		return true; // TODO
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (!testFile()) {
			throw new ComponentRuntimeException("File can not be created at path: " + getConnection().getDatabase());
		}
		for (IProcessor p : getSourceManager().getProcessors(10)) {
			p.run();
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			IConnection conn = getConfigurator().getConnection();
			if (conn instanceof BinaryFileConnection) {
				connection = (BinaryFileConnection) conn;
				ConnectionManager manager = new ConnectionManager();
				manager.add(connection);
				addManager(manager);
			} else
				throw new InitializationException("Connection must be of type BinaryFile");
			report = getConfigurator().getReport();
			addManager(new SourceManager());
			sources = getConfigurator().getSources();
			for (String name : sources.keySet()) {
				getSourceManager().add(sources.get(name));
			}
			firstSourceIsMain = getConfigurator().firstSourceIsMain();
			cacheReport = getConfigurator().cacheReport();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

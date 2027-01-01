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

package com.proclos.etl.components.transform;

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rosuda.JRI.REXP;
import org.rosuda.JRI.Rengine;

import com.proclos.etl.components.config.transform.RConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.PersistenceUtil;
import com.proclos.etl.core.writer.CSVWriter;

import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvReader.CsvReaderBuilder;
import de.siegmar.fastcsv.reader.CsvRecord;
import de.siegmar.fastcsv.reader.CsvRecordHandler;

public class RTransform extends TableSource implements ITransform {

	private static final Logger log = LogManager.getLogger(RTransform.class);

	private String script;
	private String dataset;
	private boolean logRCalls = false;
	private boolean useMemoryBuffer;

	private class RProcessor extends Processor {

		private Row row = new Row();
		private CsvReader<CsvRecord> reader;
		private Iterator<CsvRecord> readerIterator;
		private REngineManager rEngineManager;
		private File bufferfile;

		public RProcessor() {
		}

		private void initReader() throws ComponentRuntimeException {
			Reader data = null;
			if (useMemoryBuffer) {
				String result = getConsoleResult();
				data = new StringReader(result);
			} else {
				try {
					data = new FileReader(bufferfile.getAbsolutePath());
				} catch (IOException e) {
					throw new ComponentRuntimeException(e);
				}
			}
			CsvRecordHandler handler = CsvRecordHandler.builder().maxFields(16_384).maxFieldSize(16_777_216).build();
			CsvReaderBuilder builder = CsvReader.builder().fieldSeparator(',').quoteCharacter('"').allowExtraFields(true).allowMissingFields(true);
			reader = builder.build(handler, data);
			readerIterator = reader.iterator();
			row = readerIterator.hasNext() ? PersistenceUtil.getColumnDefinition(readerIterator.next().getFields().toArray(new String[0])) : null;
		}

		private boolean isPrintable(String dataset) throws ComponentRuntimeException {
			REXP x = evalR("is.data.frame(" + dataset + ")");
			if (x.asBool().isTRUE())
				return true;
			x = evalR("mode(" + dataset + ")");
			if (x.asString().equals("numeric") || x.asString().equals("character") || (x.asString().equals("logical")))
				return true;
			return false;
		}

		private String getConsoleResult() {
			return rEngineManager.getConsole().getWriter().toString().trim().replace("\n", "; ");
		}

		private REXP evalR(String s) throws ComponentRuntimeException {
			if (logRCalls)
				log.info(s);
			REXP rexp = rEngineManager.getRengine().eval(s);
			if (rEngineManager.getConsole().hasError() || rexp == null) {
				log.debug("R-Script Row: " + s);
				throw new ComponentRuntimeException("R-Script in transform " + getName() + " raised message: " + getConsoleResult());
			}
			return rexp;
		}

		private CSVWriter getWriter(String filename, boolean append) throws ComponentRuntimeException {
			CSVWriter writer = null;
			try {
				writer = new CSVWriter(new OutputStreamWriter(new FileOutputStream(filename, append), "UTF8"));
				writer.setDelimiter(',');
				writer.setHeader(true);
				writer.setQuote("\"");
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to open file " + filename + " for writing: " + Errors.describe(e), e);
			}
			return writer;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			if (reader == null)
				return false;
			List<String> line = readerIterator.next().getFields();
			if (line == null) {
				reader.close();
				return false;
			}
			if (line.size() > 0) {
				for (int i = 0; i < Math.min(row.size(), line.size()); i++) {
					String value = line.get(i);
					row.getColumn(i).setValue(value);
				}
				for (int i = Math.min(row.size(), line.size()); i < row.size(); i++)
					row.getColumn(i).setValue(null);
			}
			return true;
		}

		@Override
		protected Row getRow() {
			return row;
		}

		protected void cleanUp(Collection<File> files) {
			for (File file : files) {
				file.delete();
			}
			// remove all objects from R. Console has to be reset before in order to clear isError
			rEngineManager.getConsole().reset();
			try {
				evalR("rm(list = ls())");
			} catch (ComponentRuntimeException e) {
				log.error("Error on removing R objects: " + Errors.describe(e));
			} finally {
				rEngineManager.getRengine().end();
				rEngineManager.getConsole().reset();
				// Release lock on the Rengine
				REngineManager.releaseInstance();
			}
		}

		/**
		 * KNOWN LIMITATION (stop/interrupt contract): {@code evalR("source(...))} below runs the user-supplied R
		 * script synchronously via native JRI/Rengine, with no timeout and no {@code isExecutable()} check. Native
		 * calls are not interruptible by {@code Thread.interrupt()}, so a stop/forceStop request against the owning
		 * execution has no effect while the R script is running - a hanging or long-running script cannot be
		 * stopped at all, only waited out.
		 */
		@Override
		protected void init() throws ComponentRuntimeException {
			if (script.isEmpty())
				throw new ComponentRuntimeException("The script is empty.");
			Map<ISource, File> tempFiles = new HashMap<ISource, File>();
			// Persisting sources to temporary files and read as table in R
			for (ISource s : getSourceManager().getAll()) {
				String filename;
				try {
					filename = Settings.getInstance().getTempDir() + "r" + s.getLocator().toString().replace(".", "_") + s.getContextName() + "_"
							+ Thread.currentThread().hashCode() + "_" + System.currentTimeMillis() + ".csv";
					log.info("RTEMPFILE: " + filename);
				} catch (Exception e) {
					throw new ComponentRuntimeException(Errors.describe(e), e);
				}
				File file = new File(filename);
				CSVWriter writer = getWriter(filename, false);
				writer.write(initProcessor(s.getProcessor(), Facets.INPUT));
				tempFiles.put(s, file);
			}
			// source R script as file to allow one shot execution
			String rScriptFilename;
			File rScriptFile;
			try {
				String filename = Settings.getInstance().getTempDir() + "rscript_" + Thread.currentThread().hashCode() + "_" + System.currentTimeMillis()
						+ ".R";
				rScriptFile = new File(filename);
				FileUtils.writeStringToFile(rScriptFile, script, StandardCharsets.UTF_8);
				rScriptFilename = rScriptFile.getCanonicalPath().replace("\\", "\\\\");
				log.info("RSCRIPTFILE: " + filename);
			} catch (Exception e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
			try {
				rEngineManager = REngineManager.getInstance();
				// reading temporary files as table in R
				for (ISource s : getSourceManager().getAll()) {
					File tempFile = tempFiles.get(s);
					evalR(s.getName() + " <- read.table(file=\"" + tempFile.getAbsolutePath().replaceAll("\\\\", "/") + "\", header=TRUE, sep = \",\")");
				}
				log.info("Starting R-Script of transform " + getName());
				evalR("source(\"" + rScriptFilename + "\")");
				log.info("Finished R-Script");
				// Writing resulting data frame in R to temporary file
				if (!rEngineManager.getConsole().hasError()) {
					if (!isPrintable(dataset))
						throw new ComponentRuntimeException(
								dataset + " is not a valid R object for output. Only data frames and vectors can be used as return objects.");
					evalR("write.table(" + dataset + ", stdout(), row.names=FALSE, col.names=TRUE, sep = \",\")");
					if (useMemoryBuffer) {
						rEngineManager.getConsole().setOutputEnabled(true);
						evalR("write.table(" + dataset + ", stdout(), row.names=FALSE, col.names=TRUE, sep = \",\")");
					} else {
						bufferfile = new File(Settings.getInstance().getTempDir() + "r" + getLocator().toString().replace(".", "_") + getContextName()
								+ System.currentTimeMillis() + ".csv");
						evalR("write.table(" + dataset + ", \"" + bufferfile.getAbsolutePath().replaceAll("\\\\", "/")
								+ "\", row.names=FALSE, col.names=TRUE, sep = \",\")");
					}
					initReader();
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			} finally {
				List<File> files = new ArrayList<>(tempFiles.values());
				files.add(rScriptFile);
				cleanUp(files);
			}
		}

		@Override
		protected void cleanUp() {
			if (reader != null) {
				try {
					reader.close();
				} catch (IOException e) {
					// read to the end or given up: nothing is lost
				}
				reader = null;
			}
			if (!useMemoryBuffer && bufferfile != null)
				bufferfile.delete();
			bufferfile = null;
		}
	}

	public RTransform() {
		setConfigurator(new RConfigurator());
		notifyRetrieval = false;
	}

	public RConfigurator getConfigurator() {
		return (RConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public void invalidate() {
		super.invalidate();
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new RProcessor(), Facets.OUTPUT);
		processor.setLastRow(size);
		return processor;
	}

	private boolean isWindows() {
		String os = System.getProperty("os.name");
		if (os != null && os.startsWith("Windows"))
			return true;
		return false;
	}

	// perfrom checks for R and rJava installation
	private void checkRInstallation() throws Exception {
		String rHome = System.getenv("R_HOME");
		if (rHome == null)
			throw new ConfigurationException(
					"Installation of R is necessary for usage of transform " + getName() + ". (Environment variable R_HOME not found.)");
		String rPath;
		try {
			rPath = new File(rHome).getCanonicalPath();
		} catch (IOException e) {
			throw new ConfigurationException("Invalid path " + rHome + " in environment variable R_HOME: " + Errors.describe(e), e);
		}
		if (rPath == null)
			throw new ConfigurationException("Invalid path " + rHome + " in environment variable R_HOME");
		if (!FileUtil.fileExists(rPath))
			throw new ConfigurationException("The environment variable R_HOME=" + rPath + " does not point to a directory.");

		String model = System.getProperty("sun.arch.data.model");
		if (model == null) {
			log.info("Could not check R installation. sun.arch.data.model is null");
		} else if (isWindows()) {
			String jriPath = FileUtil.convertPath(rPath + "/library/rJava/jri/" + (model.equals("32") ? "i386" : "x64"));
			if (!FileUtil.fileExists(FileUtil.convertPath(jriPath + "/jri.dll")))
				throw new ConfigurationException("The " + model + "-bit rJava package is not installed correctly. Missing file jri.dll in " + jriPath);
			if (System.getProperty("java.library.path").indexOf(jriPath) == -1)
				throw new ConfigurationException("The java.library.path does not include the path to the rJava package: " + jriPath);
			String pathToR = jriPath.replace(FileUtil.convertPath("library/rJava/jri"), "bin");

			if (!FileUtil.fileExistsInSystemPath(pathToR))
				throw new ConfigurationException("The environment variable PATH does to include the path to R: " + pathToR);
		}
		// Set the property so that rJava does not make a System.exit(1)
		// System.setProperty("jri.ignore.ule", "yes");

		// Explicitly try to load library jri.dll in order to catch Link error
		try {
			System.loadLibrary("jri");
		} catch (UnsatisfiedLinkError e) {
			throw new ConfigurationException("Error in loading JRI library: " + Errors.describe(e), e);
		}
		// jriLoaded is false is rJava did not find jri library
		if (!Rengine.jriLoaded)
			throw new ConfigurationException("JRI Engine is not loaded.");
		log.debug("Rengine version: " + Rengine.getVersion() + " - RNI version: " + Rengine.rniGetVersion());
		if (!Rengine.versionCheck())
			throw new ConfigurationException("R-Version mismatch - Java files don't match library version.");
	}

	public void init() throws InitializationException {
		super.init();
		try {
			addManager(new SourceManager());
			getSourceManager().addAll(getConfigurator().getSources());
			script = getConfigurator().getScript();
			dataset = getConfigurator().getDataset();
			useMemoryBuffer = getConfigurator().useMemoryBuffer();

			checkRInstallation();
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

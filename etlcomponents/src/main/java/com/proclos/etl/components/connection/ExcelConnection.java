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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Properties;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.Decryptor;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbookFactory;

import com.proclos.etl.components.extract.ExcelSheetParser;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IFileLocationHolder;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.PersistenceUtil;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class ExcelConnection extends Connection implements IFileLocationHolder {

	protected SSLModes sslMode = null;
	protected SSLModes outputSslMode = null;
	protected IFileLocation location = null;
	protected FileLocation fileLocation;

	public enum MetadataSelectors {
		worksheet
	}

	protected class ExcelMetaDataProcessor extends Processor {

		private Row row;
		int index = 0;
		private ArrayList<String> sheetNames = new ArrayList<String>();

		public ExcelMetaDataProcessor(int size) {
			this.setLastRow(size);
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			String[] columnsNames = new String[] { "SheetName" };
			row = PersistenceUtil.getColumnDefinition(columnsNames);
			Object connObj = open();
			if (connObj instanceof org.apache.poi.ss.usermodel.Workbook) {
				workbook = (Workbook) open();
				String sheetName = null;
				int i = 0;
				try {
					sheetName = workbook.getSheetName(i);
				} catch (Exception e) {
					// no sheet: no default sheet name
				}
				while (sheetName != null) {
					sheetNames.add(sheetName);
					i++;
					try {
						sheetName = workbook.getSheetName(i);
					} catch (Exception e) {
						sheetName = null;
					}
				}
			} else {
				ExcelSheetParser parser = new ExcelSheetParser((OPCPackage) open(), null, null);
				sheetNames = parser.getWorkSheets();
			}

		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			if (sheetNames.size() >= (index + 1)) {
				row.getColumn(0).setValue(sheetNames.get(index));
				index++;
				return true;
			} else { // finished ... do some cleanup
				index = 0;
				return false;
			}
		}

		@Override
		protected Row getRow() {
			return row;
		}

		@Override
		protected void cleanUp() {
			index = 0;
			row = null;
			sheetNames.clear();
		}

	}

	private Workbook workbook = null;
	private POIFSFileSystem fs = null;
	private static final Logger log = LogManager.getLogger(ExcelConnection.class);
	protected OPCPackage pkg = null;

	@Override
	public String getDatabase() {
		String database = super.getDatabase();
		return location.convertFilename(sslMode, database);
	}

	@Override
	public Object open() throws ComponentRuntimeException {
		if (workbook == null) {
			try {
				// Creating Workbook would be faster via File than via InputStrem, but not possible with ssl-trust
				try {
					if (FileLocation.FILESYSTEM.toString().equals(getLocation().getName())) {
						pkg = OPCPackage.open(new File(getDatabase()));
						workbook = XSSFWorkbookFactory.createWorkbook(pkg);
					}
				} catch (Exception e) {
					log.debug("Excel file not opened from the file system, trying its location: " + Errors.describe(e));
				}
				if (workbook == null) {
					try (InputStream inp = location.getInputStream(getDatabase(), sslMode, getUser(), getPassword())) {
						String password = getParameter("password", "");
						if (!password.isEmpty() && StringUtils.isEmpty(getUser())) { // password affects file, not location. TODO separate this better
							POIFSFileSystem fs = new POIFSFileSystem(inp);
							EncryptionInfo info = new EncryptionInfo(fs);
							Decryptor d = Decryptor.getInstance(info);
							if (!d.verifyPassword(password)) {
								throw new ComponentRuntimeException("password is incorrect.");
							}
							try (InputStream inp1 = d.getDataStream(fs)) {
								pkg = OPCPackage.open(inp1);
							}
						} else {
							pkg = OPCPackage.open(inp);
						}
						workbook = XSSFWorkbookFactory.createWorkbook(pkg);
					} catch (Exception e1) {
						String password = getParameter("password", "");
						if (!password.isEmpty()) {
							org.apache.poi.hssf.record.crypto.Biff8EncryptionKey.setCurrentUserPassword(password);
						}
						try {
							if (FileLocation.FILESYSTEM.toString().equals(getLocation().getName())) {
								fs = new POIFSFileSystem(new File(getDatabase()));
								workbook = WorkbookFactory.create(fs);
							}
						} catch (Exception e2) {
							log.debug("Excel 97 file not opened from the file system, trying its location: " + Errors.describe(e2));
						}
						if (workbook == null) {
							try (InputStream inp = location.getInputStream(getDatabase(), sslMode, getUser(), getPassword())) {
								fs = new POIFSFileSystem(inp);
								workbook = WorkbookFactory.create(fs);
							}
						}
					}
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to open workbook: " + Errors.describe(e), e);
			}
		}
		return workbook;
	}

	@Override
	public void close() {
		if (pkg != null) {
			pkg.revert(); // xlsxPackage.close() might also save the xlsx-file
			pkg = null;
		}

		if (fs != null) {
			try {
				fs.close();
			} catch (IOException e) {
				log.debug("Workbook of connection " + getName() + " not closed: " + Errors.describe(e));
			}
			fs = null;
		}
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
		workbook = null;
		org.apache.poi.hssf.record.crypto.Biff8EncryptionKey.setCurrentUserPassword(null);
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");

		MetadataSelectors sel;
		try {
			sel = MetadataSelectors.valueOf(selector);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Property 'selector' must be one of: " + getMetadataSelectorValues(), e);
		}
		switch (sel) {
		case worksheet:
			return getWorksheets();
		default:
			return null;
		}
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		ArrayList<MetadataCriteria> criterias = new ArrayList<MetadataCriteria>();
		for (MetadataSelectors s : MetadataSelectors.values()) {
			MetadataCriteria c = new MetadataCriteria(s.toString());
			criterias.add(c);
		}
		return criterias.toArray(new MetadataCriteria[criterias.size()]);
	}

	protected IProcessor getWorksheets() throws ComponentRuntimeException {
		log.info("getting worksheets from connection: " + getName());
		try {
			ExcelMetaDataProcessor processor = new ExcelMetaDataProcessor(0);
			return initProcessor(processor, Facets.OUTPUT);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get worksheet for connection " + getName() + ": " + Errors.describe(e), e);
		}
	}

	/** The mode for writing the workbook, see {@link #outputSslMode(String)}. */
	public SSLModes getOutputSslMode() {
		return outputSslMode;
	}

	/**
	 * As configured; without a setting trust, not off as for reading: with SFTP, off checks the server's host key, and the exports set up
	 * without the option would fail.
	 */
	static SSLModes outputSslMode(String configured) {
		return StringUtils.isEmpty(configured) ? SSLModes.trust : SSLModes.valueOf(configured);
	}

	/** Whether the workbook is there; a location that can't be asked is an error. */
	public boolean exists() throws ComponentRuntimeException {
		return getLocation().exists(getDatabase(), getOutputSslMode(), getUser(), getPassword());
	}

	public boolean isWriteable() {
		return location.isWriteable();
	}

	@Override
	public IFileLocation getLocation() {
		return location;
	}

	@Override
	public void init() throws InitializationException {
		try {
			super.init();
			fileLocation = FileLocation.valueOf(getParameter("location", FileLocation.FILESYSTEM.toString()).toUpperCase());
			location = FileLocationManager.getHandler(fileLocation, getExecutionUserName());
			sslMode = SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.off.toString()));
			outputSslMode = outputSslMode(getParameter("ssl", ""));
		} catch (ConfigurationException e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

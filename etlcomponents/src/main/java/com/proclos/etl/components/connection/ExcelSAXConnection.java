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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.FileInputStream;
import java.io.InputStream;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.Decryptor;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;

public class ExcelSAXConnection extends ExcelConnection {

	private boolean memoryOptimised = true;
	private static final Logger log = LogManager.getLogger(ExcelSAXConnection.class);

	@Override
	public Object open() throws ComponentRuntimeException {
		if (!isMemoryOptimised()) {
			return super.open();
		}
		try {
			if (pkg == null) {
				try {
					if (FileLocation.FILESYSTEM.toString().equals(getLocation().getName())) {
						pkg = OPCPackage.open(new FileInputStream(getDatabase()));
					}
				} catch (Exception e) {
					log.debug("Excel file not opened from the file system, trying its location: " + Errors.describe(e));
				}
				if (pkg == null) {
					try (InputStream inp = location.getInputStream(getDatabase(), sslMode, getUser(), getPassword())) {
						String password = getPassword();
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
					}
				}
			}
			return pkg;
		} catch (Exception e) {
			// Try to open it with the super class
			if (getPassword().isEmpty()) {
				log.info("The fallback variant in ExcelFile connection which also supports XLS files is deprecated.");
			}
			log.debug("Try to open as xls-file with option MemoryOptimised=false. Error" + e.getMessage());
			memoryOptimised = false;
			return open();
		}
	}

	public boolean isMemoryOptimised() {
		return memoryOptimised;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			memoryOptimised = getParameter("memoryOptimised", "true").equalsIgnoreCase("true");
		} catch (ConfigurationException e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

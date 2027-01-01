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

package com.proclos.etlcomponents.connection;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;

import com.proclos.etl.components.connection.JsonFileConnection;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;

public class PHPObjectConnection extends JsonFileConnection {

	private String jsonCache = null;

	public InputStream open() throws ComponentRuntimeException {
		Path p = null;
		try {
			if (jsonCache == null) {
				InputStream is = super.open(); // inputstream to SAP object export
				String executable = getParameter("executable", "/usr/bin/php");
				String objectString = IOUtils.toString(is, getFileEncoding());
				String clean = StringUtils.normalizeSpace(objectString);
				p = Files.createTempFile(getDatabase(), "php");
				ProcessBuilder pb = new ProcessBuilder(executable, p.toAbsolutePath().toString());
				PrintWriter w = new PrintWriter(p.toFile());
				w.println("<?php");
				w.println("$dump = \"" + clean + "\";");
				w.println("eval('$var = ' . $dump . ';'); ");
				w.println("echo json_encode($var);");
				w.println("?>");
				w.flush();
				w.close();
				Process process = pb.start();
				jsonCache = IOUtils.toString(process.getInputStream(), getFileEncoding());
			}
			return IOUtils.toInputStream(jsonCache, getFileEncoding());
		} catch (IOException | ConfigurationException ex) {
			throw new ComponentRuntimeException(ex);
		} finally {
			if (p != null) {
				p.toFile().delete();
			}
		}
	}

	public void close() {
		super.close();
		jsonCache = null;
	}

}

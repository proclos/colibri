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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IFileLocationHolder;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * The content of a file that a load appends to. The file is written anew with the former content first, so a copy of
 * it is kept until that has succeeded; otherwise it is put back.
 */
final class FormerContent implements AutoCloseable {

	private static final Logger log = LogManager.getLogger(FormerContent.class);

	private final IFileLocationHolder holder;
	private final String database;
	private final SSLModes sslMode;
	private final String user;
	private final String password;
	private final File copy;
	private boolean keepCopy;

	FormerContent(IFileLocationHolder holder, String database, SSLModes sslMode, String user, String password) throws IOException, ComponentRuntimeException, ConfigurationException {
		this.holder = holder;
		this.database = database;
		this.sslMode = sslMode;
		this.user = user;
		this.password = password;
		this.copy = File.createTempFile("append", null, new File(Settings.getInstance().getTempDir()));
		try (InputStream is = holder.getLocation().getInputStream(database, sslMode, user, password)) {
			Files.copy(is, copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException | ComponentRuntimeException e) {
			close();
			throw e;
		}
	}

	String getFilename() {
		return copy.getPath();
	}

	void restore() {
		try (OutputStream os = holder.getLocation().getOutputStream(database, sslMode, user, password)) {
			Files.copy(copy.toPath(), os);
		} catch (Exception e) {
			keepCopy = true;
			log.error("The former content of " + database + " could not be restored, it is in " + copy + ": " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public void close() {
		if (!keepCopy) {
			copy.delete();
		}
	}
}

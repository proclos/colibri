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

package com.proclos.etl.core.connection;

import java.io.InputStream;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public interface IJsonConnection extends IConnection, IFileLocationHolder {

	public String getFileEncoding();

	public boolean isWriteable();

	/** Whether the file is there; a location that can't be asked (no connection, wrong login) is an error. */
	public boolean exists() throws ComponentRuntimeException;

	public SSLModes getSslMode();

	public String getUser();

	public String getPassword();

	public InputStream open() throws ComponentRuntimeException;

}

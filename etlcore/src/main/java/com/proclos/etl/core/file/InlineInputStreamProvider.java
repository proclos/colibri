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

package com.proclos.etl.core.file;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.commons.io.IOUtils;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class InlineInputStreamProvider implements IInputStreamProvider {

	private String input;

	public InlineInputStreamProvider(String input) {
		this.input = input;
	}

	@Override
	public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		return IOUtils.toInputStream(input, StandardCharsets.UTF_8);
	}

}

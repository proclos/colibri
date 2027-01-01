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

package com.proclos.etl.components.function;

import java.security.MessageDigest;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

public class Hash extends Function {

	static final String HEXES = "0123456789ABCDEF";

	private String getHex(byte[] raw) {
		if (raw == null) {
			return null;
		}
		final StringBuilder hex = new StringBuilder(2 * raw.length);
		for (final byte b : raw) {
			hex.append(HEXES.charAt((b & 0xF0) >> 4)).append(HEXES.charAt((b & 0x0F)));
		}
		return hex.toString();
	}

	@Override
	protected Object transform(Row inputs) throws FunctionException {
		StringBuffer buffer = new StringBuffer();
		for (IColumn c : inputs.getColumns()) {
			buffer.append(c.getValueAsString() + "|");
		}
		try {
			MessageDigest digest = java.security.MessageDigest.getInstance("MD5");
			digest.update(buffer.toString().getBytes());
			byte[] hash = digest.digest();
			return getHex(hash);
		} catch (Exception e) {
			throw new FunctionException(e);
		}
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, true);
	}

}

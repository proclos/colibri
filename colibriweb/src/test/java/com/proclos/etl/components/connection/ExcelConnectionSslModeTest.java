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

package com.proclos.etl.components.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.SSLUtil.SSLModes;

class ExcelConnectionSslModeTest {

	/** Exports to SFTP without the option have never checked the host key: they must go on working. */
	@Test
	void writingTakesTheSettingAndTrustsWithoutOne() {
		assertEquals(SSLModes.trust, ExcelConnection.outputSslMode(""));
		assertEquals(SSLModes.verify, ExcelConnection.outputSslMode("verify"));
		assertEquals(SSLModes.off, ExcelConnection.outputSslMode("off"));
	}
}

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

package com.proclos.etlcomponents.job;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The address of the other installation from the options host and port. */
class RemoteHandlerTest {

	@Test
	void hostAndPort() {
		assertEquals("https://bi.example.com", RemoteHandler.sanitizeBaseUrl("bi.example.com", null));
		assertEquals("https://bi.example.com:8443", RemoteHandler.sanitizeBaseUrl(" https://bi.example.com/ ", "8443"));
		assertEquals("http://localhost:8000", RemoteHandler.sanitizeBaseUrl("http://localhost", ":8000"));
		assertEquals("http://localhost:8000", RemoteHandler.sanitizeBaseUrl("http://localhost:8000", ""));
	}
}

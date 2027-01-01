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

package com.proclos.colibriweb.rest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;

/** A configuration mistake is answered as the caller's; a bug or a failure while running stays a server error. */
class ApiErrorMapperConfigurationTest {

	@Test
	void aConfigurationMistakeIsTheCallers() {
		assertTrue(ApiErrorMapper.isConfiguration(new ConfigurationException("Connection x does not exist")));
		assertTrue(ApiErrorMapper.isConfiguration(new ExecutionException(new CreationException("Unknown type"))));
	}

	@Test
	void aBugOrAFailureStaysTheServers() {
		assertFalse(ApiErrorMapper.isConfiguration(new ConfigurationException("Not initialized", new NullPointerException())));
		assertFalse(ApiErrorMapper.isConfiguration(new ComponentRuntimeException("Server not reachable")));
		assertFalse(ApiErrorMapper.isConfiguration(new IllegalStateException("x")));
	}
}

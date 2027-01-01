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

package com.proclos.joc.palo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.joc.IConnectionConfiguration;
import com.proclos.joc.IConnectionConfiguration.ConnectionType;
import com.proclos.etl.core.olap.OlapConnectionConfiguration;

/**
 * The application property {@code colibri.olap.connectionType} chooses the OLAP backend of every connection that does not set its own
 * type -- for trying fluxolap across the whole application without editing each connection.
 */
class ConnectionTypeDefaultTest {

	private final ISettingsProvider original = Settings.getInstance().getExternalProperties();

	@AfterEach
	void restoreSettings() {
		Settings.getInstance().setExternalProperties(original);
	}

	private static void property(String value) {
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			@Override
			public String getProperty(String key) {
				return getProperty(key, null);
			}

			@Override
			public String getProperty(String key, String defaultValue) {
				return OlapConnectionConfiguration.DEFAULT_PROPERTY.equals(key) && value != null ? value : defaultValue;
			}
		});
	}

	@Test
	void without_the_property_or_any_settings_provider_the_default_is_flux_or_without_its_driver_flux_http() {
		Settings.getInstance().setExternalProperties(null);
		assertEquals(fluxDefault(), OlapConnectionConfiguration.applicationDefault());
		property(null);
		assertEquals(fluxDefault(), OlapConnectionConfiguration.applicationDefault());
	}

	/** The embedded engine where its driver is on the class path (the full build), else a fluxolap server (-Dpublic). */
	private static ConnectionType fluxDefault() {
		return com.proclos.joc.JocDriverManager.findDriver("joc:flux:").isPresent() ? ConnectionType.FLUX : ConnectionType.FLUX_HTTP;
	}

	@Test
	void the_property_selects_the_default_case_insensitively_and_ignoring_blanks() {
		property("flux");
		assertEquals(ConnectionType.FLUX, OlapConnectionConfiguration.applicationDefault());
		property(" FLUX ");
		assertEquals(ConnectionType.FLUX, OlapConnectionConfiguration.applicationDefault());
		property("Legacy");
		assertEquals(ConnectionType.PALO, OlapConnectionConfiguration.applicationDefault());
	}

	@Test
	void a_blank_or_invalid_value_falls_back_to_the_default_instead_of_failing() {
		property("");
		assertEquals(fluxDefault(), OlapConnectionConfiguration.applicationDefault());
		property("fluxx");
		assertEquals(fluxDefault(), OlapConnectionConfiguration.applicationDefault());
	}

	@Test
	void the_removed_both_mode_falls_back_to_legacy_as_a_default_and_is_refused_with_its_message_when_a_connection_names_it() {
		property(" Both ");
		assertEquals(ConnectionType.PALO, OlapConnectionConfiguration.applicationDefault());
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ConnectionType.parse("both"));
		assertEquals(ConnectionType.BOTH_REMOVED, e.getMessage());
		assertEquals(ConnectionType.FLUX, ConnectionType.parse(" flux "));
		assertThrows(IllegalArgumentException.class, () -> ConnectionType.parse("fluxx"));
	}

	@Test
	void a_configuration_that_does_not_set_its_type_follows_the_property_but_one_that_does_keeps_its_own() {
		property("flux");
		IConnectionConfiguration untouched = new OlapConnectionConfiguration();
		assertEquals(ConnectionType.FLUX, untouched.getConnectionType(), "the global default connection is built like this");

		IConnectionConfiguration explicit = new OlapConnectionConfiguration();
		explicit.setConnectionType(ConnectionType.PALO);
		assertEquals(ConnectionType.PALO, explicit.getConnectionType(), "a connection's own type always wins");

		property("legacy");
		assertEquals(ConnectionType.PALO, new OlapConnectionConfiguration().getConnectionType());
		assertEquals(ConnectionType.PALO, new OlapConnectionConfiguration() {
		}.getConnectionType());
	}

	@Test
	void palo_is_the_name_of_the_palo_type_and_legacy_its_former_name() {
		assertEquals(ConnectionType.PALO, ConnectionType.parse("palo"));
		assertEquals(ConnectionType.PALO, ConnectionType.parse(" PALO "));
		assertEquals(ConnectionType.PALO, ConnectionType.parse("legacy"));
		property("palo");
		assertEquals(ConnectionType.PALO, OlapConnectionConfiguration.applicationDefault());
	}

	@Test
	void flux_http_is_a_fluxolap_server_at_the_olap_host_and_port() {
		assertEquals(ConnectionType.FLUX_HTTP, ConnectionType.parse("flux-http"));
		assertEquals(ConnectionType.FLUX_HTTP, ConnectionType.parse(" FLUX-HTTP "));
		assertEquals(ConnectionType.FLUX_HTTP, ConnectionType.parse("flux_http"));
		property("flux-http");
		assertEquals(ConnectionType.FLUX_HTTP, OlapConnectionConfiguration.applicationDefault());
		IConnectionConfiguration server = new OlapConnectionConfiguration();
		server.setHost("olap");
		server.setPort("7777");
		assertEquals("joc:flux-http://olap:7777", com.proclos.etl.core.olap.ConnectionManager.urlOf(server));
		assertTrue(com.proclos.joc.JocDriverManager.findDriver("joc:flux-http://olap:7777").isPresent(), "colibri ships the driver");
	}
}

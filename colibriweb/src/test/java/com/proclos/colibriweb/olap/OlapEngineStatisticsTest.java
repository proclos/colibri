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
package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OlapEngineStatisticsTest {

	/** The shape fluxolap_stats answers (trimmed), with a field this version doesn't know. */
	private static final String JSON = """
			{"engine":{"version":"21.0.0","pid":42,"uptime_secs":90,"os":"linux","arch":"x86_64","cpus":20,"data_dir":"/data",
			  "memory":{"rss_bytes":1048576,"peak_rss_bytes":2097152,"limit_bytes":null,"system_total_bytes":8589934592,
			            "system_available_bytes":4294967296,"data_bytes":4096},
			  "requests":{"total":0,"client_errors":0,"server_errors":0,"in_flight":0,"busy_micros":0},
			  "totals":{"databases":2,"cubes":3,"dimensions":4,"elements":50,"cells":7},
			  "databases":[{"id":1,"name":"Live","loaded":true,"dimensions":4,"elements":50,"cells":7,"bytes":4096,
			                "cubes":[{"id":0,"name":"Live","type":"normal","dimensions":4,"cells":7,"hot_cells":5,"cold_cells":3,
			                          "hot_bytes":1024,"cold_bytes":3072,"locks":1,"something_new":true}]},
			               {"id":2,"name":"Old","loaded":false,"dimensions":0,"elements":0,"cells":0,"bytes":0,"cubes":[]}]},
			 "activity":{"read":{"calls":10,"cells":100,"busy_micros":5000,"in_flight":0},
			             "write":{"calls":2,"cells":40,"busy_micros":800,"in_flight":1},
			             "structure":{"calls":1,"cells":0,"busy_micros":30,"in_flight":0}}}
			""";

	@Test
	void readsEngineAndActivity() {
		OlapEngineStatistics s = OlapEngineStatistics.parse(JSON);
		assertEquals("21.0.0", s.engine().version());
		assertEquals(90, s.engine().uptimeSecs());
		assertEquals(1048576L, s.engine().memory().rssBytes());
		assertNull(s.engine().memory().limitBytes());
		assertEquals(4096, s.engine().memory().dataBytes());
		assertEquals(7, s.engine().totals().cells());
		OlapEngineStatistics.Database live = s.engine().databases().get(0);
		assertTrue(live.loaded());
		OlapEngineStatistics.Cube cube = live.cubes().get(0);
		assertTrue(cube.normal());
		assertEquals(4096, cube.bytes());
		assertEquals(1, cube.locks());
		assertFalse(s.engine().databases().get(1).loaded());
		assertEquals(100, s.activity().read().cells());
		assertEquals(1, s.activity().write().inFlight());
	}

	@Test
	void noStatisticsIsNull() {
		assertNull(OlapEngineStatistics.parse(null));
	}
}

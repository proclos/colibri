package com.proclos.etl.core.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.joc.JocConnectionProperties;

/** colibri's OLAP settings become the drivers' properties: colibri.flux.* without the prefix, the Palo preload settings renamed. */
class ConnectionManagerPropertiesTest {

	private static void settings(Map<String, String> values) {
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			public String getProperty(String key) {
				return values.get(key);
			}

			public String getProperty(String key, String defaultValue) {
				return values.getOrDefault(key, defaultValue);
			}
		});
	}

	@AfterEach
	void reset() {
		settings(Map.of());
	}

	@Test
	void fluxSettingsWithoutPrefix() {
		settings(Map.of("colibri.flux.data-dir", "/data/flux", "colibri.flux.splash-limit", "100", "colibri.flux.preload", "A,B",
				"colibri.olap.preload", "C", "colibri.flux.unknown", "x"));
		JocConnectionProperties p = ConnectionManager.fluxProperties();
		assertEquals("/data/flux", p.get("data-dir"));
		assertEquals("100", p.get("splash-limit"));
		assertEquals("A,B", p.get("preload"));
		assertNull(p.get("unknown"));
		assertNull(p.get("api-port"));
	}

	@Test
	void preloadFallsBackToTheOlapList() {
		settings(Map.of("colibri.olap.preload", "C"));
		assertEquals("C", ConnectionManager.fluxProperties().get("preload"));
	}

	@Test
	void paloPreloadSettings() {
		settings(Map.of("colibri.olap.preload", "A", "colibri.olap.preloadDelay", "5"));
		JocConnectionProperties p = ConnectionManager.paloProperties();
		assertEquals("A", p.get("preload"));
		assertEquals("5", p.get("preload-delay"));
	}
}

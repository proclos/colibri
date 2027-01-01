/*
 * Copyright (C) 2026 proclos flexco
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */
package com.proclos.colibriweb.entity.etl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;

/** What a save writes: no plain password, and always the version being saved. */
class ComponentSecretsTest {

	private static final String XML = "<connection name=\"c\" type=\"Postgresql\"><host>%s</host><password>%s</password></connection>";
	private ISettingsProvider before;

	@BeforeEach
	void settings() {
		before = Settings.getInstance().getExternalProperties();
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			@Override
			public String getProperty(String key) {
				return getProperty(key, null);
			}

			@Override
			public String getProperty(String key, String defaultValue) {
				return "colibri.etl.encryption.password".equals(key) ? "test" : defaultValue;
			}
		});
	}

	@AfterEach
	void reset() {
		Settings.getInstance().setExternalProperties(before);
	}

	private static Connection connection(String host, String password) {
		Connection connection = new Connection();
		connection.setName("c");
		connection.setComponentXML(XML.formatted(host, password));
		return connection;
	}

	@Test
	void aPlainPasswordIsEncryptedOnSave() {
		Connection connection = connection("a", "secret");
		connection.prePersist();
		assertFalse(connection.getXml().contains("secret"), connection.getXml());
		assertTrue(connection.getXml().contains("encrypted=\"true\""), connection.getXml());
	}

	/** Hibernate's merge sets the column only: the XML read before it must not come back. */
	@Test
	void aMergedChangeIsNotReplacedByTheVersionReadBefore() throws Exception {
		Connection connection = connection("old", "secret");
		Field column = Component.class.getDeclaredField("xml");
		column.setAccessible(true);
		column.set(connection, XML.formatted("new", "secret2"));
		connection.prePersist();
		assertTrue(connection.getXml().contains("<host>new</host>"), connection.getXml());
		assertFalse(connection.getXml().contains("secret"), connection.getXml());
	}
}

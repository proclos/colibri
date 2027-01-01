/*
 * Copyright (C) 2026 proclos flexco
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */
package com.proclos.etl.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.jdom2.Element;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;

/** Stored secrets: the format, and that no component keeps one in plain text. */
class StoredSecretsTest {

	private final Map<String, String> settings = new HashMap<>();
	private ISettingsProvider before;

	@BeforeEach
	void settings() {
		before = Settings.getInstance().getExternalProperties();
		settings.put("colibri.etl.encryption.password", "installation A");
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			@Override
			public String getProperty(String key) {
				return settings.get(key);
			}

			@Override
			public String getProperty(String key, String defaultValue) {
				return settings.getOrDefault(key, defaultValue);
			}
		});
	}

	@AfterEach
	void reset() {
		Settings.getInstance().setExternalProperties(before);
	}

	@Test
	void aValueComesBackAndLooksDifferentEachTime() {
		String one = EncryptionUtil.encrypt("Grüße & <x>");
		assertTrue(one.startsWith("aes1:"), one);
		assertNotEquals(one, EncryptionUtil.encrypt("Grüße & <x>"));
		assertEquals("Grüße & <x>", EncryptionUtil.decrypt(one));
	}

	@Test
	void anotherInstallationsPasswordOrAChangedValueIsRefused() {
		String stored = EncryptionUtil.encrypt("secret");
		settings.put("colibri.etl.encryption.password", "installation B");
		Exception e = assertThrows(IllegalStateException.class, () -> EncryptionUtil.decrypt(stored));
		assertTrue(e.getMessage().contains("another colibri.etl.encryption.password"), e.getMessage());
		assertThrows(IllegalStateException.class, () -> EncryptionUtil.decrypt("aes1:AAAA"));
	}

	@Test
	void withoutAPasswordNothingIsStored() {
		settings.remove("colibri.etl.encryption.password");
		assertThrows(IllegalStateException.class, () -> StoredSecrets.protect("<connection><password>x</password></connection>"));
	}

	@Test
	void plainSecretsAreEncrypted() throws Exception {
		String xml = "<job name=\"a\">\n  <user>me</user>\n  <password encrypted=\"false\"> s3cret </password>\n  <clientSecret>other</clientSecret>\n</job>";
		String stored = StoredSecrets.protect(xml);
		assertFalse(stored.contains("s3cret") || stored.contains("other"), stored);
		Element root = XMLUtil.stringTojdom(stored);
		assertEquals("s3cret", XMLUtil.parseEncryptedElement(root.getChild("password")));
		assertEquals("other", XMLUtil.parseEncryptedElement(root.getChild("clientSecret")));
		assertTrue(stored.startsWith("<job name=\"a\">\n  <user>me</user>\n  <password"), "the rest as it was: " + stored);
		assertSame(stored, StoredSecrets.protect(stored), "encrypted once, not again");
	}

	@Test
	void variablesAndEmptyValuesStay() {
		for (String xml : new String[] { "<c><password>${PW}</password></c>", "<c><password/></c>", "<c><user>password</user></c>", "<broken><password>x</broken>", null }) {
			assertSame(xml, StoredSecrets.protect(xml));
		}
	}
}

/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.util;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import com.proclos.etl.core.config.Settings;

/**
 * Encrypts the secrets stored in ETL projects (connection passwords, encrypted variables) with the installation's
 * {@code colibri.etl.encryption.password}. A value is {@code aes1:} and the Base64 of salt, nonce and AES-256-GCM
 * ciphertext; its key is derived from the password and the salt (PBKDF2, HMAC-SHA256). It protects database dumps and
 * project files, not against somebody who has the password.
 */
public class EncryptionUtil {

	static final String PREFIX = "aes1:";
	private static final String PASSWORD = "colibri.etl.encryption.password";
	private static final int ITERATIONS = 210_000;
	private static final int SALT = 16;
	private static final int NONCE = 12;
	private static final int TAG_BITS = 128;

	private static final SecureRandom RANDOM = new SecureRandom();
	/** One salt per run of the application: deriving a key is slow on purpose, so the values written in a run share one. */
	private static final byte[] RUN_SALT = random(SALT);
	/** Derived keys by password and salt: as many as there were runs that wrote a value still in use. */
	private static final Map<String, SecretKeySpec> KEYS = new ConcurrentHashMap<>();

	public static String decrypt(String text) {
		if (!text.startsWith(PREFIX)) {
			throw new IllegalArgumentException("The stored value is marked as encrypted but has no known format: enter the secret again.");
		}
		try {
			byte[] all = Base64.getDecoder().decode(text.substring(PREFIX.length()));
			byte[] salt = Arrays.copyOfRange(all, 0, SALT);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key(salt), new GCMParameterSpec(TAG_BITS, all, SALT, NONCE));
			return new String(cipher.doFinal(all, SALT + NONCE, all.length - SALT - NONCE), StandardCharsets.UTF_8);
		} catch (AEADBadTagException e) {
			throw new IllegalStateException("The stored secret was encrypted with another " + PASSWORD + ": set the installation's it comes from, or enter the secret again.", e);
		} catch (GeneralSecurityException | RuntimeException e) {
			throw new IllegalStateException("The stored secret can't be decrypted: " + e.getMessage(), e);
		}
	}

	public static String encrypt(String text) {
		try {
			byte[] nonce = random(NONCE);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key(RUN_SALT), new GCMParameterSpec(TAG_BITS, nonce));
			byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
			return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(SALT + NONCE + encrypted.length).put(RUN_SALT).put(nonce).put(encrypted).array());
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("The secret can't be encrypted: " + e.getMessage(), e);
		}
	}

	private static String password() {
		String password = Settings.getInstance().getSetting(PASSWORD, null);
		if (password == null || password.isEmpty()) {
			throw new IllegalStateException("No " + PASSWORD + " is set (COLIBRI_ETL_ENCRYPTION_PASSWORD): secrets can't be stored or read without it.");
		}
		return password;
	}

	private static SecretKeySpec key(byte[] salt) throws GeneralSecurityException {
		String password = password();
		String id = Base64.getEncoder().encodeToString(salt) + password;
		SecretKeySpec key = KEYS.get(id);
		if (key == null) {
			PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
			key = new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
			KEYS.put(id, key);
		}
		return key;
	}

	private static byte[] random(int length) {
		byte[] bytes = new byte[length];
		RANDOM.nextBytes(bytes);
		return bytes;
	}
}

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

package com.proclos.colibriweb.security.token;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/**
 * The format of an access token (a personal API key), without storage: {@code colibri_pat_}, 43 base62 characters of
 * secret (32 random bytes) and a 6-character base62 checksum (CRC32 of the secret), like GitHub's tokens. The prefix
 * lets secret scanners and the log filter recognize a key; the checksum lets a client or the server reject a mistyped
 * key without a lookup. Only the SHA-256 of the whole key is stored ({@link #hash}).
 */
public final class AccessTokens {

	public static final String PREFIX = "colibri_pat_";
	static final int SECRET_LENGTH = 43;
	static final int CHECKSUM_LENGTH = 6;
	/** The characters after {@link #PREFIX} shown in lists, to tell keys apart. */
	static final int DISPLAY_LENGTH = 8;

	private static final String BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
	private static final Pattern FORMAT = Pattern.compile(Pattern.quote(PREFIX) + "[0-9A-Za-z]{" + (SECRET_LENGTH + CHECKSUM_LENGTH) + "}");
	/** A key anywhere in a text, for masking. */
	public static final Pattern IN_TEXT = Pattern.compile(Pattern.quote(PREFIX) + "[0-9A-Za-z]+");

	private static final SecureRandom RANDOM = new SecureRandom();

	private AccessTokens() {
	}

	/** A new key. */
	public static String generate() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String secret = base62(new BigInteger(1, bytes), SECRET_LENGTH);
		return PREFIX + secret + checksum(secret);
	}

	/** Whether the text has a key's form and its checksum matches; says nothing about whether the key exists. */
	public static boolean isWellFormed(String key) {
		if (key == null || !FORMAT.matcher(key).matches()) {
			return false;
		}
		String body = key.substring(PREFIX.length());
		String secret = body.substring(0, SECRET_LENGTH);
		return checksum(secret).equals(body.substring(SECRET_LENGTH));
	}

	/** What is stored and looked up: the SHA-256 of the whole key, hex. */
	public static String hash(String key) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.US_ASCII)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The part shown in lists: the first characters after the prefix. */
	public static String displayPrefix(String key) {
		return key.substring(PREFIX.length(), PREFIX.length() + DISPLAY_LENGTH);
	}

	/** Replaces every key in a text with its prefix and an ellipsis, for logs. */
	public static String mask(String text) {
		return text == null ? null : IN_TEXT.matcher(text).replaceAll(PREFIX + "…");
	}

	static String checksum(String secret) {
		CRC32 crc = new CRC32();
		crc.update(secret.getBytes(StandardCharsets.US_ASCII));
		return base62(BigInteger.valueOf(crc.getValue()), CHECKSUM_LENGTH);
	}

	private static String base62(BigInteger value, int length) {
		StringBuilder sb = new StringBuilder();
		BigInteger base = BigInteger.valueOf(62);
		while (value.signum() > 0) {
			BigInteger[] qr = value.divideAndRemainder(base);
			sb.append(BASE62.charAt(qr[1].intValue()));
			value = qr[0];
		}
		while (sb.length() < length) {
			sb.append('0');
		}
		return sb.reverse().toString();
	}
}

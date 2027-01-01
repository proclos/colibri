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

package com.proclos.etl.core.util;

import java.net.URLConnection;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;

import com.proclos.joc.JocTls;

/**
 * The {@code ssl} option of a connection. {@code verify} and {@code off}: the JVM's checks (its trust store, the host
 * name). {@code trust}: this connection accepts the server's certificate without verification, its name included;
 * nothing else changes (never a JVM default). A private CA belongs in the JVM's trust store.
 */
public final class SSLUtil {

	public static enum SSLModes {
		verify, trust, off
	}

	private static final HostnameVerifier ANY_NAME = (name, session) -> true;

	private SSLUtil() {
	}

	/** The TLS context for the mode: trust-all for {@code trust}, else the JVM's default. */
	public static SSLContext context(SSLModes mode) {
		return JocTls.context(mode == SSLModes.trust);
	}

	/** Applies the mode to a connection before it connects: for {@code trust} on https, accept any certificate and name. */
	public static <T extends URLConnection> T apply(T connection, SSLModes mode) {
		if (mode == SSLModes.trust && connection instanceof HttpsURLConnection https) {
			https.setSSLSocketFactory(JocTls.trustAll().getSocketFactory());
			https.setHostnameVerifier(ANY_NAME);
		}
		return connection;
	}
}

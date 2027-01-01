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

package com.proclos.colibriweb.etl.location;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/** SFTP transfers run in a thread of their own: whoever writes or reads the stream has to hear of their failure. */
class SFTPHandlerTest {

	private static CompletableFuture<Void> failed() {
		return CompletableFuture.failedFuture(new RuntimeException("Permission denied"));
	}

	@Test
	void aFailedUploadFailsTheWriter() throws Exception {
		OutputStream out = SFTPHandler.uploadStream(new ByteArrayOutputStream(), failed());
		out.write(1);
		IOException e = assertThrows(IOException.class, out::close);
		assertTrue(e.getMessage().contains("Permission denied"), e.getMessage());
	}

	@Test
	void aFinishedUploadClosesQuietly() throws Exception {
		ByteArrayOutputStream target = new ByteArrayOutputStream();
		try (OutputStream out = SFTPHandler.uploadStream(target, CompletableFuture.completedFuture(null))) {
			out.write("abc".getBytes());
		}
		assertEquals("abc", target.toString());
	}

	/** The end of a download that broke off looked like the end of the file. */
	@Test
	void aBrokenDownloadIsNoShortFile() throws Exception {
		InputStream in = SFTPHandler.downloadStream(new ByteArrayInputStream("abc".getBytes()), failed());
		IOException e = assertThrows(IOException.class, in::readAllBytes);
		assertTrue(e.getMessage().contains("Permission denied"), e.getMessage());
		assertEquals("abc", new String(
				SFTPHandler.downloadStream(new ByteArrayInputStream("abc".getBytes()), CompletableFuture.completedFuture(null)).readAllBytes()));
	}

	/** A server that accepts the connection and says nothing held the job for good. */
	@Test
	void aSilentServerEndsAfterTheTimeLimit() throws Exception {
		ISettingsProvider before = Settings.getInstance().getExternalProperties();
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			@Override
			public String getProperty(String key) {
				return getProperty(key, null);
			}

			@Override
			public String getProperty(String key, String defaultValue) {
				return key.endsWith("connectTimeout") ? "1" : defaultValue;
			}
		});
		try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
			String address = "sftp://127.0.0.1:" + silent.getLocalPort() + "/a.csv";
			assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertThrows(ComponentRuntimeException.class,
					() -> new SFTPHandler().test(address, false, SSLModes.trust, "anna", "pw")));
		} finally {
			Settings.getInstance().setExternalProperties(before);
		}
	}
}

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

package com.proclos.etl.core.olap;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.proclos.joc.IConnection;
import com.proclos.joc.IConnectionConfiguration.ConnectionType;
import com.proclos.joc.JocConnectionProperties;
import com.proclos.joc.JocDriver;
import com.proclos.joc.JocDriverManager;

/** Which configurations share a server connection: the same login and protection of the way, whatever their other settings. */
class ConnectionManagerSharingTest {

	private static final String HOST = "sharing-test.invalid";

	private final JocDriver driver = new JocDriver() {
		@Override
		public String name() {
			return "sharing-test";
		}

		@Override
		public boolean acceptsUrl(String url) {
			return url.contains(HOST);
		}

		@Override
		public IConnection connect(String url, JocConnectionProperties properties) {
			return (IConnection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { IConnection.class },
					(proxy, method, args) -> switch (method.getName()) {
						case "hashCode" -> System.identityHashCode(proxy);
						case "equals" -> proxy == args[0];
						case "toString" -> "connection to " + url;
						default -> method.getReturnType() == boolean.class ? Boolean.FALSE : null;
					});
		}
	};

	@BeforeEach
	void register() {
		JocDriverManager.register(driver);
	}

	@AfterEach
	void deregister() {
		JocDriverManager.deregister(driver);
	}

	private static IConnection connection(ConnectionType type, String password, int timeout, String ssl) {
		OlapConnectionConfiguration c = new OlapConnectionConfiguration();
		c.setConnectionType(type);
		c.setHost(HOST);
		c.setPort("7777");
		c.setUsername("ann");
		c.setPassword(password);
		c.setTimeout(timeout);
		if (ssl != null) {
			c.setDriverProperty(JocConnectionProperties.SSL, ssl);
		}
		return ConnectionManager.getInstance().getConnection(c);
	}

	@Test
	void aWrongPasswordDoesNotGetTheOpenConnection() {
		IConnection right = connection(ConnectionType.PALO, "right", 0, null);
		assertNotSame(right, connection(ConnectionType.PALO, "wrong", 0, null));
		assertSame(right, connection(ConnectionType.PALO, "right", 5000, "verify"), "another timeout shares it");
	}

	@Test
	void aFluxServerIsSharedWhateverTheUnusedPassword() {
		IConnection c = connection(ConnectionType.FLUX_HTTP, "a", 0, null);
		assertSame(c, connection(ConnectionType.FLUX_HTTP, "b", 0, null));
		assertNotSame(c, connection(ConnectionType.FLUX_HTTP, "a", 0, "trust"), "another check of the certificate");
		assertNotSame(c, connection(ConnectionType.PALO, "a", 0, null), "another driver");
	}
}

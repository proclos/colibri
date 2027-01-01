package com.proclos.joc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;

/**
 * Capability discovery: what each driver declares, how a database narrows its connection's capabilities, and how a
 * driver answers a method of a capability it lacks. The embedded driver's part: {@code JocEmbeddedCapabilityTest}
 * (src/flux-embedded-test).
 */
class JocCapabilityTest {

	@BeforeAll
	static void noDataDirectory() {
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			public String getProperty(String key) {
				return null;
			}

			public String getProperty(String key, String defaultValue) {
				return defaultValue;
			}
		});
	}

	@Test
	void eachPublicDriverDeclaresWhatItOffers() {
		assertEquals(Set.of(JocCapability.WRITE, JocCapability.BACKUP_RESTORE, JocCapability.LOCAL_FILES, JocCapability.ENGINE_STATISTICS),
				JocDriverManager.getDriver("joc:flux-http://localhost:7777").capabilities());
		assertEquals(Set.of(JocCapability.WRITE, JocCapability.RULES, JocCapability.BACKUP_RESTORE, JocCapability.USER_INFO),
				JocDriverManager.getDriver("joc:palo://localhost:7777").capabilities());
		assertEquals(Set.of(), JocDriverManager.getDriver("joc:xmla:http://localhost/xmla").capabilities());
	}

	@Test
	void aReadOnlyDatabaseLacksTheWritesOnly() {
		boolean[] readOnly = { false };
		IDatabase db = database(Set.of(JocCapability.WRITE, JocCapability.PLANNING, JocCapability.RULES, JocCapability.READ_ONLY_DATABASES),
				readOnly);
		assertTrue(db.supports(JocCapability.WRITE));
		assertTrue(db.supports(JocCapability.PLANNING));
		readOnly[0] = true;
		assertFalse(db.supports(JocCapability.WRITE));
		assertFalse(db.supports(JocCapability.PLANNING));
		assertTrue(db.supports(JocCapability.RULES), "reading rules is not a write");
		assertTrue(db.supports(JocCapability.READ_ONLY_DATABASES), "the switch back must stay offered");
		assertFalse(db.supports(JocCapability.VIRTUAL_ELEMENTS), "never more than the connection offers");
	}

	@Test
	void aDriverThatSaysNothingIsAskedForNothingOptional() {
		IDatabase db = database(Set.of(), new boolean[1]);
		for (JocCapability c : JocCapability.values()) {
			assertFalse(db.supports(c), c.name());
		}
	}

	/** A database whose connection offers {@code capabilities}; read-only while {@code readOnly[0]}. Default methods run as written. */
	private static IDatabase database(Set<JocCapability> capabilities, boolean[] readOnly) {
		InvocationHandler handler = (proxy, m, args) -> switch (m.getName()) {
			case "capabilities" -> capabilities;
			case "isReadOnly" -> readOnly[0];
			case "getName" -> "test";
			default -> {
				if (m.isDefault()) {
					yield InvocationHandler.invokeDefault(proxy, m, args);
				}
				throw new UnsupportedOperationException(m.getName());
			}
		};
		return (IDatabase) Proxy.newProxyInstance(IDatabase.class.getClassLoader(), new Class<?>[] { IDatabase.class }, handler);
	}
}

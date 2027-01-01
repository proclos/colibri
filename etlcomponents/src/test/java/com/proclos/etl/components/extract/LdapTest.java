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

package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;
import com.unboundid.ldap.listener.InMemoryDirectoryServer;
import com.unboundid.ldap.listener.InMemoryDirectoryServerConfig;
import com.unboundid.ldap.listener.InMemoryListenerConfig;

/** The connection and the extract Ldap against a directory server in memory. */
class LdapTest {

	private static InMemoryDirectoryServer server;

	@BeforeAll
	static void start() throws Exception {
		InMemoryDirectoryServerConfig config = new InMemoryDirectoryServerConfig("dc=example,dc=com");
		config.addAdditionalBindCredentials("cn=reader", "geheim");
		config.setListenerConfigs(InMemoryListenerConfig.createLDAPConfig("test", java.net.InetAddress.getLoopbackAddress(), 0, null));
		server = new InMemoryDirectoryServer(config);
		server.startListening();
		server.add("dn: dc=example,dc=com", "objectClass: domain", "dc: example");
		server.add("dn: ou=people,dc=example,dc=com", "objectClass: organizationalUnit", "ou: people");
		server.add("dn: uid=anna,ou=people,dc=example,dc=com", "objectClass: inetOrgPerson", "uid: anna", "cn: Anna Müller", "sn: Müller", "mail: anna@example.com", "mail: a.mueller@example.com");
		server.add("dn: uid=bert,ou=people,dc=example,dc=com", "objectClass: inetOrgPerson", "uid: bert", "cn: Bert", "sn: Bauer");
	}

	@AfterAll
	static void stop() {
		server.shutDown(true);
	}

	private static TestProject project(String login, String options) throws Exception {
		return new TestProject("ldap-" + System.nanoTime(),
				"<connection name=\"Directory\" type=\"Ldap\"><host>127.0.0.1</host><port>" + server.getListenPort() + "</port>" + login + "</connection>",
				"<extract name=\"E\" type=\"Ldap\"><connection nameref=\"Directory\"/>" + options + "</extract>",
				"<transform name=\"T\" type=\"TableView\"><sources><source nameref=\"E\"/></sources><sorter><input nameref=\"dn\" order=\"asc\"/></sorter></transform>");
	}

	private static final String PEOPLE = "<base>ou=people,dc=example,dc=com</base>";
	private static final String READER = "<user>cn=reader</user><password>geheim</password>";
	private static final String ANNA = "uid=anna,ou=people,dc=example,dc=com";
	private static final String BERT = "uid=bert,ou=people,dc=example,dc=com";

	@Test
	void attributes() throws Exception {
		project(READER, PEOPLE + "<attributes>UID cn mail department</attributes><query>(objectClass=person)</query>").assertRows("transforms.T", "UID|cn|mail|department|dn", "anna|Anna Müller|anna@example.com||" + ANNA,
				"bert|Bert|||" + BERT);
		project("", PEOPLE + "<attributes>dn, sn</attributes><query>(sn=M*)</query>").assertRows("transforms.T", "dn|sn", ANNA + "|Müller");
		project(READER, PEOPLE + "<query>(uid=*)</query>").assertRows("transforms.T", "cn|mail|objectClass|sn|uid|dn", "Anna Müller|anna@example.com|inetOrgPerson|Müller|anna|" + ANNA, "Bert||inetOrgPerson|Bauer|bert|" + BERT);
	}

	@Test
	void scopes() throws Exception {
		String[] expected = { "ou=people,dc=example,dc=com", ANNA, BERT };
		String options = PEOPLE + "<scope>%s</scope><attributes>ou</attributes><query>(objectClass=*)</query>";
		project(READER, options.formatted("base")).assertRows("transforms.T", "ou|dn", "people|" + expected[0]);
		project(READER, options.formatted("one")).assertRows("transforms.T", "ou|dn", "|" + ANNA, "|" + BERT);
		project(READER, options.formatted("subtree")).assertRows("transforms.T", "ou|dn", "people|" + expected[0], "|" + ANNA, "|" + BERT);
	}

	@Test
	void classes() throws Exception {
		String head = project(READER, PEOPLE + "<classes>inetOrgPerson</classes><query>(uid=*)</query>").rows("transforms.T").getFirst();
		assertTrue(java.util.List.of(head.split("\\|")).containsAll(java.util.List.of("cn", "sn", "mail", "uid", "dn")), head); // cn and sn come from person
		project(READER, PEOPLE + "<classes>organizationalUnit</classes><attributes>ou</attributes><query>(objectClass=*)</query>").assertRows("transforms.T", "ou|dn", "people|ou=people,dc=example,dc=com");
	}

	@Test
	void failures() throws Exception {
		assertTrue(project("<user>cn=reader</user><password>wrong</password>", "<query>(uid=*)</query>").fails("extracts.E").contains("Failed to open LDAP connection"));
		assertTrue(project(READER, PEOPLE + "<query>(uid=</query>").fails("extracts.E").contains("Failed to query ldap"));
		assertTrue(project(READER, "<base>ou=nope,dc=example,dc=com</base><query>(uid=*)</query>").fails("extracts.E").contains("nope"));
	}
}

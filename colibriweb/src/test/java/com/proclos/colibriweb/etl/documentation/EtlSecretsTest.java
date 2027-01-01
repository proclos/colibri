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

package com.proclos.colibriweb.etl.documentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

class EtlSecretsTest {

	private static final String CONNECTION = """
			<connection name="db" type="Postgres">
			  <host>localhost</host>
			  <user>etl</user>
			  <password encrypted="false">s3cret</password>
			  <parameters>
			    <parameter name="apiToken">abc</parameter>
			    <parameter name="schema">public</parameter>
			  </parameters>
			</connection>""";

	@Test
	void hidesPasswordsNamedParametersAndEncryptedValues() throws Exception {
		String hidden = EtlSecrets.hide(CONNECTION);
		assertFalse(hidden.contains("s3cret"));
		assertFalse(hidden.contains(">abc<"));
		assertTrue(hidden.contains(">public<"));
		assertTrue(hidden.contains(">etl<"));
		String encrypted = EtlSecrets.hide("<job name=\"j\"><clientSecret encrypted=\"true\">XyZ</clientSecret><other encrypted=\"true\">q</other></job>");
		assertFalse(encrypted.contains("XyZ"));
		assertFalse(encrypted.contains(">q<"));
	}

	@Test
	void hidesKeysAndAuthorizationHeaders() {
		String hidden = EtlSecrets.hide("<connection name=\"c\"><header name=\"Authorization\">Bearer x1</header><parameter name=\"api_key\">x2</parameter>"
				+ "<apiKey>x3</apiKey><keyColumn>id</keyColumn></connection>");
		assertFalse(hidden.contains("x1") || hidden.contains("x2") || hidden.contains("x3"));
		assertTrue(hidden.contains(">id<"));
	}

	@Test
	void restoresHiddenValuesFromTheStoredComponent() throws Exception {
		String fromModel = EtlSecrets.hide(CONNECTION).replace("localhost", "dbhost");
		Element restored = XMLUtil.stringTojdom(EtlSecrets.restore(fromModel, CONNECTION));
		assertEquals("s3cret", restored.getChildText("password"));
		assertEquals("false", restored.getChild("password").getAttributeValue("encrypted"));
		assertEquals("dbhost", restored.getChildText("host"));
		assertEquals("abc", restored.getChild("parameters").getChildren().get(0).getText());
	}

	@Test
	void aNewValueFromTheModelIsKept() throws Exception {
		String fromModel = CONNECTION.replace("s3cret", "new").replace(">abc<", ">" + EtlSecrets.HIDDEN + "<");
		Element restored = XMLUtil.stringTojdom(EtlSecrets.restore(fromModel, CONNECTION));
		assertEquals("new", restored.getChildText("password"));
		assertEquals("abc", restored.getChild("parameters").getChildren().get(0).getText());
	}

	@Test
	void aHiddenValueWithoutStoredCounterpartIsRefused() {
		String fromModel = EtlSecrets.hide(CONNECTION);
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> EtlSecrets.restore(fromModel, null));
		assertTrue(e.getMessage().contains("/password"), e.getMessage());
	}

	@Test
	void pathsTellSiblingsApart() throws Exception {
		Element root = XMLUtil.stringTojdom("<job name=\"j\"><step><password>a</password></step><step><password>b</password></step></job>");
		assertEquals("/step[1]/password", EtlSecrets.path(root.getChildren().get(0).getChild("password")));
		assertEquals("/step[2]/password", EtlSecrets.path(root.getChildren().get(1).getChild("password")));
		String back = EtlSecrets.restore(EtlSecrets.hide(XMLUtil.jdomToString(root)), XMLUtil.jdomToString(root));
		Element restored = XMLUtil.stringTojdom(back);
		assertEquals("a", restored.getChildren().get(0).getChildText("password"));
		assertEquals("b", restored.getChildren().get(1).getChildText("password"));
	}
}

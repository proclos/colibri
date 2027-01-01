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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;

import org.jdom2.CDATA;
import org.jdom2.Element;
import org.junit.jupiter.api.Test;

class XMLUtilTest {

	/** A script with "]]>" made the component impossible to save. */
	@Test
	void anyScriptCanBeStored() throws Exception {
		String script = "if (a[b[0]]>5 && x < \"ü\") {\n\treturn '&amp;';\n}";
		Element element = new Element("script").addContent(XMLUtil.cdata(script));
		assertEquals(script, XMLUtil.stringTojdom(XMLUtil.jdomToString(element)).getText());
		assertInstanceOf(CDATA.class, XMLUtil.cdata("a < b"));
		assertEquals("", XMLUtil.cdata(null).getText());
	}

	@Test
	void anUploadUnpacksOnlyUpToItsLimit() throws Exception {
		byte[] zipped = XMLUtil.compressBinary("<a>" + "x".repeat(10_000) + "</a>");
		assertEquals("<a>" + "x".repeat(10_000) + "</a>", XMLUtil.decompressBinary(zipped, 10_007));
		IOException e = assertThrows(IOException.class, () -> XMLUtil.decompressBinary(zipped, 10_006));
		assertEquals("The file unpacks to more than 0 MB", e.getMessage());
		assertEquals("<a/>", XMLUtil.decompressUpload(XMLUtil.compressBinary("<a/>")));
	}

	@Test
	void charactersBeyondTheBasicPlaneStay() {
		assertEquals("a\uD83D\uDE00b &amp; c", XMLUtil.xmlEncodeString("a\uD83D\uDE00b & c\u0001"));
		assertEquals("ab", XMLUtil.xmlEncodeString("a\uD83Db")); // half a character isn't XML
	}
}

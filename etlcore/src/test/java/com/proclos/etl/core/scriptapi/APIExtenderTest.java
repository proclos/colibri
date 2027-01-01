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

package com.proclos.etl.core.scriptapi;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class APIExtenderTest {

	@Test
	void commentsAreLeftOutButNotWhatLooksLikeOneInAText() {
		assertEquals("a \nb", APIExtender.stripComments("a // API.x(\"y\")\nb"));
		assertEquals("a \n b", APIExtender.stripComments("a /* API.x()\n more */ b"));
		assertEquals("a \n", APIExtender.stripComments("a /* open"));
		for (String kept : new String[] { "u = \"https://x/*\"; API.x(\"y\")", "u = 'https://x'; b", "u = \"\\\"//\"; b", "u = \"\"\"\n//x\n\"\"\"; b" }) {
			assertEquals(kept, APIExtender.stripComments(kept));
		}
		assertEquals("s =~ /it's/ \nb \n", APIExtender.stripComments("s =~ /it's/ \nb // c\n")); // a quote that opens no text
	}
}

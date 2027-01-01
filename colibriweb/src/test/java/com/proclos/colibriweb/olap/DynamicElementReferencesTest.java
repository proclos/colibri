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

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The escaping DynamicElementReferences relies on: a wrong escape would silently miss references. */
class DynamicElementReferencesTest {

    @Test
    void xpathLiteralsQuoteWhateverTheValueLacks() {
        assertEquals("\"*Last 12 months\"", DynamicElementReferences.xpathLiteral("*Last 12 months"));
        assertEquals("'say \"hi\"'", DynamicElementReferences.xpathLiteral("say \"hi\""));
        assertEquals("concat(\"it's \", '\"', \"x\", '\"', \"\")", DynamicElementReferences.xpathLiteral("it's \"x\""));
    }

    @Test
    void likePatternsEscapeWildcardsAndMatchSerializedXml() {
        assertEquals("100\\% \\_net\\\\x", DynamicElementReferences.likeEscape("100% _net\\x"));
        assertEquals("a &amp; b &lt;c&gt;", DynamicElementReferences.xmlTextEscape("a & b <c>"));
    }
}

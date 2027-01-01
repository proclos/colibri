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

package com.proclos.colibriweb.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The CSV the data execution writes, as the element preview reads it. */
class ElementPreviewTest {

	@Test
	void quotedFieldsWithSeparatorsQuotesAndLineBreaks() {
		String csv = ":element;#_meaning_\r\nQS-Andere;\"Querstorno; andere \"\"Seite\"\"\"\nAlle;\n\"Zwei\nZeilen\";x\n";
		assertEquals(List.of(List.of(":element", "#_meaning_"), List.of("QS-Andere", "Querstorno; andere \"Seite\""), List.of("Alle", ""),
				List.of("Zwei\nZeilen", "x")), ElementPreview.csv(csv));
	}
}

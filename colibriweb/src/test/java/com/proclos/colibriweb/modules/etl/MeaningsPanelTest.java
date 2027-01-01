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

package com.proclos.colibriweb.modules.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** The pure parts of the DimensionLoad's meanings panel: the configuration, the context shown, the model's answer. */
class MeaningsPanelTest {

	@Test
	void configuredMeaningsInTheirOrderWithoutBlanks() throws Exception {
		Map<String, String> m = MeaningsPanel.configured(XMLUtil.stringTojdom("<load><meanings><meaning element=\"QS-Eigene\">  Querstorno,\n eigene Seite </meaning>"
				+ "<meaning element=\"Leer\"> </meaning><meaning element=\"Eigenbuchung\">Direktverkauf</meaning></meanings></load>"));
		assertEquals(List.of("QS-Eigene", "Eigenbuchung"), List.copyOf(m.keySet()));
		assertEquals("Querstorno, eigene Seite", m.get("QS-Eigene"));
		assertTrue(MeaningsPanel.configured(XMLUtil.stringTojdom("<load/>")).isEmpty());
	}

	@Test
	void contextLeavesOutTheMeaningAndInternalAttributes() {
		List<String> header = List.of(":element", "Name", "#_meaning_", "#id", "Ort", "Lang");
		List<String> row = List.of("e1", "Haus der Musik", "eine Bedeutung", "17", "", "x".repeat(50));
		assertEquals("Name=Haus der Musik, Lang=" + "x".repeat(39) + "…", MeaningsPanel.context(header, row, 2));
	}

	@Test
	void theModelsAnswerIsReadEvenAroundText() throws Exception {
		String answer = "Here you are:\n```json\n{\"elements\": [{\"element\": \"QS-Eigene\", \"opaque\": true, \"meaning\": \"Querstorno\", \"confidence\": \"high\"},"
				+ "{\"element\": \"Alle\", \"opaque\": false}, {\"element\": \"WTBO\", \"opaque\": true, \"meaning\": \"\"}, {\"opaque\": true}]}\n```";
		List<MeaningsPanel.Suggestion> s = MeaningsPanel.parse(answer);
		assertEquals(3, s.size());
		assertEquals(new MeaningsPanel.Suggestion("QS-Eigene", true, "Querstorno", "high"), s.get(0));
		assertFalse(s.get(1).opaque());
		assertEquals("", s.get(2).meaning());
		assertThrows(IllegalArgumentException.class, () -> MeaningsPanel.parse("I can't help with that."));
	}
}

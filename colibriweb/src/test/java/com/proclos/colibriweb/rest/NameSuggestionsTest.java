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

package com.proclos.colibriweb.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class NameSuggestionsTest {

	static final List<String> PROJECTS = List.of("sampleBiker", "sampleBiker*Work", "BikerDataGenerator*work", "Retail-Orders",
			"Retail-Orders-Live", "Retail-Bills", "HQ-IT", "Claude-HR");

	@Test
	void markdownAteTheStar() {
		// a demo installation, 2026-12-01: Claude Haiku wrote sampleBiker*Work as "sampleBikerWork" (Markdown italics)
		assertEquals("; did you mean sampleBiker*Work or sampleBiker?", NameSuggestions.didYouMean("sampleBikerWork", PROJECTS), "the same but for the star first");
		assertEquals(List.of("sampleBiker*Work"), NameSuggestions.closest("sampleBiker Work", PROJECTS, 1));
	}

	@Test
	void caseBlanksAndTypos() {
		assertEquals(List.of("HQ-IT"), NameSuggestions.closest("hq it", PROJECTS, 3));
		assertEquals(List.of("Claude-HR"), NameSuggestions.closest("Claude HR", PROJECTS, 3));
		assertEquals(List.of("Retail-Bills"), NameSuggestions.closest("Retail-Bils", PROJECTS, 3), "one letter missing");
	}

	@Test
	void partsOfLongerNames() {
		assertEquals(List.of("Retail-Orders", "Retail-Orders-Live"), NameSuggestions.closest("Orders", PROJECTS, 3).subList(0, 2));
		// a shorter name that contains it comes first
		assertEquals("; did you mean Retail-Bills, Retail-Orders or Retail-Orders-Live?",
				NameSuggestions.didYouMean("Retail", PROJECTS));
	}

	@Test
	void nothingClose() {
		assertEquals("", NameSuggestions.didYouMean("Budget", PROJECTS));
		assertEquals("", NameSuggestions.didYouMean("", PROJECTS));
		assertEquals("", NameSuggestions.didYouMean("ab", List.of("cd", "xy")));
	}
}

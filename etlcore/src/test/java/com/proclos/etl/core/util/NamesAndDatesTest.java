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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.WeekFields;
import java.util.Locale;

import org.junit.jupiter.api.Test;

class NamesAndDatesTest {

	@Test
	void theKeyOfAName() {
		assertEquals("wien", IcuCollationUtil.sanitize("  WIEN\u00A0"));
		assertEquals("strasse 1", IcuCollationUtil.sanitize("Straße\u00A01"));
		assertEquals("", IcuCollationUtil.sanitize(" "));
		assertNull(IcuCollationUtil.sanitize(null));
		String key = "wien";
		assertSame(key, IcuCollationUtil.sanitize(key));
	}

	@Test
	void formatsWithAndWithoutOwnSymbols() {
		DateFormatUtil dates = new DateFormatUtil();
		ZonedDateTime day = ZonedDateTime.of(2026, 12, 28, 0, 0, 0, 0, ZoneOffset.UTC);
		for (int i = 0; i < 2; i++) { // the second time with the formatters that are kept
			ZonedDateTime d = day.plusDays(i);
			assertEquals("2026-12-" + (28 + i), dates.format(d, "yyyy-MM-dd", Locale.GERMAN, WeekFields.ISO));
			assertEquals("Dezember", dates.format(d, "MMMM", Locale.GERMAN, WeekFields.ISO));
			assertEquals("December", dates.format(d, "MMMM", Locale.ENGLISH, WeekFields.ISO));
			assertEquals("2026 Q4 W53", dates.format(d, "yyyy 'Q'Q 'W'ww", Locale.GERMAN, WeekFields.ISO));
			assertEquals("Quarter 12", dates.format(d, "'Quarter' MM", Locale.GERMAN, WeekFields.ISO)); // quoted: no symbols
		}
	}

	@Test
	void aTemporaryFileOfAShortName() throws Exception {
		File file = FileUtil.getTempFile("a");
		assertTrue(file.delete());
	}
}

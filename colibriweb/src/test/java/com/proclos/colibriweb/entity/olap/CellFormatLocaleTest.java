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

package com.proclos.colibriweb.entity.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import org.junit.jupiter.api.Test;

/** Where the currency sign stands and how numbers are grouped follow the View's language. */
class CellFormatLocaleTest {

    private static final Locale DE = Locale.forLanguageTag("de");
    private static final Locale DE_AT = Locale.forLanguageTag("de-AT");

    private static String format(String pattern, Locale locale, double value) {
        return new CellFormat(pattern, 1.0).getNumberFormat(locale).format(value).replace(' ', ' ');
    }

    @Test
    void theCurrencySignStandsWhereTheLanguagePutsIt() {
        assertEquals("€ 1.234.568", format("#,##0¤", DE_AT, 1234567.89));
        assertEquals("€ 1.234.567,89", format("#,##0.00¤", DE_AT, 1234567.89));
        assertEquals("1.234.568 €", format("#,##0¤", Locale.GERMANY, 1234567.89));
    }

    @Test
    void plainNumbersGroupLikeAmounts() {
        // de-AT alone would give "1 234 568" beside "€ 1.234.568"
        assertEquals("1.234.568", format("#,##0", DE_AT, 1234567.89));
        assertEquals("1.234.567,89", format("#,##0.00", DE_AT, 1234567.89));
        assertEquals("1.234.568", format("#,##0", DE, 1234567.89));
        assertEquals("1,234,568", format("#,##0", Locale.US, 1234567.89));
    }
}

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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.KpiCards.Card;
import com.proclos.colibriweb.entity.olap.KpiCards.Cell;
import com.proclos.etl.core.util.DimensionMetadataUtil;

class KpiCardsTest {

    private static final Locale DE = Locale.GERMANY;
    private static final String NBSP = " ";

    private static Cell cell(double raw) {
        return new Cell(raw, String.format(DE, "%,.0f", raw));
    }

    @Test
    void oneCardPerValueCellLabelledByRowAndColumn() {
        List<Card> cards = KpiCards.build(List.of("Besucher", "Umsatz"), List.of("gestern", "Monat"),
                new Cell[][] { { cell(120), cell(3400) }, { cell(900), cell(25000) } }, false, false, DE);
        assertEquals(List.of("Besucher gestern", "Besucher Monat", "Umsatz gestern", "Umsatz Monat"), cards.stream().map(Card::label).toList());
        assertEquals("3.400", cards.get(1).value());
        assertNull(cards.get(0).trend(), "no comparison column, no trend");
    }

    @Test
    void pairsTurnTheSecondColumnIntoTheTrendOfTheFirst() {
        List<Card> cards = KpiCards.build(List.of("Besucher"), List.of("gestern", "vorgestern", "Monat", "Vormonat"),
                new Cell[][] { { cell(106), cell(100), cell(80), cell(100) } }, false, true, DE);
        assertEquals(2, cards.size(), "comparison columns are no cards");
        assertEquals(new Card("Besucher gestern", "106", "up", "+6" + NBSP + "%", null), cards.get(0));
        assertEquals(new Card("Besucher Monat", "80", "down", "-20" + NBSP + "%", null), cards.get(1));
    }

    @Test
    void swapAxesTransposesRowsAndColumns() {
        // rows = periods, columns = KPIs; pairs are then consecutive periods
        List<Card> cards = KpiCards.build(List.of("gestern", "vorgestern"), List.of("Besucher", "Umsatz"),
                new Cell[][] { { cell(110), cell(50) }, { cell(100), cell(50) } }, true, true, DE);
        assertEquals(List.of("Besucher gestern", "Umsatz gestern"), cards.stream().map(Card::label).toList());
        assertEquals("up", cards.get(0).trend());
        assertEquals("flat", cards.get(1).trend());
        assertEquals("+0" + NBSP + "%", cards.get(1).trendText());
    }

    @Test
    void noTrendWithoutAUsableComparison() {
        List<Card> cards = KpiCards.build(List.of("Besucher"), List.of("gestern", "vorgestern", "Monat"),
                new Cell[][] { { cell(10), new Cell(0d, "0"), new Cell(null, "") } }, false, true, DE);
        assertNull(cards.get(0).trend(), "comparison 0: no percentage");
        assertEquals(new Card("Besucher Monat", "–", null, null, null), cards.get(1), "odd last column: a value without comparison");
    }

    @Test
    void aCardWithANegativeValueIsLeftOutOnRequest() {
        Cell[][] cells = { { cell(-1), cell(40) }, { cell(0), cell(-25) } };
        List<Card> all = KpiCards.build(List.of("Karten", "Umsatz"), List.of("heute", "Monat"), null, null, cells, false, false, false, DE);
        assertEquals(4, all.size(), "shown unless asked for");
        List<Card> shown = KpiCards.build(List.of("Karten", "Umsatz"), List.of("heute", "Monat"), null, null, cells, false, false, true, DE);
        assertEquals(List.of("Karten Monat", "Umsatz heute"), shown.stream().map(Card::label).toList(), "zero is not negative");
    }

    @Test
    void aNegativeComparisonHidesNothing() {
        List<Card> cards = KpiCards.build(List.of("Karten"), List.of("heute", "gestern"), null, null, new Cell[][] { { cell(5), cell(-2) } }, false, true,
                true, DE);
        assertEquals(1, cards.size(), "only the value decides, not what it is compared with");
    }

    @Test
    void infoIsWhatDescribesRowAndColumn() {
        Cell[][] cells = { { cell(1), cell(2) }, { cell(3), cell(4) } };
        List<Card> cards = KpiCards.build(List.of("Karten", "Umsatz"), List.of("heute", "Monat"), Arrays.asList("Verkaufte Karten.", null),
                Arrays.asList(null, "Seit dem Ersten."), cells, false, false, false, DE);
        assertEquals("Verkaufte Karten.", cards.get(0).info());
        assertEquals("Verkaufte Karten. Seit dem Ersten.", cards.get(1).info());
        assertNull(cards.get(2).info(), "nothing described, no info");
        assertEquals("Seit dem Ersten.", cards.get(3).info());
        // transposed: the texts go with their labels
        List<Card> swapped = KpiCards.build(List.of("Karten", "Umsatz"), List.of("heute", "Monat"), Arrays.asList("Verkaufte Karten.", null),
                Arrays.asList(null, "Seit dem Ersten."), cells, true, false, false, DE);
        assertEquals("Monat Karten", swapped.get(2).label());
        assertEquals("Seit dem Ersten. Verkaufte Karten.", swapped.get(2).info());
    }

    @Test
    void smallChangesKeepOneDecimal() {
        assertEquals("+0,5" + NBSP + "%", KpiCards.formatChange(0.005, DE));
        assertEquals("-12" + NBSP + "%", KpiCards.formatChange(-0.123, DE));
    }

    @Test
    void labelsSkipBlankAndRepeatedParts() {
        assertEquals("Besucher", KpiCards.join("Besucher", " "));
        assertEquals("gestern", KpiCards.join("", "gestern"));
        assertEquals("Umsatz", KpiCards.join("Umsatz", "Umsatz"));
        // dynamic elements' tree markers ("*" global, "·" view-local) aren't part of a card's label
        assertEquals("Besucher gestern", KpiCards.join(DimensionMetadataUtil.DYNPREFIX + "Besucher", "*gestern"));
        assertEquals("Umsatz Jahr", KpiCards.join("Umsatz", DimensionMetadataUtil.SYNPREFIX + "Jahr"));
    }

    private static List<String> labels(String... labels) {
        return new ArrayList<>(List.of(labels));
    }

    @Test
    void oneRowIsLeftOutOfTheLabels() {
        // Live: one row (*Rechnung), the measures as columns
        List<String> rows = labels("*Rechnung");
        List<String> columns = labels("*Kartenanzahl", "*Umsatz brutto");
        KpiCards.dropSharedParts(rows, columns, false, false, true);
        List<Card> cards = KpiCards.build(rows, columns, new Cell[][] { { cell(10), cell(200) } }, false, false, DE);
        assertEquals(List.of("Kartenanzahl", "Umsatz brutto"), cards.stream().map(Card::label).toList());
    }

    @Test
    void oneColumnIsLeftOutOfTheLabels() {
        // #1 Key-Figures: the measures as rows, one column (Alle Events)
        List<String> rows = labels("*Kartenanzahl", "*Umsatz brutto");
        List<String> columns = labels("Alle Events");
        KpiCards.dropSharedParts(rows, columns, false, true, false);
        List<Card> cards = KpiCards.build(rows, columns, new Cell[][] { { cell(10) }, { cell(200) } }, false, false, DE);
        assertEquals(List.of("Kartenanzahl", "Umsatz brutto"), cards.stream().map(Card::label).toList());
    }

    @Test
    void aPairIsOneCardColumn() {
        List<String> rows = labels("Besucher", "Umsatz");
        List<String> columns = labels("gestern", "vorgestern");
        KpiCards.dropSharedParts(rows, columns, true, true, false);
        assertEquals(List.of("", ""), columns, "value and comparison make one card column");
        assertEquals(List.of("Besucher", "Umsatz"), rows);
    }

    @Test
    void oneCellKeepsTheMeasure() {
        List<String> rows = labels("*Rechnung");
        List<String> columns = labels("*Umsatz brutto");
        KpiCards.dropSharedParts(rows, columns, false, false, true);
        assertEquals(List.of(""), rows);
        assertEquals(List.of("*Umsatz brutto"), columns);
        rows = labels("*Umsatz brutto");
        columns = labels("Alle Events");
        KpiCards.dropSharedParts(rows, columns, false, true, false);
        assertEquals(List.of("*Umsatz brutto"), rows);
        assertEquals(List.of(""), columns);
    }

    @Test
    void severalRowsAndColumnsKeepBothParts() {
        List<String> rows = labels("Besucher", "Umsatz");
        List<String> columns = labels("gestern", "Monat");
        KpiCards.dropSharedParts(rows, columns, false, true, false);
        assertEquals(List.of("Besucher", "Umsatz"), rows);
        assertEquals(List.of("gestern", "Monat"), columns);
    }

    @Test
    void aSingleMeasureRowStays() {
        // WT Home: one widget per measure, the periods as value/comparison pairs in the columns
        List<String> rows = labels("*Kartenanzahl");
        List<String> columns = labels("*gestern", "*vorgestern", "*Monat", "*Vormonat", "*Jahr", "*Vorjahr");
        KpiCards.dropSharedParts(rows, columns, true, true, false);
        List<Card> cards = KpiCards.build(rows, columns,
                new Cell[][] { { cell(10), cell(8), cell(300), cell(250), cell(4000), cell(3000) } }, false, true, DE);
        assertEquals(List.of("Kartenanzahl gestern", "Kartenanzahl Monat", "Kartenanzahl Jahr"), cards.stream().map(Card::label).toList());
    }

    @Test
    void aSingleMeasureColumnStays() {
        List<String> rows = labels("gestern", "Monat");
        List<String> columns = labels("*Umsatz brutto");
        KpiCards.dropSharedParts(rows, columns, false, false, true);
        assertEquals(List.of("gestern", "Monat"), rows);
        assertEquals(List.of("*Umsatz brutto"), columns);
    }
}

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

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.proclos.colibriweb.olap.ElementLabel;

/**
 * The cards of a KPI widget ({@link Chart.ChartType#KPI}), computed from its View's cells.
 * <p>
 * Convention: one card per value cell; rows are the KPIs (measures), columns the periods. {@code swapAxes}
 * transposes that. With {@code pairs} (the widget's column count set to 2) columns come in pairs, a value and
 * its comparison (typically the same period one unit earlier): the comparison column is not shown as a card
 * but gives the value's trend, the change in percent. A card's label is its row label plus its column header, without
 * a part all cards share ({@link #dropSharedParts}); its info text what describes its row and its column (the
 * descriptions of their dynamic elements).
 */
public final class KpiCards {

    /** One card; {@code trend} is up, down, flat or null (no comparison); {@code info} explains the card, or is null. */
    public record Card(String label, String value, String trend, String trendText, String info) {
    }

    /** One View cell: its number and its text as the table shows it (View number format). */
    public record Cell(Double raw, String text) {
    }

    private KpiCards() {
    }

    /** Cards without info texts, negative values shown. */
    public static List<Card> build(List<String> rowLabels, List<String> columnLabels, Cell[][] cells, boolean swapAxes, boolean pairs, Locale locale) {
        return build(rowLabels, columnLabels, null, null, cells, swapAxes, pairs, false, locale);
    }

    /**
     * @param rowLabels one per row of {@code cells}
     * @param columnLabels one per column of {@code cells}
     * @param rowInfos what describes each row, or null
     * @param columnInfos what describes each column, or null
     * @param cells [row][column]
     * @param hideNegative a card whose value is below zero is left out (e.g. a day with more cancellations than sales)
     */
    public static List<Card> build(List<String> rowLabels, List<String> columnLabels, List<String> rowInfos, List<String> columnInfos, Cell[][] cells,
            boolean swapAxes, boolean pairs, boolean hideNegative, Locale locale) {
        if (swapAxes) {
            Cell[][] transposed = new Cell[columnLabels.size()][rowLabels.size()];
            for (int r = 0; r < rowLabels.size(); r++) {
                for (int c = 0; c < columnLabels.size(); c++) {
                    transposed[c][r] = cells[r][c];
                }
            }
            return build(columnLabels, rowLabels, columnInfos, rowInfos, transposed, false, pairs, hideNegative, locale);
        }
        List<Card> cards = new ArrayList<>();
        int step = pairs ? 2 : 1;
        for (int r = 0; r < rowLabels.size(); r++) {
            for (int c = 0; c < columnLabels.size(); c += step) {
                Cell value = cells[r][c];
                if (hideNegative && value != null && value.raw() != null && value.raw() < 0d) {
                    continue;
                }
                Cell comparison = pairs && c + 1 < columnLabels.size() ? cells[r][c + 1] : null;
                String text = value == null || value.text() == null || value.text().isBlank() ? "–" : value.text();
                String trend = null;
                String trendText = null;
                Double change = change(value, comparison);
                if (change != null) {
                    trend = change > 0 ? "up" : change < 0 ? "down" : "flat";
                    trendText = formatChange(change, locale);
                }
                String info = joinInfo(infoAt(rowInfos, r), infoAt(columnInfos, c));
                cards.add(new Card(join(rowLabels.get(r), columnLabels.get(c)), text, trend, trendText, info.isEmpty() ? null : info));
            }
        }
        return cards;
    }

    /**
     * Leaves out the label part every card would share, in place: the row label when there is one row, the column
     * header when there is one card column (with {@code pairs} two columns make one), but never the measure's name: a
     * single row or column of the measures dimension stays (WT Home: one widget per measure, the periods as columns, the
     * cards named "Kartenanzahl gestern"). With one row and one column, the part of the axis without the measures goes.
     * A shared part that isn't a measure says nothing about one card, whichever way the View is laid out and whatever the
     * element is ("Alle Events", "*Rechnung"); a widget that wants it says it in its title.
     */
    public static void dropSharedParts(List<String> rowLabels, List<String> columnLabels, boolean pairs, boolean measuresOnRows,
            boolean measuresOnColumns) {
        int cardColumns = pairs ? (columnLabels.size() + 1) / 2 : columnLabels.size();
        boolean oneRow = rowLabels.size() == 1;
        boolean oneColumn = cardColumns == 1;
        if (oneRow && oneColumn) {
            blank(measuresOnRows ? columnLabels : rowLabels);
            return;
        }
        if (oneRow && !measuresOnRows) {
            blank(rowLabels);
        }
        if (oneColumn && !measuresOnColumns) {
            blank(columnLabels);
        }
    }

    private static void blank(List<String> labels) {
        labels.replaceAll(label -> "");
    }

    /** Relative change of value against comparison, or null if there is nothing to compare against. */
    static Double change(Cell value, Cell comparison) {
        if (value == null || comparison == null || value.raw() == null || comparison.raw() == null || comparison.raw() == 0d) {
            return null;
        }
        return (value.raw() - comparison.raw()) / Math.abs(comparison.raw());
    }

    /** e.g. +6 %, -12 %, +0,5 % (one decimal below 10 %). */
    static String formatChange(double change, Locale locale) {
        DecimalFormat format = (DecimalFormat) NumberFormat.getPercentInstance(locale != null ? locale : Locale.getDefault());
        format.setMaximumFractionDigits(Math.abs(change) < 0.1 ? 1 : 0);
        format.setPositivePrefix("+" + format.getPositivePrefix());
        return format.format(change);
    }

    private static String infoAt(List<String> infos, int index) {
        return infos == null || index >= infos.size() ? null : infos.get(index);
    }

    /** Two info texts as one, each a sentence of its own; a text given twice is said once. */
    static String joinInfo(String first, String second) {
        String a = first == null ? "" : first.trim();
        String b = second == null ? "" : second.trim();
        if (a.isEmpty() || a.equals(b)) {
            return b;
        }
        return b.isEmpty() ? a : a + " " + b;
    }

    static String join(String first, String second) {
        String a = unmarked(first);
        String b = unmarked(second);
        if (a.isEmpty() || a.equals(b)) {
            return b;
        }
        return b.isEmpty() ? a : a + " " + b;
    }

    /**
     * A label part without the marker the element tree puts before dynamic elements' names ("*" global, "·"
     * view-local, see DimensionMetadataUtil): a card names what it shows, not how the element is built.
     */
    static String unmarked(String part) {
        return ElementLabel.unmarked(part);
    }
}

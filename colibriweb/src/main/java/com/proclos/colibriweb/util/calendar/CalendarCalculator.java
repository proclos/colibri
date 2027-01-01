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

package com.proclos.colibriweb.util.calendar;

import java.time.LocalDate;

public class CalendarCalculator {

    CalendarSelector startSelector;
    CalendarSelector endSelector;
    CalendarTimeItem offset;

    private LocalDate start;
    private LocalDate end;

    private Boolean valid = false;
    private boolean swapped = false;

    // ---------------------------------------------------------------
    // begin - constructors
    // ---------------------------------------------------------------
    public CalendarCalculator(CalendarSelector startSelector, CalendarSelector endSelector, CalendarTimeItem offset) {
        this.startSelector = startSelector;
        this.endSelector = endSelector;
        this.offset = offset;
    }

    /** The calendar the selectors count full periods with ({@link CalendarSelector#setCalendar}). */
    public void setCalendar(com.proclos.etl.components.calendar.CalendarModel calendar) {
        for (CalendarSelector selector : new CalendarSelector[] { startSelector, endSelector, offset }) {
            if (selector != null) {
                selector.setCalendar(calendar);
            }
        }
    }

    public LocalDate getStart() {
        return start;
    }

    public LocalDate getEnd() {
        return end;
    }

    public void fitDates() {
        if (start.isAfter(end)) {
            LocalDate tmp = start;
            start = end;
            end = tmp;
            swapped = true;
        } else {
            swapped = false;
        }
    }

    /** Calculates the span as of the current date. */
    public void calculate() {
        calculate(LocalDate.now());
    }

    /** Calculates the span as of {@code today} (tests fix the day with it). */
    public void calculate(LocalDate today) {
        if (startSelector != null && endSelector != null) {
            start = startSelector.calculateStart(offset, today);
            end = endSelector.calculateEnd(offset, today);
            if (completeDaysOnly()) {
                end = end.minusDays(1); // today is not complete yet
            }

            // each side made full on its own date first, then the order: "full 0 Years" back to "1 Day" back is the
            // current year until yesterday. Until 2026-11-30 the order came first, as in the old option classes, and that
            // span ended today; stored elements that relied on the swap were rewritten before the change.
            if (Boolean.TRUE.equals(startSelector.getFull())) {
                start = startSelector.applyFullBeforeOption(start, startSelector.getField(), today).getFirst();
            }
            if (Boolean.TRUE.equals(endSelector.getFull())) {
                end = endSelector.applyFullAfterOption(end, endSelector.getField(), today).getSecond();
            }

            fitDates();

            // --- set Valide-Flag -------------------
            valid = true;
        }
    }

    /**
     * "Full" on a day count means complete days (2026-11-30): a start of N full days back with an end of today
     * is the N days up to yesterday, e.g. "last full 7 Days" = 23.11.-29.11. on 30.11. Before, full had no effect on
     * days and "last 7 Days - today" was 8 days (both ends counted). Only with an end of today (0, not a full year,
     * month or week); a full 0 days is today.
     */
    boolean completeDaysOnly() {
        return startSelector instanceof CalendarTimeItem start && Boolean.TRUE.equals(start.getFull()) && start.getValue() > 0
                && CalendarTimeItem.unitName(start.getField()).equals("Day") && endSelector instanceof CalendarTimeItem end
                && end.getValue() == 0 && !(Boolean.TRUE.equals(end.getFull()) && !CalendarTimeItem.unitName(end.getField()).equals("Day"));
    }

    /**
     * The span's name: "D[last 7 Days - today]", "D[current Year - today] (today -1 Day)"; one side when both read the
     * same ("D[today]"). A dynamic start names its direction from the start's side, a dynamic end from the end's (see
     * {@link CalendarTimeItem#getName(boolean)}); a shift of today is named in brackets after the span (until
     * 2026-11-30 it was not named at all).
     */
    public String getName() {
        String prefix = startSelector.isDynamic() || endSelector.isDynamic() ? "D" : "";
        String startName = sideName(startSelector, false);
        String endName = completeDaysOnly() ? startName : sideName(endSelector, true); // "D[last full 7 Days]"
        String span = startName.equals(endName) ? "[" + startName + "]" : "[" + startName + " - " + endName + "]";
        String shift = (startSelector.isDynamic() || endSelector.isDynamic()) && offset != null ? offset.getShiftName() : null;
        return prefix + span + (shift != null ? " (" + shift + ")" : "");
    }

    private static String sideName(CalendarSelector selector, boolean end) {
        return selector instanceof CalendarTimeItem item ? item.getName(end) : selector.getName();
    }

    public boolean isValid() {
        return valid;
    }

    public boolean isSwapped() {
        return swapped;
    }
}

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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.proclos.etl.components.calendar.CalendarModel;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelDescriptor;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

public class DimensionTimeUtil {

    public static Tuple<String, String> getElementTimeSpan(IElement element) {
        IElement startElement = element;
        IElement endElement = element;
        while (startElement.getChildCount() > 0) {
            List<IElement> childList = Arrays.asList(startElement.getChildren());
            Collections.sort(childList, (o1, o2) -> Integer.valueOf(o1.getPosition()).compareTo(o2.getPosition()));
            startElement = childList.get(0);
        }
        while (endElement.getChildCount() > 0) {
            List<IElement> childList = Arrays.asList(endElement.getChildren());
            Collections.sort(childList, (o1, o2) -> Integer.valueOf(o1.getPosition()).compareTo(o2.getPosition()));
            endElement = childList.get(childList.size() - 1);
        }
        return new Tuple<>(startElement.getName(), endElement.getName());
    }

    public static Tuple<LocalDate, LocalDate> getDimensionDateRange(OlapTimeUtil timeUtil, IElement rootElement) {
        IAttribute isoAttribute = timeUtil.getOlapDimension().getAttributeByName("iso");
        if (isoAttribute != null) {
            IElement[] leaves = timeUtil.getOlapDimension().getBasesElements();
            LocalDate minDate = LocalDate.MAX;
            LocalDate maxDate = LocalDate.MIN;
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
            for (IElement leaf : leaves) {
                try {
                    LocalDate date = LocalDate.parse(leaf.getAttributeValue(isoAttribute).toString(), formatter);
                    if (date.isBefore(minDate)) {
                        minDate = date;
                    }
                    if (date.isAfter(maxDate)) {
                        maxDate = date;
                    }
                } catch (Exception e) {
                    // Ignore parsing errors
                }
            }
            return new Tuple<>(minDate, maxDate);
        } else {
            // the dates the base elements' names stand for: all of them, not the first and last leaf of one root (a calendar
            // with its years newest first, or one with several roots, gave a wrong range: Billing_All until 2026-12-03)
            CalendarModel calendar = timeUtil.getCalendar();
            LevelDescriptor level = timeUtil.getMaxAvailableLevel();
            LocalDate minDate = null;
            LocalDate maxDate = null;
            for (IElement leaf : timeUtil.getOlapDimension().getBasesElements()) {
                LocalDate date = calendar.dateOf(level, leaf.getName()).orElse(null);
                if (date != null) {
                    minDate = minDate == null || date.isBefore(minDate) ? date : minDate;
                    maxDate = maxDate == null || date.isAfter(maxDate) ? date : maxDate;
                }
            }
            if (minDate == null) {
                return new Tuple<>(LocalDate.MIN, LocalDate.MIN);
            }
            CalendarModel.Unit unit = switch (level.getName()) {
                case years -> CalendarModel.Unit.YEARS;
                case halfyears -> CalendarModel.Unit.HALFYEARS;
                case quarters -> CalendarModel.Unit.QUARTERS;
                case months -> CalendarModel.Unit.MONTHS;
                case weeks -> CalendarModel.Unit.WEEKS;
                default -> CalendarModel.Unit.DAYS;
            };
            return new Tuple<>(minDate, calendar.period(unit, maxDate).last()); // the last element's last day
        }
    }

}

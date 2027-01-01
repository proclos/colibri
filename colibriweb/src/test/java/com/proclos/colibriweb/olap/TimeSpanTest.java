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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IElement;

class TimeSpanTest {

	private static final LocalDate MONDAY = LocalDate.of(2026, 12, 14);

	private static List<String> span(int days, LocalDate lastDay, Set<LocalDate> missing) {
		return OlapTimeUtil.elementsBetween(MONDAY, MONDAY.plusDays(days), lastDay, d -> missing.contains(d) ? null : d.toString().substring(8)).keySet().stream().toList();
	}

	/** A dimension with the days that have data: the span ended at the first gap. */
	@Test
	void aMissingDayDoesNotEndTheSpan() {
		assertEquals(List.of("14", "15", "17", "18"), span(4, MONDAY.plusYears(1), Set.of(MONDAY.plusDays(2))));
		assertEquals(List.of("15"), span(1, MONDAY.plusYears(1), Set.of(MONDAY)));
		assertEquals(List.of("14"), span(0, MONDAY.plusYears(1), Set.of()));
		assertEquals(List.of("14", "15"), span(4, MONDAY.plusDays(1), Set.of(MONDAY.plusDays(2)))); // past the calendar
	}

	private static class Node {
		final IElement element;
		Node parent;
		IElement[] children = {};

		Node(String name) {
			element = (IElement) Proxy.newProxyInstance(IElement.class.getClassLoader(), new Class<?>[] { IElement.class }, (proxy, method, args) -> switch (method.getName()) {
				case "getName", "toString" -> name;
				case "getChildren" -> children;
				case "getParents" -> parent != null ? new IElement[] { parent.element } : new IElement[0];
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> null;
			});
		}
	}

	@Test
	void aDayWithoutAMonthStaysBesideTheWholeMonth() {
		Node month = new Node("2026-12");
		Node first = new Node("1");
		Node second = new Node("2");
		Node single = new Node("extra");
		first.parent = month;
		second.parent = month;
		month.children = new IElement[] { first.element, second.element };
		Set<IElement> days = new LinkedHashSet<>(List.of(first.element, second.element, single.element));
		assertEquals("[2026-12, extra]", OlapTimeUtil.compressElements(1, days).toString());
		assertEquals("[2026-12, extra]", OlapTimeUtil.compressElements(3, days).toString());
	}

	/** Both directions end yesterday: an event on sale from 1 December has 19 days of sales on the 20th, and so has the one it is compared with. */
	@Test
	void aComparisonEndsYesterday() {
		LocalDate today = LocalDate.of(2026, 12, 20);
		LocalDate start = LocalDate.of(2026, 12, 1);
		assertEquals(today.minusDays(1), start.plusDays(TimeCompareElement.daysToYesterday(start, today)));
		LocalDate former = LocalDate.of(2025, 10, 1);
		assertEquals(LocalDate.of(2025, 10, 19), former.plusDays(TimeCompareElement.daysToYesterday(start, today)));
		assertEquals(0L, TimeCompareElement.daysToYesterday(today.minusDays(1), today));
		assertNull(TimeCompareElement.daysToYesterday(today, today));
		LocalDate end = LocalDate.of(2027, 3, 1);
		assertEquals(today.minusDays(1), end.minusDays(TimeCompareElement.daysFromYesterday(end, today)));
		assertEquals(1L, TimeCompareElement.daysFromYesterday(today, today));
		assertNull(TimeCompareElement.daysFromYesterday(today.minusDays(1), today));
	}

	@Test
	void anEventWithoutAReadableDateIsLeftOut() {
		assertEquals(MONDAY, TimeCompareElement.dateOf(" 14.12.2026", "dd.MM.yyyy"));
		assertNull(TimeCompareElement.dateOf("", "dd.MM.yyyy"));
		assertNull(TimeCompareElement.dateOf(null, "dd.MM.yyyy"));
		assertNull(TimeCompareElement.dateOf("soon", "dd.MM.yyyy"));
	}
}

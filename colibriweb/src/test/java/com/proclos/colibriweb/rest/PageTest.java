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
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class PageTest {

    private static final List<Integer> ITEMS = IntStream.range(0, 250).boxed().toList();

    @Test
    void offsetAndLimitRules() {
        assertEquals(0, Page.offset(null));
        assertEquals(0, Page.offset(-5));
        assertEquals(7, Page.offset(7));
        assertEquals(Page.DEFAULT_LIMIT, Page.limit(null));
        assertEquals(1, Page.limit(0));
        assertEquals(Page.MAX_LIMIT, Page.limit(1_000_000));
        assertEquals(1000, Page.limit(null, 1000, 10000));
    }

    @Test
    void slices() {
        Page<Integer> page = Page.slice(ITEMS, 240, null, i -> i);
        assertEquals(250, page.total);
        assertEquals(240, page.offset);
        assertEquals(Page.DEFAULT_LIMIT, page.limit);
        assertEquals(List.of(240, 241, 242, 243, 244, 245, 246, 247, 248, 249), page.items);

        page = Page.slice(ITEMS, null, 2, i -> i);
        assertEquals(List.of(0, 1), page.items);

        page = Page.slice(ITEMS, 300, 10, i -> i);
        assertEquals(250, page.total);
        assertEquals(List.of(), page.items);
    }
}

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

import java.util.List;
import java.util.function.Function;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A page of a list in the ETL, OLAP and PAD APIs: the total count (after filters and access, before paging), the
 * offset and limit that were applied, and the items of the page. Every list of these APIs that can grow answers one.
 * One rule for all: offset at least 0 (default 0), limit between 1 and a maximum (default and maximum per list,
 * usually 100 and 1000).
 */
@Schema(name = "Page", description = "A page of a list: the total count (after filters, before paging), the offset and limit applied, and the items of the page.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Page<T> {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    public long total;
    public int offset;
    public int limit;
    public List<T> items;

    public static <T> Page<T> of(long total, int offset, int limit, List<T> items) {
        Page<T> page = new Page<>();
        page.total = total;
        page.offset = offset;
        page.limit = limit;
        page.items = items;
        return page;
    }

    /** The offset to apply: the caller's, at least 0; 0 without one. */
    public static int offset(Integer offset) {
        return offset != null ? Math.max(0, offset) : 0;
    }

    /** The limit to apply: the caller's, between 1 and {@code max}; {@code defaultLimit} without one. */
    public static int limit(Integer limit, int defaultLimit, int max) {
        return limit != null ? Math.min(Math.max(1, limit), max) : defaultLimit;
    }

    public static int limit(Integer limit) {
        return limit(limit, DEFAULT_LIMIT, MAX_LIMIT);
    }

    /** A page cut from a list that is already complete in memory (filtered by access, for example). */
    public static <E, T> Page<T> slice(List<E> all, Integer offset, Integer limit, Function<E, T> mapper) {
        int first = offset(offset);
        int max = limit(limit);
        return of(all.size(), first, max, all.stream().skip(first).limit(max).map(mapper).toList());
    }
}

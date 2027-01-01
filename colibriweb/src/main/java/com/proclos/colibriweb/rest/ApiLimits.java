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

import org.eclipse.microprofile.config.ConfigProvider;

/**
 * The limits of the data reads of the ETL, OLAP and PAD APIs, one setting each ({@code colibri.api.limits.*}). The rule
 * they serve: a read whose answer is built in memory has a cap (an answer above it is cut, {@code truncated: true});
 * a streamed read has none, only the caller's own {@code limit}. Every data read answers {@code count} and
 * {@code truncated}. The client API ({@code /api/client/v1}) keeps its own limits (external contract).
 */
public final class ApiLimits {

    /** ETL data reads: up to this many rows (offset + lines) built in memory, more (or all) streamed. */
    public static final String INLINE_ROWS = "colibri.api.limits.inlineRows";
    /** OLAP view reads ({@code /data/views/{id}}, {@code /data/query}): at most this many rows (built in memory). */
    public static final String VIEW_ROWS = "colibri.api.limits.viewRows";
    /** OLAP element browser ({@code /dimensions/{id}/elements}): at most this many elements per level. */
    public static final String BROWSE_ELEMENTS = "colibri.api.limits.browseElements";
    /**
     * A layout submitted through the API (ad-hoc query, saving a view): at most this many selected elements over all
     * axes. An ad-hoc query with 138,000 ran dev out of memory (2026-10-19); hand-made selections reach about 50,000.
     */
    public static final String SELECTED_ELEMENTS = "colibri.api.limits.selectedElements";

    private ApiLimits() {
    }

    public static int inlineRows() {
        return get(INLINE_ROWS, 10_000);
    }

    public static int viewRows() {
        return get(VIEW_ROWS, 10_000);
    }

    public static int browseElements() {
        return get(BROWSE_ELEMENTS, 5_000);
    }

    public static int selectedElements() {
        return get(SELECTED_ELEMENTS, 100_000);
    }

    private static int get(String key, int fallback) {
        try {
            return ConfigProvider.getConfig().getOptionalValue(key, Integer.class).filter(v -> v > 0).orElse(fallback);
        } catch (IllegalStateException e) { // no config (plain unit tests)
            return fallback;
        }
    }
}

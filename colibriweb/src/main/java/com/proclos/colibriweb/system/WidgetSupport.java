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

package com.proclos.colibriweb.system;

import java.text.MessageFormat;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;

import com.proclos.colibriweb.extension.PageTheme;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * EL helpers of the dashboard widgets' tag files ({@code colibri:} tags in /WEB-INF/tags/colibri: icon, info, KPI card,
 * event list, ranking): what a tag file can't express in markup alone. Neutral without a page theme
 * ({@link PageTheme}).
 */
@Named("widgetSupport")
@ApplicationScoped
public class WidgetSupport {

    @Inject
    PageTheme theme;

    /** href for {@code <use>}: the theme's icon for an icon name ({@link PageTheme#iconHref(String)}). */
    public String icon(String name) {
        return theme.iconHref(name);
    }

    /**
     * The line that tells the state of a dashboard's data ("Datenstand: 25.08.2026, 00:00 Uhr"): the theme's text
     * {@code text.dashboard.dataState}, a {@link MessageFormat} pattern with the time as {@code {0}}, in the server's
     * time zone; for a Live dashboard {@code text.dashboard.dataState.live} if the theme has it. The cubes of the
     * nightly run hold the data up to the midnight before it, which a theme can say with a fixed time in its pattern;
     * Live's are written all day. Null without a time, so the line isn't rendered.
     */
    public String dataState(Instant state, boolean live) {
        if (state == null) {
            return null;
        }
        String pattern = theme.text("dashboard.dataState", "Data as of {0,date,yyyy-MM-dd HH:mm}");
        if (live) {
            pattern = theme.text("dashboard.dataState.live", pattern);
        }
        return new MessageFormat(pattern, Locale.ROOT).format(new Object[] { Date.from(state) });
    }

    /**
     * PrimeIcons class for an icon name, used by {@code colibri:icon} outside the customer shell (no kit sprite
     * there): the names the widgets use, else a neutral dot.
     */
    public String primeIcon(String name) {
        return "pi " + PRIME_ICONS.getOrDefault(name, "pi-circle-fill");
    }

    private static final java.util.Map<String, String> PRIME_ICONS = java.util.Map.of(
            "trend-up", "pi-caret-up",
            "info", "pi-info-circle",
            "chevron-down", "pi-chevron-down",
            "close", "pi-times-circle",
            "sort", "pi-sort");
}

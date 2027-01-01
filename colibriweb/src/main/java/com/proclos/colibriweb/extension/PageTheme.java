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

package com.proclos.colibriweb.extension;

/**
 * What a customer look may change in pages and components that core shares with the portal (the dashboard
 * widgets, the view table, the widget tags): texts, icons, chart colours, the dynamic-element marker. Every
 * method answers for the current request: a theme applies only on its own pages (the portal's), elsewhere it gives
 * the neutral answer. Provided by the scope {@code portal} ({@code PortalTheme}); without it {@link NoPageTheme}:
 * neutral everywhere. Pages reach it as {@code #{pageTheme}} ({@code system.PageThemes}).
 */
public interface PageTheme {

	/** The widgets' class prefix without a theme: {@code css/widgets-default-skin.css} styles it. */
	String NEUTRAL_CLASS_PREFIX = "cw-";

	/** The page is rendered with the theme's own shell (its CSS, icon sprite and scripts are on the page). */
	boolean isShellActive();

	/** A fixed text of a shared template in the theme's wording, else {@code fallback}. */
	String text(String key, String fallback);

	/** {@code href} of the theme's icon for an icon name (for an SVG {@code <use>}); null without an icon sprite. */
	String iconHref(String name);

	/** Chart.js series colours; null: the charts' default palette. */
	String[] chartPalette();

	/** A chart with one series takes the palette's first colour instead of its column's. */
	boolean singleSeriesFirstColour();

	/**
	 * Prefix of the dashboard widgets' BEM classes, custom properties and data attributes ({@code colibri:} tags):
	 * {@code <prefix>kpi-card}, {@code --<prefix>progress-value}. A theme whose design kit styles the widgets names its
	 * kit's prefix; else {@link #NEUTRAL_CLASS_PREFIX}.
	 */
	String classPrefix();

	/** Labels leave out the marker before a dynamic element's name ("*", "·"). */
	boolean hidesDynamicMarker();
}

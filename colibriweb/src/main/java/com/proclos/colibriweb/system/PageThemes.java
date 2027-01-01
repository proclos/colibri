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

import java.util.function.Supplier;

import com.proclos.colibriweb.extension.Extensions;
import com.proclos.colibriweb.extension.PageTheme;

import io.quarkus.arc.Arc;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * The page theme ({@link PageTheme}) for the shared pages, as {@code #{pageTheme}} ({@code shellActive},
 * {@code text(key, fallback)}), and for code outside CDI (charts, labels, the dashboard's worker threads) through the
 * static methods. Without the scope {@code portal} everything is neutral.
 */
@Named("pageTheme")
@ApplicationScoped
public class PageThemes {

	@Inject
	PageTheme theme;

	public boolean isShellActive() {
		return theme.isShellActive();
	}

	public String text(String key, String fallback) {
		return theme.text(key, fallback);
	}

	public String iconHref(String name) {
		return theme.iconHref(name);
	}

	/** The widgets' class prefix on this request ({@link PageTheme#classPrefix()}). */
	public String getClassPrefix() {
		return theme.classPrefix();
	}

	/** A text of the current request's theme ({@link #text}); the fallback outside the application. Static: charts are built outside CDI. */
	public static String currentText(String key, String fallback) {
		return Arc.container() == null ? fallback : Extensions.pageTheme().text(key, fallback);
	}

	/** Chart.js series colours of the current request; null: the default palette. Static: charts are built outside CDI. */
	public static String[] currentChartPalette() {
		return Arc.container() == null ? null : Extensions.pageTheme().chartPalette();
	}

	/** Whether a chart with one series takes the palette's first colour on the current request. */
	public static boolean currentSingleSeriesFirstColour() {
		return Arc.container() != null && Extensions.pageTheme().singleSeriesFirstColour();
	}

	/**
	 * Whether labels leave out the marker before a dynamic element's name on the current request (see
	 * {@code ElementLabel}); on a worker thread what the request handed over ({@link #withHiddenDynamicMarker}).
	 */
	public static boolean currentHidesDynamicMarker() {
		Boolean handedOver = HIDE_DYNAMIC_MARKER.get();
		if (handedOver != null) {
			return handedOver;
		}
		if (Arc.container() == null) { // outside the application, e.g. a unit test of a label
			return false;
		}
		return Extensions.pageTheme().hidesDynamicMarker();
	}

	/** {@link #currentHidesDynamicMarker()} of the request, for the worker threads that calculate its widgets. */
	private static final ThreadLocal<Boolean> HIDE_DYNAMIC_MARKER = new ThreadLocal<>();

	/**
	 * Runs {@code work} (on a worker thread, which has no page) with the request's {@code hide} (taken on the request
	 * thread with {@link #currentHidesDynamicMarker()}), so the labels it builds are those of the page.
	 */
	public static <T> T withHiddenDynamicMarker(boolean hide, Supplier<T> work) {
		Boolean before = HIDE_DYNAMIC_MARKER.get();
		HIDE_DYNAMIC_MARKER.set(hide);
		try {
			return work.get();
		} finally {
			if (before == null) {
				HIDE_DYNAMIC_MARKER.remove();
			} else {
				HIDE_DYNAMIC_MARKER.set(before);
			}
		}
	}
}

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

import io.quarkus.arc.DefaultBean;
import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.ApplicationScoped;

/** {@link PageTheme} where no scope provides a theme: the shared pages look and read as they are written. */
@DefaultBean
@Unremovable // looked up through Extensions, which ArC can't see
@ApplicationScoped
public class NoPageTheme implements PageTheme {

	@Override
	public boolean isShellActive() {
		return false;
	}

	@Override
	public String text(String key, String fallback) {
		return fallback;
	}

	@Override
	public String iconHref(String name) {
		return null;
	}

	@Override
	public String[] chartPalette() {
		return null;
	}

	@Override
	public boolean singleSeriesFirstColour() {
		return false;
	}

	@Override
	public String classPrefix() {
		return NEUTRAL_CLASS_PREFIX;
	}

	@Override
	public boolean hidesDynamicMarker() {
		return false;
	}
}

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

package com.proclos.colibriweb.entity.olap;

import java.util.Locale;

public enum RowSumMode {
    NONE, TOP, BOTTOM;

    public String getIcon() {
        switch (this) {
        case TOP:
            return "vertical_align_top";
        case BOTTOM:
            return "vertical_align_bottom";
        case NONE:
        default:
            return "functions";
        }
    }

    public RowSumMode next() {
        switch (this) {
        case NONE:
            return TOP;
        case TOP:
            return BOTTOM;
        case BOTTOM:
        default:
            return NONE;
        }
    }

    public static RowSumMode fromXmlValue(String value) {
        if (value == null || value.isBlank()) {
            return NONE;
        }
        if ("true".equalsIgnoreCase(value)) {
            return BOTTOM;
        }
        if ("false".equalsIgnoreCase(value)) {
            return NONE;
        }
        return RowSumMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
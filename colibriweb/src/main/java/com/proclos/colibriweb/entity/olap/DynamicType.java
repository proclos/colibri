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

public enum DynamicType {
    FILTER, EXPLICIT, TIME, TIMECOMPARE, COMPOSITION, ALL_THE_REST,
    /** The elements ranked by a value of the cube: ABC classes, top N, top share, a condition (olap/RankingDefinition). */
    RANKING;

    public String getLabel() {
        switch (this) {
            case FILTER:
                return "Filter Compilation";
            case EXPLICIT:
                return "Element Selection";
            case TIME:
                return "Timespan";
            case TIMECOMPARE:
                return "Time Comparison";
            case ALL_THE_REST:
                return "'All the Rest'";
            case COMPOSITION:
                return "Composition";
            case RANKING:
                return "Ranking";
            default:
                return "";
        }
    }

    public boolean isBasic() {
        switch (this) {
            case COMPOSITION: // fallthrough
            case ALL_THE_REST:
                return false;
            default:
                return true;
        }
    }
}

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

package com.proclos.colibriweb.modules.etl;

/**
 * The wall clock of an ended execution against the time in its details (both in microseconds, the unit of
 * {@code ExecutionDetail.runtime}), for the line above the details (messagesPanel.xhtml). The details are busy time per
 * component (etlcore's ExecutionTimer): work that ran in parallel counts in full, so their sum can exceed the wall clock;
 * time no component was charged (job set-up, waiting) is the rest.
 */
public record ExecutionDetailSummary(Long executionId, long wallMicros, long detailMicros) {

	public long notAttributedMicros() {
		return Math.max(0, wallMicros - detailMicros);
	}

	public boolean exceedsWall() {
		return detailMicros > wallMicros;
	}
}

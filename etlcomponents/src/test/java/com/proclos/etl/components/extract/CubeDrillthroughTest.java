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

package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.persistence.DrillthroughProvider;

/** What a Cube extract asks of a drill-through; what the provider makes of it: DrillthroughTimeoutTest of etlcore. */
class CubeDrillthroughTest {

	@Test
	void aLoadNeedsAllShardsAPreviewDoesNot() {
		DrillthroughProvider load = CubeExtract.drillthroughProvider(null, Map.of(), 0);
		assertTrue(load.isAllShardsRequired());
		assertEquals(3600, load.getTimeout());
		DrillthroughProvider preview = CubeExtract.drillthroughProvider(null, Map.of(), 100);
		assertFalse(preview.isAllShardsRequired());
		assertEquals(60, preview.getTimeout());
	}
}

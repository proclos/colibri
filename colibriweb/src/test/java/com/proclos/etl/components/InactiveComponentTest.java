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

package com.proclos.etl.components;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;

/** A type with status="inactive" in component.xml is not offered for new components, but stored ones still find it. */
class InactiveComponentTest {

	@Test
	void anInactiveTypeIsFoundByNameButNotListed() {
		ComponentDescriptor saped = ComponentFactory.getInstance().getComponentDescriptor("SAPED", "connections");
		assertNotNull(saped);
		assertTrue(saped.isInactive());
		var offered = ComponentFactory.getInstance().getComponentDescriptors("connections").stream().map(ComponentDescriptor::getName).toList();
		assertFalse(offered.contains("SAPED"));
		assertTrue(offered.contains("MQ"));
	}
}

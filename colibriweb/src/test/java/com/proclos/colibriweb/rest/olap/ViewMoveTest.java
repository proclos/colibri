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

package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;

/** The layout part of moving a View to another connection (PUT /api/olap/views/{id} with connectionId). */
class ViewMoveTest {

    private static Connection connection(String name) {
        Connection c = new Connection();
        c.setName(name);
        return c;
    }

    private static ManagedDimension dimension(Connection c, String name) {
        ManagedDimension md = new ManagedDimension();
        md.setName(name);
        md.setConnection(c);
        c.getDimensions().add(md);
        return md;
    }

    private static void synthetic(ManagedDimension md, String name) {
        ManagedAttribute a = new ManagedAttribute();
        a.setName(name);
        a.setDimension(md);
        md.getSyntheticAttributes().add(a);
    }

    private static void global(ManagedDimension md, String name) {
        DynamicElement de = new DynamicElement();
        de.setName(name);
        de.setDimension(md);
        md.getDynamicElements().add(de);
    }

    private static AxisDimension axis(String dimension, String... firstSegments) {
        AxisDimension ad = new AxisDimension();
        ad.dimension = dimension;
        ad.selectedElements = new ArrayList<>();
        for (String s : firstSegments) {
            SelectedElement se = new SelectedElement();
            se.path = new ArrayList<>(List.of(s));
            ad.selectedElements.add(se);
        }
        return ad;
    }

    @Test
    void dimensionsTheNewCubeLacksAreLeftOutAndNoted() {
        ViewLayout layout = new ViewLayout();
        layout.rows = new ArrayList<>(List.of(axis("Customer")));
        layout.filters = new ArrayList<>(List.of(axis("Warehouse"), axis("Product group"), axis("Product")));
        List<String> notes = new ArrayList<>();
        ViewMove.leaveOut(layout, Set.of("Customer", "Product group"), "cube Stock", notes);
        assertEquals(List.of("Product group"), layout.filters.stream().map(a -> a.dimension).toList());
        assertEquals(1, layout.rows.size());
        assertEquals(List.of("dimension Warehouse: not in cube Stock, left out", "dimension Product: not in cube Stock, left out"), notes);
    }

    @Test
    void aSyntheticAttributeMustBeOnTheNewConnectionItsIdIsFoundAgain() {
        Connection old = connection("Sales");
        synthetic(dimension(old, "Customer"), "Name-City-Country");
        Connection bare = connection("Capacity");
        dimension(bare, "Customer");
        Connection cloned = connection("Capacity");
        synthetic(dimension(cloned, "Customer"), "Name-City-Country");

        AxisDimension shown = axis("Customer");
        shown.attribute = "Name-City-Country";
        shown.attributeId = 4711L;
        AxisDimension plain = axis("Event");
        plain.attribute = "Name"; // an OLAP attribute: no check
        ViewLayout layout = new ViewLayout();
        layout.rows = new ArrayList<>(List.of(shown, plain));

        assertEquals(List.of("Customer/Name-City-Country"), ViewMove.missingSyntheticAttributes(layout, old, bare));
        assertNull(shown.attributeId);
        shown.attributeId = 4711L;
        assertTrue(ViewMove.missingSyntheticAttributes(layout, old, cloned).isEmpty());
        assertNull(shown.attributeId);
    }

    @Test
    void aGlobalDynamicElementMustBeOnTheNewConnectionStaleOnesAndTheViewsOwnDoNotCount() {
        Connection old = connection("Sales");
        global(dimension(old, "Product group"), "Main groups");
        dimension(old, "Order date");
        Connection bare = connection("Capacity");
        dimension(bare, "Product group");
        dimension(bare, "Order date");
        Connection cloned = connection("Capacity");
        global(dimension(cloned, "Product group"), "Main groups");

        ViewLayout layout = new ViewLayout();
        layout.filters = new ArrayList<>(List.of(axis("Product group", "*Main groups", "All groups"),
                axis("Order date", "*gone long ago", "·mine")));

        assertEquals(List.of("Product group/*Main groups"), ViewMove.missingGlobalDynamicElements(layout, old, bare, 7L));
        assertTrue(ViewMove.missingGlobalDynamicElements(layout, old, cloned, 7L).isEmpty());
    }
}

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;

import org.junit.jupiter.api.Test;

/** The widgets of a building block (one View) take the height of the leftmost one, if it has one. */
class BlockHeightTest {

    private static ChartViewSetting widget(DashboardView view, int height) {
        ChartViewSetting setting = new ChartViewSetting();
        setting.setView(view);
        setting.setHeight(height);
        setting.setWidth(0);
        view.getCharts().add(setting);
        return setting;
    }

    @Test
    void widgetsRightOfOneWithAHeightTakeIt() {
        DashboardView view = new DashboardView();
        ChartViewSetting left = widget(view, 380);
        ChartViewSetting right = widget(view, 400);
        assertFalse(left.isHeightInherited());
        assertTrue(right.isHeightInherited());
        assertEquals(380, right.getEffectiveHeight());
        assertEquals(400, right.getHeight(), "its own height is kept");
        assertEquals("--viewHeight:380px;", right.getPanelStyle());
        assertTrue(left.isBlockAligned());
        assertTrue(right.isBlockAligned());
    }

    @Test
    void withoutAHeightOnTheLeftEveryWidgetIsOnItsOwn() {
        DashboardView view = new DashboardView();
        ChartViewSetting left = widget(view, 0);
        ChartViewSetting right = widget(view, 400);
        assertFalse(right.isHeightInherited());
        assertEquals(400, right.getEffectiveHeight());
        assertTrue(left.isAutoHeight());
        assertFalse(right.isAutoHeight());
        assertFalse(left.isBlockAligned());
    }

    @Test
    void aFollowerWithoutAHeightIsNotSizedToTheWindowAnyMore() {
        DashboardView view = new DashboardView();
        widget(view, 300);
        ChartViewSetting right = widget(view, 0);
        assertFalse(right.isAutoHeight(), "it has the block's height");
    }

    @Test
    void theOwnHeightCountsAgainOnTheLeft() {
        DashboardView view = new DashboardView();
        widget(view, 380);
        ChartViewSetting right = widget(view, 400);
        Collections.swap(view.getCharts(), 0, 1); // "move left"
        assertFalse(right.isHeightInherited());
        assertEquals(400, right.getEffectiveHeight());
        assertEquals(400, view.getCharts().get(1).getEffectiveHeight());
    }

    @Test
    void aWidgetAloneIsNoBlock() {
        DashboardView view = new DashboardView();
        ChartViewSetting only = widget(view, 300);
        assertFalse(only.isBlockAligned());
        assertFalse(new ChartViewSetting().isHeightInherited(), "no view, no block");
    }
}

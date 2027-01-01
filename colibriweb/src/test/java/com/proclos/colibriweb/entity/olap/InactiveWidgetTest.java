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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A presented dashboard leaves out a View whose widgets are all inactive. */
class InactiveWidgetTest {

    private static ChartViewSetting widget(DashboardView view, Boolean active) {
        ChartViewSetting setting = new ChartViewSetting();
        setting.setView(view);
        setting.setActive(active);
        view.getCharts().add(setting);
        return setting;
    }

    @Test
    void aViewWithOnlyInactiveWidgetsIsNotShown() {
        DashboardView view = new DashboardView();
        widget(view, false);
        widget(view, false);
        assertFalse(view.hasActiveCharts());
    }

    @Test
    void oneActiveWidgetShowsTheView() {
        DashboardView view = new DashboardView();
        widget(view, false);
        widget(view, true);
        assertTrue(view.hasActiveCharts());
    }

    @Test
    void aWidgetWithoutTheFlagIsActive() {
        DashboardView view = new DashboardView();
        widget(view, null);
        assertTrue(view.hasActiveCharts(), "the import reads a missing attribute as active, too");
    }

    @Test
    void aViewWithoutWidgetsIsNotShown() {
        assertFalse(new DashboardView().hasActiveCharts());
    }
}

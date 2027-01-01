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

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.etl.core.util.XMLUtil;

/**
 * A View imported from XML keeps the whole imported element as its stored XML (Layout.fromXml), including the
 * access, charts and dynamic elements that the export writes from the entities. The export must not append those to
 * the stored copies: before, every export and import of a dashboard added one more block of each, and the import
 * then read the first, oldest one.
 */
class DashboardViewXmlTest {

    /** The layout part of a view, as an import stores it: with stale blocks of an earlier export. */
    private static final String IMPORTED = """
            <view name="V1" type="Cube" viewType="NORMAL">
              <columns><dimension name="Time"><e active="true">2026</e></dimension></columns>
              <access><group name="stale" /></access>
              <charts><chart id="1" chartType="9" /></charts>
              <dynamicElements><dynamicElement name="stale" /></dynamicElements>
              <access />
              <charts><chart id="2" chartType="9" /></charts>
            </view>
            """;

    private static DashboardView view() {
        Connection connection = new Connection();
        connection.setName("Sales");
        DashboardView view = new DashboardView();
        view.setName("V1");
        view.setType("Cube");
        view.setConnection(connection);
        view.setViewType(DashboardView.DashboardViewType.NORMAL);
        view.setComponentXML(IMPORTED);

        ChartViewSetting chart = new ChartViewSetting();
        chart.setChartType(Chart.ChartType.KPI.getIndex());
        chart.setView(view);
        view.getCharts().add(chart);

        ManagedDimension dimension = new ManagedDimension();
        dimension.setName("Time");
        DynamicElement local = new DynamicElement();
        local.setName("yesterday");
        local.setType(DynamicType.TIME);
        local.setDimension(dimension);
        local.setView(view);
        view.getDynamicElements().add(local);
        return view;
    }

    @Test
    void exportWritesEachGeneratedBlockOnce() throws Exception {
        Element xml = view().toXml();
        assertEquals(1, xml.getChildren("access").size());
        assertEquals(0, xml.getChild("access").getChildren().size(), "the view's own (empty) viewer groups, not the stale ones");
        assertEquals(1, xml.getChildren("charts").size());
        assertEquals(1, xml.getChild("charts").getChildren("chart").size());
        assertEquals(String.valueOf(Chart.ChartType.KPI.getIndex()), xml.getChild("charts").getChild("chart").getAttributeValue("chartType"));
        assertEquals(1, xml.getChildren("dynamicElements").size());
        assertEquals("yesterday", xml.getChild("dynamicElements").getChild("dynamicElement").getAttributeValue("name"));
        assertEquals(1, xml.getChildren("columns").size(), "the layout itself stays");
    }

    @Test
    void exportOfAnExportIsTheSame() throws Exception {
        DashboardView view = view();
        String first = XMLUtil.jdomToString(view.toXml());
        view.setComponentXML(first); // what the import of that export stores
        assertEquals(first, XMLUtil.jdomToString(view.toXml()));
    }

    @Test
    void viewWithoutDynamicElementsDropsTheStoredOnes() throws Exception {
        DashboardView view = view();
        view.getDynamicElements().clear();
        assertEquals(0, view.toXml().getChildren("dynamicElements").size());
    }
}

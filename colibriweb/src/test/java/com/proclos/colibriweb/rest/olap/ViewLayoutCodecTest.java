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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.Sort;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.ws.rs.core.Response.Status;

class ViewLayoutCodecTest {

    /** Resolver stub: attribute "Kurzname" of "Typen" is synthetic id 42. */
    private static final ViewLayoutCodec.Resolver RESOLVER = new ViewLayoutCodec.Resolver() {
        @Override
        public String databaseName() {
            return "Sales_All";
        }

        @Override
        public Long syntheticAttributeId(String dimension, String attribute) {
            return "Typen".equals(dimension) && "Kurzname".equals(attribute) ? 42L : null;
        }
    };

    private static AxisDimension dim(String name, SelectedElement... elements) {
        AxisDimension ad = new AxisDimension();
        ad.dimension = name;
        ad.attribute = "Name";
        ad.selectedElements = new ArrayList<>(List.of(elements));
        return ad;
    }

    private static SelectedElement el(String... path) {
        SelectedElement se = new SelectedElement();
        se.path = List.of(path);
        return se;
    }

    /** A dynamic element: referenced by its tree name (layout version 2). */
    private static SelectedElement dyn() {
        return el("*Last 12 months");
    }

    private static ViewLayout sampleLayout() {
        ViewLayout layout = new ViewLayout();
        AxisDimension typen = dim("Typen", el("Alle Preisbestandteile"));
        typen.attribute = "Kurzname";
        layout.rows = List.of(typen);
        AxisDimension kennzahlen = dim("Kennzahlen", el("Anzahl"), el("Brutto"));
        kennzahlen.measureFormats = new LinkedHashMap<>(Map.of("Brutto", "#,##0.00"));
        layout.columns = List.of(kennzahlen);
        SelectedElement active = el("Alle Jahre", "2024");
        active.active = true;
        active.sections = List.of(List.of("Alle Preisbestandteile\\Tickets"));
        SelectedElement last12 = dyn();
        layout.filters = List.of(dim("Zeit", active, last12));
        AxisDimension system = new AxisDimension();
        system.dimension = "System";
        layout.unused = List.of(system);
        Sort sort = new Sort();
        sort.by = ViewLayoutCodec.SORT_BY_COLUMN;
        sort.tuple = Map.of("Kennzahlen", List.of("Brutto"));
        sort.descending = true;
        layout.sort = sort;
        return layout;
    }

    @Test
    void writesTheSameXmlShapeAsLayoutDetail() {
        Element view = ViewLayoutCodec.toXml(sampleLayout(), RESOLVER);

        assertEquals("view", view.getName());
        assertEquals("2", view.getAttributeValue("layout"));
        assertEquals(List.of("filters", "passive", "columns", "rows"), view.getChildren().stream().map(Element::getName).toList());

        Element zeit = view.getChild("filters").getChild("dimension");
        assertEquals("Zeit", zeit.getAttributeValue("name"));
        assertEquals("Sales_All", zeit.getAttributeValue("database"));
        List<Element> es = zeit.getChildren("e");
        assertEquals("Alle Jahre\\2024", es.get(0).getText());
        assertEquals("true", es.get(0).getAttributeValue("active"));
        assertEquals("*Last 12 months", es.get(1).getText());
        assertNull(es.get(1).getAttributeValue("dynId"), "version 2: the tree name is the reference");
        assertNull(es.get(1).getAttributeValue("active"));
        // an <expansion> per selected element with sections, named by the element (not the path); none without (LayoutRepair)
        List<Element> expansions = zeit.getChild("expansions").getChildren("expansion");
        assertEquals(List.of("2024"), expansions.stream().map(e -> e.getAttributeValue("name")).toList());
        assertEquals("Alle Preisbestandteile\\Tickets", expansions.get(0).getChild("paths").getChildText("p"));

        Element typen = view.getChild("rows").getChild("dimension");
        assertEquals("Kurzname", typen.getAttributeValue("attribute"));
        assertEquals("42", typen.getAttributeValue("attributeId"));

        Element columns = view.getChild("columns");
        Element format = columns.getChild("dimension").getChild("a");
        assertEquals("format", format.getAttributeValue("name"));
        assertEquals("Brutto", format.getAttributeValue("element"));
        assertEquals("#,##0.00", format.getAttributeValue("value"));
        JSONObject sortKey = new JSONObject(columns.getAttributeValue("sortColumn"));
        assertEquals(0, sortKey.getInt("type"));
        assertEquals("Brutto", sortKey.getJSONObject("dim").getString("Kennzahlen"));
        assertEquals("true", columns.getAttributeValue("reverseOrder"));

        assertEquals("System", view.getChild("passive").getChild("dimension").getAttributeValue("name"));
    }

    @Test
    void roundTripsThroughXml() throws Exception {
        ViewLayout original = sampleLayout();
        String xml = XMLUtil.jdomToString(ViewLayoutCodec.toXml(original, RESOLVER));
        ViewLayout parsed = ViewLayoutCodec.fromXml(XMLUtil.stringTojdom(xml));

        assertEquals("Typen", parsed.rows.get(0).dimension);
        assertEquals(42L, parsed.rows.get(0).attributeId);
        assertEquals(List.of("Anzahl", "Brutto"), parsed.columns.get(0).selectedElements.stream().map(s -> s.path.get(0)).toList());
        assertEquals(Map.of("Brutto", "#,##0.00"), parsed.columns.get(0).measureFormats);

        SelectedElement active = parsed.filters.get(0).selectedElements.get(0);
        assertEquals(List.of("Alle Jahre", "2024"), active.path);
        assertEquals(Boolean.TRUE, active.active);
        assertEquals(List.of(List.of("Alle Preisbestandteile\\Tickets")), active.sections);
        SelectedElement dynamic = parsed.filters.get(0).selectedElements.get(1);
        assertEquals(List.of("*Last 12 months"), dynamic.path);
        assertNull(dynamic.sections);

        assertEquals("System", parsed.unused.get(0).dimension);
        assertEquals(ViewLayoutCodec.SORT_BY_COLUMN, parsed.sort.by);
        assertEquals(Map.of("Kennzahlen", List.of("Brutto")), parsed.sort.tuple);
        assertEquals(Boolean.TRUE, parsed.sort.descending);

        // and a parsed layout writes back to identical XML (GET body can be PUT back)
        assertEquals(xml, XMLUtil.jdomToString(ViewLayoutCodec.toXml(parsed, RESOLVER)));
    }

    @Test
    void readsEditorWrittenXml() throws Exception {
        String xml = """
                <view>
                  <filters>
                    <dimension name="Rechnungsdatum" database="db" attribute="Name">
                      <e active="true">Alle Jahre</e>
                      <expansions><expansion name="Alle Jahre" /></expansions>
                    </dimension>
                  </filters>
                  <passive />
                  <columns sortColumn="{&quot;type&quot;:1,&quot;dim&quot;:{&quot;Typen&quot;:2}}" reverseOrder="false">
                    <dimension name="Kennzahlen"><e>Anzahl</e></dimension>
                  </columns>
                  <rows><dimension name="Typen"><e>Alle\\Tickets</e></dimension></rows>
                </view>
                """;
        ViewLayout layout = ViewLayoutCodec.fromXml(XMLUtil.stringTojdom(xml));
        assertEquals("Rechnungsdatum", layout.filters.get(0).dimension);
        assertEquals(Boolean.TRUE, layout.filters.get(0).selectedElements.get(0).active);
        assertTrue(layout.unused.isEmpty());
        assertEquals(List.of("Alle", "Tickets"), layout.rows.get(0).selectedElements.get(0).path);
        assertEquals(ViewLayoutCodec.SORT_BY_ROW, layout.sort.by);
        assertEquals("Typen", layout.sort.dimension);
        assertEquals(2, layout.sort.attributeIndex);
        assertEquals(Boolean.FALSE, layout.sort.descending);
    }

    @Test
    void keepsPathsInsideDynamicElementTrees() {
        // e.g. a TIMECOMPARE child: parent\child, the parent being the dynamic element's tree name
        SelectedElement child = el("*Last 12 months", "*Last 12 months.prognosis");
        child.sections = List.of(List.of("Alle Preisbestandteile"));
        ViewLayout layout = new ViewLayout();
        layout.filters = List.of(dim("Zeit", child, dyn()));
        Element zeit = ViewLayoutCodec.toXml(layout, RESOLVER).getChild("filters").getChild("dimension");
        List<Element> es = zeit.getChildren("e");
        assertEquals("*Last 12 months\\*Last 12 months.prognosis", es.get(0).getText());
        assertEquals("*Last 12 months", es.get(1).getText());
        assertEquals("*Last 12 months.prognosis", zeit.getChild("expansions").getChildren("expansion").get(0).getAttributeValue("name"));
    }

    @Test
    void passesLegacySortKeysThrough() throws Exception {
        String xml = "<view><columns sortColumn=\"col.12.3\" reverseOrder=\"true\"/></view>";
        ViewLayout layout = ViewLayoutCodec.fromXml(XMLUtil.stringTojdom(xml));
        assertEquals(ViewLayoutCodec.SORT_BY_RAW, layout.sort.by);
        assertEquals("col.12.3", layout.sort.raw);
        assertEquals("col.12.3", ViewLayoutCodec.toXml(layout, RESOLVER).getChild("columns").getAttributeValue("sortColumn"));
    }

    @Test
    void rejectsInvalidLayouts() {
        ViewLayout duplicate = new ViewLayout();
        duplicate.rows = List.of(dim("Typen", el("A")));
        duplicate.filters = List.of(dim("Typen", el("A")));
        assertBadRequest(duplicate, "more than once");

        ViewLayout separator = new ViewLayout();
        separator.rows = List.of(dim("Typen", el("A\\B")));
        assertBadRequest(separator, "path separator");

        ViewLayout noPath = new ViewLayout();
        noPath.rows = List.of(dim("Typen", new SelectedElement()));
        assertBadRequest(noPath, "needs a 'path'");

        ViewLayout sortOffAxis = new ViewLayout();
        sortOffAxis.rows = List.of(dim("Typen", el("A")));
        sortOffAxis.sort = new Sort();
        sortOffAxis.sort.by = ViewLayoutCodec.SORT_BY_COLUMN;
        sortOffAxis.sort.tuple = Map.of("Typen", List.of("A"));
        assertBadRequest(sortOffAxis, "not on the columns axis");
    }

    @Test
    void openElementsRoundTrip() throws Exception {
        SelectedElement open = el("Alle Jahre");
        open.open = true;
        open.openSections = List.of(List.of(), List.of("Alle Preisbestandteile"));
        SelectedElement activeChild = el("Alle Jahre", "2024");
        activeChild.active = true;
        ViewLayout layout = new ViewLayout();
        layout.filters = List.of(dim("Zeit", open, activeChild));
        Element zeit = ViewLayoutCodec.toXml(layout, RESOLVER).getChild("filters").getChild("dimension");
        assertEquals("children", zeit.getChildren("e").get(0).getAttributeValue("open"));
        Element o = zeit.getChild("expansions").getChild("open");
        assertEquals("Alle Jahre", o.getAttributeValue("path"));
        List<Element> paths = o.getChildren("paths");
        assertEquals("Alle Preisbestandteile", paths.get(0).getChildText("p"), "the empty section last: read first, it would drop the others");
        assertTrue(paths.get(1).getChildren().isEmpty());

        ViewLayout parsed = ViewLayoutCodec.fromXml(ViewLayoutCodec.toXml(layout, RESOLVER));
        SelectedElement p = parsed.filters.get(0).selectedElements.get(0);
        assertEquals(Boolean.TRUE, p.open);
        assertEquals(List.of(List.of("Alle Preisbestandteile"), List.of()), p.openSections);
        assertNull(parsed.filters.get(0).selectedElements.get(1).open);
    }

    private static void assertBadRequest(ViewLayout layout, String messagePart) {
        OlapApiException e = assertThrows(OlapApiException.class, () -> ViewLayoutCodec.toXml(layout, RESOLVER));
        assertEquals(Status.BAD_REQUEST, e.getStatus());
        assertTrue(e.getMessage().contains(messagePart), e.getMessage());
    }
}

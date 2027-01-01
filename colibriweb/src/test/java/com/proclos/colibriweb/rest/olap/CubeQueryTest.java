package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.CubeQueryRequest;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

class CubeQueryTest {

    /** Event: Alle > e1 (p1, p2), e2 (p3); Kennzahl: Anzahl, Brutto. */
    private static TreeManager event() {
        TreeManager t = new TreeManager("Event");
        t.setAutoCommit(false);
        IElement alle = t.addBaseElement("Alle", ElementType.ELEMENT_CONSOLIDATED);
        for (String[] e : new String[][] { { "e1", "p1", "p2" }, { "e2", "p3" } }) {
            IElement ev = t.addBaseElement(e[0], ElementType.ELEMENT_CONSOLIDATED);
            t.addConsolidation(alle, ev, 1.0);
            for (int i = 1; i < e.length; i++) {
                t.addConsolidation(ev, t.addBaseElement(e[i], ElementType.ELEMENT_NUMERIC), 1.0);
            }
        }
        t.commitConsolidations();
        return t;
    }

    private static TreeManager measures() {
        TreeManager t = new TreeManager("Kennzahl");
        t.setAutoCommit(false);
        IElement summe = t.addBaseElement("Summe", ElementType.ELEMENT_CONSOLIDATED);
        t.addConsolidation(summe, t.addBaseElement("Anzahl", ElementType.ELEMENT_NUMERIC), 1.0);
        t.addConsolidation(summe, t.addBaseElement("Brutto", ElementType.ELEMENT_NUMERIC), 1.0);
        t.commitConsolidations();
        return t;
    }

    /** A cube of these dimensions whose exporter delivers one cell (value 1.0) per coordinate of the area; null = all bases. */
    private static ICube cube(IDimension... dims) {
        return (ICube) Proxy.newProxyInstance(ICube.class.getClassLoader(), new Class<?>[] { ICube.class }, (proxy, method, args) -> switch (method.getName()) {
        case "getName" -> "Sales";
        case "getDimensions" -> dims;
        case "getCellsExporter" -> exporter(dims, (IElement[][]) args[0]);
        case "hashCode" -> 1;
        case "equals" -> proxy == args[0];
        case "toString" -> "Sales";
        default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static ICellsExporter exporter(IDimension[] dims, IElement[][] area) {
        List<List<String>> paths = new ArrayList<>();
        paths.add(new ArrayList<>());
        for (int d = 0; d < dims.length; d++) {
            IElement[] elements = area[d] != null ? area[d]
                    : Arrays.stream(dims[d].getElements()).filter(e -> e.getChildCount() == 0).toArray(IElement[]::new);
            List<List<String>> next = new ArrayList<>();
            for (List<String> p : paths) {
                for (IElement e : elements) {
                    List<String> q = new ArrayList<>(p);
                    q.add(e.getName());
                    next.add(q);
                }
            }
            paths = next;
        }
        Iterator<List<String>> it = paths.iterator();
        return (ICellsExporter) Proxy.newProxyInstance(ICellsExporter.class.getClassLoader(), new Class<?>[] { ICellsExporter.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "hasNext" -> it.hasNext();
                case "next" -> cell(it.next());
                case "getDimensions" -> dims;
                case "close" -> null;
                default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static ICell cell(List<String> path) {
        return (ICell) Proxy.newProxyInstance(ICell.class.getClassLoader(), new Class<?>[] { ICell.class }, (proxy, method, args) -> switch (method.getName()) {
        case "getPathNames" -> path.toArray(new String[0]);
        case "getValue" -> 1.0;
        case "getType" -> ICell.CellType.CELL_NUMERIC;
        default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static Set<String> names(IElement[] elements) {
        return elements == null ? null : Arrays.stream(elements).map(IElement::getName).collect(Collectors.toCollection(TreeSet::new));
    }

    private static CubeQueryRequest request(String query) {
        CubeQueryRequest r = new CubeQueryRequest();
        r.query = query;
        return r;
    }

    @Test
    void theQueryIsTakenFromAnExtractAQueryOrDimensions() throws Exception {
        String dim = "<dimension name=\"Event\"><condition type=\"accept\" operator=\"equal\" value=\"e1\" mode=\"rootToBases\"/></dimension>";
        Element fromExtract = CubeQuery.query("<extract name=\"x\" type=\"Cube\"><connection nameref=\"c\"/><query useRules=\"true\"><cube name=\"Sales\"/>"
                + dim + "</query></extract>");
        assertEquals("query", fromExtract.getName());
        assertEquals("true", fromExtract.getAttributeValue("useRules"));
        assertEquals("Sales", CubeQuery.cubeName(new CubeQueryRequest(), fromExtract));
        assertEquals(1, CubeQuery.query(dim).getChildren("dimension").size());
        // as the extract editor stores it: <dimensions> around the filters, celltype in lower case
        ICube cube = cube(event(), measures());
        CubeQuery.Plan stored = CubeQuery.plan(cube, CubeQuery.query("<query celltype=\"both\" defaultMode=\"onlyBases\"><cube name=\"Sales\"/><dimensions>" + dim
                + "</dimensions></query>"), new CubeQueryRequest());
        assertEquals(Set.of("Alle", "e1", "p1", "p2"), names(stored.filter().getBasisElements()[0]));
        assertEquals(400, assertThrows(OlapApiException.class, () -> CubeQuery.query("<load/>")).getStatus().getStatusCode());
        assertEquals(400, assertThrows(OlapApiException.class, () -> CubeQuery.cubeName(new CubeQueryRequest(), new Element("query"))).getStatus()
                .getStatusCode());
    }

    @Test
    void filtersSelectAsACubeExtract() throws Exception {
        TreeManager event = event();
        TreeManager kennzahl = measures();
        ICube cube = cube(event, kennzahl);
        Element query = CubeQuery.query("<dimension name=\"Event\"><condition type=\"accept\" operator=\"equal\" value=\"e1\" mode=\"rootToBases\"/></dimension>");
        CubeQuery.Plan plan = CubeQuery.plan(cube, query, request(null));
        IElement[][] basis = plan.filter().getBasisElements();
        assertEquals(Set.of("Alle", "e1", "p1", "p2"), names(basis[0])); // root to bases of e1
        assertEquals(Set.of("Anzahl", "Brutto"), names(basis[1])); // no filter: onlyBases (the default)
        assertFalse(plan.filter().isBasesOnly()); // the Event selection has consolidated elements
        assertFalse(plan.useRules());
        assertTrue(plan.ignoreEmptyCells());
    }

    @Test
    void requestFiltersAndOptionsWin() throws Exception {
        ICube cube = cube(event(), measures());
        CubeQueryRequest r = request("<query useRules=\"true\"/>");
        r.filters = Map.of("Event", "<condition type=\"accept\" operator=\"equal\" value=\"p3\" mode=\"onlyNodes\"/>");
        r.useRules = false;
        CubeQuery.Plan plan = CubeQuery.plan(cube, CubeQuery.query(r.query), r);
        assertFalse(plan.useRules());
        IElement[][] basis = plan.filter().getBasisElements();
        assertEquals(Set.of("p3"), names(basis[0]));
        assertTrue(plan.filter().isBasesOnly()); // all bases: base cells only
    }

    @Test
    void aDimensionWithoutConditionsMeansAllItsElements() throws Exception {
        ICube cube = cube(event(), measures());
        CubeQuery.Plan plan = CubeQuery.plan(cube, CubeQuery.query("<dimension name=\"Kennzahl\"/>"), request(null));
        assertNull(plan.filter().getBasisElements()[1]); // all elements: the engine's "all"
    }

    @Test
    void mistakesAreRefused() {
        ICube cube = cube(event(), measures());
        assertEquals(400, assertThrows(OlapApiException.class, () -> CubeQuery.plan(cube, CubeQuery.query("<dimension name=\"Nope\"/>"), request(null)))
                .getStatus().getStatusCode());
        CubeQueryRequest twice = request("<dimension name=\"Event\"/>");
        twice.filters = Map.of("Event", "");
        assertTrue(assertThrows(OlapApiException.class, () -> CubeQuery.plan(cube, CubeQuery.query(twice.query), twice)).getMessage().contains("twice"));
        assertTrue(assertThrows(OlapApiException.class, () -> CubeQuery.plan(cube,
                CubeQuery.query("<dimension name=\"Event\"><condition type=\"accept\" operator=\"script\" value=\"s\"/></dimension>"), request(null)))
                .getMessage().contains("script"));
        CubeQueryRequest mode = request(null);
        mode.defaultMode = "nodesToBases";
        assertEquals(400, assertThrows(OlapApiException.class, () -> CubeQuery.plan(cube, CubeQuery.query(null), mode)).getStatus().getStatusCode());
        CubeQueryRequest type = request(null);
        type.cellType = "numbers";
        assertEquals(400, assertThrows(OlapApiException.class, () -> CubeQuery.plan(cube, CubeQuery.query(null), type)).getStatus().getStatusCode());
    }

    private static JsonNode write(CubeQuery.Plan plan) throws Exception {
        StringWriter out = new StringWriter();
        try (JsonGenerator json = new JsonFactory().createGenerator(out)) {
            CubeQuery.write(json, plan, null);
        }
        return new ObjectMapper().readTree(out.toString());
    }

    @Test
    void cellsAreWrittenWithCountAndTruncation() throws Exception {
        ICube cube = cube(event(), measures());
        JsonNode all = write(CubeQuery.plan(cube, CubeQuery.query(null), request(null))); // bases: p1..p3 x 2 measures
        assertEquals(List.of("Event", "Kennzahl"), List.of(all.get("dimensions").get(0).asText(), all.get("dimensions").get(1).asText()));
        assertEquals(6, all.get("count").asInt());
        assertEquals(6, all.get("cells").size());
        assertEquals(1.0, all.get("cells").get(0).get("value").asDouble());
        assertEquals(2, all.get("cells").get(0).get("path").size());
        assertTrue(all.get("baseCellsOnly").asBoolean());
        assertFalse(all.get("truncated").asBoolean());
        CubeQueryRequest limited = request(null);
        limited.limit = 4;
        JsonNode some = write(CubeQuery.plan(cube, CubeQuery.query(null), limited));
        assertEquals(4, some.get("count").asInt());
        assertTrue(some.get("truncated").asBoolean());
        JsonNode none = write(CubeQuery.plan(cube,
                CubeQuery.query("<dimension name=\"Event\"><condition type=\"accept\" operator=\"equal\" value=\"zz\" mode=\"onlyNodes\"/></dimension>"),
                request(null)));
        assertEquals(0, none.get("count").asInt());
    }
}

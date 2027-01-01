package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.OlapQueryService.Cell;
import com.proclos.colibriweb.olap.OlapQueryService.Column;
import com.proclos.colibriweb.olap.OlapQueryService.Member;
import com.proclos.colibriweb.olap.OlapQueryService.Result;
import com.proclos.colibriweb.olap.OlapQueryService.Row;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.DataResult;

/**
 * A view's data in the OLAP API with two row and two column dimensions: the displayed result leaves merged header cells
 * and repeated outer row members empty; the answer fills them, so that every record keeps all of its values (before
 * 2026-12-16 the records of such a layout had the key " / Anzahl" once per Anzahl column, and the last one won).
 */
class ViewDataRecordsTest {

    private static Member member(String dimension, String name, String label) {
        return new Member(dimension, name, label, 1L, 0, true);
    }

    private static List<Cell> cells(double... values) {
        return java.util.Arrays.stream(values).mapToObj(v -> new Cell(v, String.valueOf(v))).toList();
    }

    /** As OlapQueryService gives a View with the rows Rechnungsdatum, Artikel; columns Rechnungen x Kennzahlen. */
    private static Result displayed() {
        List<Column> columns = List.of(new Column(List.of("Rechnung", "Brutto")), new Column(List.of("", "Anzahl")),
                new Column(List.of("Storno", "Brutto")), new Column(List.of("", "Anzahl")));
        List<Row> rows = List.of(
                new Row(List.of(member("Rechnungsdatum", "17.11.2025", "17.11.2025"), member("Artikel", "Alle Artikel", "Alle Artikel")),
                        cells(5400.5, 60, -900.25, -10)),
                new Row(List.of(member("Rechnungsdatum", "17.11.2025", ""), member("Artikel", "A-1001", "WÄRMEPUMPE")),
                        cells(1200.5, 12, -300.5, -3)),
                new Row(List.of(member("Rechnungsdatum", "18.11.2025", "18.11.2025"), member("Artikel", "Alle Artikel", "Alle Artikel")),
                        cells(4100.0, 41, -100.0, -1)));
        return new Result(List.of("Rechnungsdatum", "Artikel"), List.of("Rechnungsdatum", "Artikel"), List.of("Rechnungen", "Kennzahlen"),
                columns, rows, false);
    }

    @Test
    void recordsKeepEveryColumn() {
        DataResult out = DataResource.toPayload("Verkauf", displayed(), true);
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("Rechnungsdatum", "17.11.2025");
        expected.put("Artikel", "WÄRMEPUMPE");
        expected.put("Rechnung / Brutto", 1200.5);
        expected.put("Rechnung / Anzahl", 12.0);
        expected.put("Storno / Brutto", -300.5);
        expected.put("Storno / Anzahl", -3.0);
        assertEquals(expected, out.records.get(1));
        assertEquals(List.copyOf(expected.keySet()), List.copyOf(out.records.get(1).keySet()), "keys in column order");
        assertEquals(3, out.count);
    }

    @Test
    void gridNamesWholeTuplesAndRepeatedMembers() {
        DataResult out = DataResource.toPayload("Verkauf", displayed(), false);
        assertEquals(List.of(List.of("Rechnung", "Brutto"), List.of("Rechnung", "Anzahl"), List.of("Storno", "Brutto"), List.of("Storno", "Anzahl")),
                out.columns);
        assertEquals("17.11.2025", out.rows.get(1).members.get(0).label);
        assertEquals("18.11.2025", out.rows.get(2).members.get(0).label);
    }

    @Test
    void blankLabelOfAnotherElementStaysBlank() {
        Result r = new Result(List.of("D"), List.of("D"), List.of("M"), List.of(new Column(List.of("v"))), List.of(
                new Row(List.of(member("D", "a", "A")), cells(1)), new Row(List.of(member("D", "b", "")), cells(2))), false);
        assertEquals("", r.filledRows().get(1).members().get(0).label());
    }

    @Test
    void collidingKeysAreNumbered() {
        assertEquals(List.of("Brutto", "Brutto (2)", "X / Y", "X / Y (2)"),
                DataResource.recordKeys(List.of("Brutto"), List.of(List.of("Brutto"), List.of("X", "Y"), List.of("X", "Y"))));
    }
}

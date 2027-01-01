package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.editors.olap.ChartDetail;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;

/**
 * A selection table after a dashboard filter changed its rows ({@link LazyOlapViewModel#dropMissingSelectedElements()}):
 * selected elements the filter took out go, shown ones stay wherever they are, and ones a collapse hid stay.
 */
class SelectionAfterFilterChangeTest {

    /** A selection table without OLAP: its rows are set by the test, one row-dimension column, no header rows. */
    static class Table extends ChartDetail {
        List<OlapDataRow> rows = new ArrayList<>();

        @Override
        public boolean isSelectionTable() {
            return true;
        }

        @Override
        public synchronized List<OlapDataRow> getOlapData() {
            return rows;
        }

        @Override
        public List<DynamicDimension> getColumns() {
            return List.of();
        }

        @Override
        public List<HeaderColumn> getDataHeader() {
            HeaderColumn column = new HeaderColumn();
            column.setRole(ColumnRole.ROW);
            return List.of(column);
        }
    }

    static OlapDataRow row(String path) {
        ElementWrapper w = SectionExpansionTest.w(path);
        OlapDataRow row = new OlapDataRow();
        row.setElementInfo(new ElementInfo[] { new ElementInfo(w, null, true, false, false, null) });
        return row;
    }

    static List<OlapDataRow> rows(String... paths) {
        return new ArrayList<>(Arrays.stream(paths).map(SelectionAfterFilterChangeTest::row).toList());
    }

    static List<String> selected(LazyOlapViewModel model) {
        return model.getSelectedElements().stream().map(LazyOlapViewModel.SelectedElement::name).toList();
    }

    @Test
    void aSelectedRowTheFilterTookOutGoes() {
        Table table = new Table();
        table.rows = rows("BASIC2026", "BASIC2027", "PLUS2026");
        LazyOlapViewModel model = new LazyOlapViewModel(table);
        model.setSelectedRow(table.rows.get(0));

        table.rows = rows("BASIC2027", "PLUS2027"); // the filter changed: BASIC2026 has no sales in it
        model.afterRecalculation();
        assertTrue(model.getSelectedRows().isEmpty());
        assertEquals(List.of("BASIC2026"), selected(model)); // before the check: kept, the dashboard filtered by it

        assertTrue(model.dropMissingSelectedElements());
        assertTrue(model.getSelectedElements().isEmpty());
    }

    @Test
    void aSelectedRowStillShownStaysWhereverItIs() {
        Table table = new Table();
        table.rows = rows("BASIC2026", "BASIC2027");
        LazyOlapViewModel model = new LazyOlapViewModel(table);
        model.setSelectedRow(table.rows.get(1));

        table.rows = rows("BASIC2025", "BASIC2026", "BASIC2027", "PLUS2026"); // now the third row
        model.afterRecalculation();
        assertFalse(model.dropMissingSelectedElements());
        assertEquals(List.of("BASIC2027"), selected(model));
        assertEquals(1, model.getSelectedRows().size());
        assertEquals("BASIC2027", model.getSelectedRow().getElementInfo(0).getElement().getName());
    }

    @Test
    void ofSeveralOnlyTheMissingGo() {
        Table table = new Table();
        table.rows = rows("A", "B", "C");
        LazyOlapViewModel model = new LazyOlapViewModel(table);
        model.setSelectedRows(new ArrayList<>(List.of(table.rows.get(0), table.rows.get(2))));

        table.rows = rows("B", "C");
        model.afterRecalculation();
        assertTrue(model.dropMissingSelectedElements());
        assertEquals(List.of("C"), selected(model));
        assertEquals(1, model.getSelectedRows().size());
    }

    @Test
    void anElementBelowACollapsedRowStays() {
        Table table = new Table();
        table.rows = rows("P", "P\\A", "P\\B");
        LazyOlapViewModel model = new LazyOlapViewModel(table);
        model.setSelectedRow(table.rows.get(1));

        table.rows = rows("P", "Q"); // P collapsed: a collapse hid P\A, not the filter
        model.afterRecalculation();
        assertFalse(model.dropMissingSelectedElements());
        assertEquals(List.of("A"), selected(model));
    }

    @Test
    void anElementBelowAnOpenRowWithoutItGoes() {
        Table table = new Table();
        table.rows = rows("P", "P\\A", "P\\B");
        LazyOlapViewModel model = new LazyOlapViewModel(table);
        model.setSelectedRow(table.rows.get(1));

        table.rows = rows("P", "P\\B"); // P still open, the filter took P\A out
        model.afterRecalculation();
        assertTrue(model.dropMissingSelectedElements());
        assertTrue(model.getSelectedElements().isEmpty());
    }
}

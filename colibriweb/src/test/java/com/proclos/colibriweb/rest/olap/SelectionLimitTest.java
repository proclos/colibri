package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;

/** The limit on selected elements of a layout submitted through the OLAP API ({@link ViewLayouts#requireSelectionLimit}). */
class SelectionLimitTest {

    static AxisDimension dimension(String name, int selected) {
        AxisDimension d = new AxisDimension();
        d.dimension = name;
        d.selectedElements = new ArrayList<>();
        for (int i = 0; i < selected; i++) {
            SelectedElement e = new SelectedElement();
            e.path = List.of("e" + i);
            d.selectedElements.add(e);
        }
        return d;
    }

    @Test
    void aLayoutUpToTheLimitPasses() {
        assertDoesNotThrow(() -> ViewLayouts.requireSelectionLimit(List.of(dimension("Event", 60), dimension("Datum", 40)), 100));
        assertDoesNotThrow(() -> ViewLayouts.requireSelectionLimit(List.of(new AxisDimension()), 0)); // no selection at all
    }

    @Test
    void aLargerLayoutIsRefusedNamingTheLargestDimensions() {
        OlapApiException e = assertThrows(OlapApiException.class,
                () -> ViewLayouts.requireSelectionLimit(List.of(dimension("Datum", 3), dimension("Event", 90), dimension("Kanal", 1), dimension("Ort", 10)), 100));
        assertEquals(400, e.getStatus().getStatusCode());
        assertTrue(e.getMessage().contains("selects 104 elements, at most 100"), e.getMessage());
        assertTrue(e.getMessage().contains("largest: Event 90, Ort 10, Datum 3."), e.getMessage());
    }

    @Test
    void theDefaultLeavesRoomForLargeHandMadeSelections() {
        assertTrue(com.proclos.colibriweb.rest.ApiLimits.selectedElements() >= 60_000 && com.proclos.colibriweb.rest.ApiLimits.selectedElements() < 138_000);
    }
}

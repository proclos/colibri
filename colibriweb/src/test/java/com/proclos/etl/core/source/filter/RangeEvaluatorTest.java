package com.proclos.etl.core.source.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ConfigurationException;

class RangeEvaluatorTest {

    private static boolean in(String range, Object value) throws Exception {
        return new RangeEvaluator(range, true).evaluate(value);
    }

    @Test
    void bothEndsIncludedOrExcluded() throws Exception {
        assertTrue(in("[10,20]", 10));
        assertTrue(in("[10,20]", "20"));
        assertTrue(in("[10,20]", 15.5));
        assertFalse(in("[10,20]", 9.99));
        assertFalse(in("(10,20)", 10));
        assertFalse(in("(10,20)", 20));
        assertTrue(in("(10,20]", 20));
        assertTrue(in("[10,20)", 10));
        assertTrue(in("[-20,-10]", -15));
        assertFalse(in("[-20,-10]", -9));
    }

    @Test
    void withoutEndEverythingFromTheStart() throws Exception {
        assertTrue(in("[100,]", 100));
        assertTrue(in("[100,]", 1e12));
        assertFalse(in("[100,]", 99));
        assertFalse(in("(100,]", 100));
        assertTrue(in("[-5,]", 0));
    }

    @Test
    void withoutStartEverythingUpToTheEndNegativeValuesIncluded() throws Exception {
        assertTrue(in("[,100]", 100));
        assertTrue(in("[,100]", 0.5));
        assertTrue(in("[,100]", 0));
        assertTrue(in("[,100]", -3));
        assertTrue(in("[,100]", -1e12));
        assertFalse(in("[,100]", 101));
        assertFalse(in("[,100)", 100));
        // an end below zero
        assertTrue(in("[,-5]", -5));
        assertTrue(in("[,-5]", -6));
        assertFalse(in("[,-5]", -4));
        assertFalse(in("[,-5]", 0));
        assertEquals(-Double.MAX_VALUE, new RangeEvaluator("[,5]", true).getStart());
    }

    @Test
    void whatIsNoNumberIsNotInARange() throws Exception {
        assertFalse(in("[,100]", null));
        assertFalse(in("[,100]", "abc"));
        assertFalse(in("[,100]", ""));
    }

    @Test
    void invalidRangesAreRejected() {
        assertThrows(ConfigurationException.class, () -> new RangeEvaluator("[20,10]", true));
        assertThrows(ConfigurationException.class, () -> new RangeEvaluator("[,]", true));
        assertThrows(ConfigurationException.class, () -> new RangeEvaluator("10-20", true));
        assertThrows(ConfigurationException.class, () -> new RangeEvaluator(null, true));
    }
}

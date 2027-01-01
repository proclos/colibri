package com.proclos.colibriweb.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The text form of an object's tags ({@link Tags}). */
class TagsTest {

    @Test
    void aStoredTextIsItsWordsInOrder() {
        assertEquals(List.of("Draft", "Monthly report"), Tags.parse("Draft, Monthly report"));
        assertEquals(List.of("First Draft Corona"), Tags.parse("First Draft Corona")); // a former label is one tag
        assertEquals(List.of(), Tags.parse(null));
        assertEquals(List.of(), Tags.parse(" , "));
    }

    @Test
    void repetitionsCountOnceWhateverTheCase() {
        assertEquals(List.of("Draft", "Test"), Tags.parse("Draft,draft , Test,DRAFT"));
    }

    @Test
    void noTagsAreStoredAsNull() {
        assertNull(Tags.format(List.of()));
        assertEquals("a, b", Tags.format(List.of("a", "b")));
        assertEquals("a, b", Tags.format(Tags.parse(Tags.format(List.of("a", "b")))));
    }

    @Test
    void aWordIsRemovedWhateverItsCase() {
        assertEquals("Draft", Tags.without("Draft, Test", "test"));
        assertNull(Tags.without("Test", "TEST"));
        assertEquals("Testing", Tags.without("Testing", "Test")); // whole words only
    }

    @Test
    void whatCannotBeATag() {
        assertNull(Tags.invalid("Monthly report"));
        assertNotNull(Tags.invalid(" "));
        assertNotNull(Tags.invalid("a,b"));
        assertNotNull(Tags.invalid("x".repeat(Tags.MAX_LENGTH + 1)));
    }
}

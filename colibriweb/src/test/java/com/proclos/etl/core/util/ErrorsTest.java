package com.proclos.etl.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.Test;

/** Exception texts for people (error-handling-and-messages.md step 5). */
class ErrorsTest {

	@Test
	void anExpectedFailureSaysItsMessage() {
		assertEquals("disk full", Errors.describe(new IOException("disk full")));
		assertFalse(Errors.isInternal(new IOException("disk full")));
	}

	@Test
	void aBugPointsToTheLog() {
		String text = Errors.describe(new NullPointerException("Cannot invoke \"String.replace(char, char)\" because \"path\" is null"));
		assertTrue(text.startsWith("internal error (NullPointerException at ErrorsTest.aBugPointsToTheLog"), text);
		assertTrue(text.endsWith("details in the server log"), text);
		assertTrue(Errors.isInternal(new OutOfMemoryError()));
	}

	@Test
	void theStackOnlyForABug() {
		NullPointerException bug = new NullPointerException();
		assertEquals(bug, Errors.internal(bug));
		assertEquals(null, Errors.internal(new NumberFormatException("x")));
		assertEquals(null, Errors.internal(null));
	}

	@Test
	void noMessageIsNotNull() {
		assertEquals("TimeoutException", Errors.describe(new java.util.concurrent.TimeoutException()));
		assertEquals("InterruptedException", Errors.describe(new InterruptedException()));
	}

	@Test
	void wrappersAreLookedThrough() {
		assertEquals("disk full", Errors.describe(new ExecutionException(new IOException("disk full"))));
		assertEquals("disk full", Errors.describe(new RuntimeException(new IOException("disk full"))));
		assertTrue(Errors.isInternal(new ExecutionException(new NullPointerException())));
		// a wrapper with a message of its own keeps it
		assertEquals("Failed to load", Errors.describe(new RuntimeException("Failed to load", new IOException("disk full"))));
	}
}

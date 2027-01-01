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
package com.proclos.etl.core.util;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * Texts of exceptions for people: project authors in the execution log, users in a growl.
 * <p>
 * An expected failure (configuration, I/O, SQL, OLAP, a refused value) says what went wrong in its message, which is
 * what people see. A programming error (a {@link NullPointerException} and its kind, or an {@link Error}) has a
 * message only a developer can read ("Cannot invoke String.replace(char, char) because path is null"); people see
 * "internal error (…), details in the server log", and the caller logs the stack. An exception without message is named
 * by its type instead of "null". Rules: resource/doc-internal/plans/error-handling-and-messages.md §3.
 */
public final class Errors {

	private Errors() {
	}

	/** Whether {@code t} is a bug rather than a failure the user or the data can cause: the stack belongs in the log. */
	public static boolean isInternal(Throwable t) {
		Throwable e = unwrap(t);
		return e instanceof NullPointerException || e instanceof ClassCastException || e instanceof IndexOutOfBoundsException
				|| e instanceof ArithmeticException || e instanceof ArrayStoreException || e instanceof NegativeArraySizeException
				|| e instanceof java.util.ConcurrentModificationException || e instanceof UnsupportedOperationException
				|| e instanceof Error;
	}

	/**
	 * {@code t} if it is a bug, else null: for a log call whose text already says what failed, so the stack goes to the
	 * log only where a developer needs it ({@code log.warn("…: " + describe(e), internal(e))}; log4j takes a null
	 * throwable). Keeps per-row warnings of expected failures (a number that does not parse) from filling the log.
	 */
	public static Throwable internal(Throwable t) {
		return t != null && isInternal(t) ? t : null;
	}

	/** The text for people: the message of an expected failure, a pointer to the log for an internal one, never "null". */
	public static String describe(Throwable t) {
		if (t == null) {
			return "unknown error";
		}
		Throwable e = unwrap(t);
		if (isInternal(e)) {
			StackTraceElement at = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
			String where = at != null ? " at " + simpleClass(at.getClassName()) + "." + at.getMethodName() : "";
			return "internal error (" + e.getClass().getSimpleName() + where + "), details in the server log";
		}
		String message = e.getMessage();
		if (message == null || message.isBlank()) {
			Throwable cause = e.getCause();
			return e.getClass().getSimpleName() + (cause != null && cause != e ? ": " + describe(cause) : "");
		}
		return message;
	}

	/** The exception that says something: past the wrappers of threads, reflection and futures. */
	public static Throwable unwrap(Throwable t) {
		Throwable e = t;
		for (int i = 0; i < 10 && e != null; i++) {
			Throwable cause = e.getCause();
			if (cause == null || cause == e) {
				break;
			}
			boolean wrapper = e instanceof ExecutionException || e instanceof CompletionException || e instanceof InvocationTargetException
					|| e instanceof UndeclaredThrowableException
					// a wrapper that only repeats its cause: new RuntimeException(e) has the message cause.toString()
					|| e.getMessage() == null || e.getMessage().equals(cause.toString());
			if (!wrapper) {
				break;
			}
			e = cause;
		}
		return e;
	}

	private static String simpleClass(String name) {
		int dot = name.lastIndexOf('.');
		return dot >= 0 ? name.substring(dot + 1) : name;
	}
}

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

import org.junit.jupiter.api.Test;

/** A sum that comes out as -1e-12 instead of 0 is shown as zero, not "-0,00" (maintenance-cleanup.md, 37). */
class NegativeZeroFormatTest {

	private static DecimalFormat format(String pattern) {
		return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY));
	}

	private static String formatted(DecimalFormat df, double value) {
		return df.format(LocaleUtil.withoutNegativeZero(df, value));
	}

	@Test
	void negativeNoiseIsZero() {
		DecimalFormat df = format("#,##0.00");
		assertEquals("-0,00", df.format(-1e-12)); // what DecimalFormat does on its own
		assertEquals("0,00", formatted(df, -1e-12));
		assertEquals("0,00", formatted(df, -0.004));
		assertEquals("0,00", formatted(df, -0.0));
	}

	@Test
	void realNegativesStay() {
		DecimalFormat df = format("#,##0.00");
		assertEquals("-0,01", formatted(df, -0.006));
		assertEquals("-1.234,50", formatted(df, -1234.5));
		assertEquals("-1", formatted(format("0"), -0.6));
	}

	@Test
	void percentRoundsAtItsScale() {
		DecimalFormat df = format("0%");
		assertEquals("0%", formatted(df, -0.004));
		assertEquals("-1%", formatted(df, -0.006));
	}

	@Test
	void otherValuesPassThrough() {
		DecimalFormat df = format("#,##0.00");
		assertEquals("0,00", formatted(df, 1e-12));
		assertEquals("text", LocaleUtil.withoutNegativeZero(df, "text"));
	}
}

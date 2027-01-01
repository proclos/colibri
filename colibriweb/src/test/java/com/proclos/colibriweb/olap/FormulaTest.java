package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FormulaTest {

	private static final Map<String, Double> VALUES = Formula
			.variables(Map.of("Verkauft", 2.0, "Gesamt", 6.0, "Blockiert", 2.0, "Leer", 0.0, "Größe m", 7.0, "Marge %", 5.0));

	private static double value(String formula) {
		return Formula.parse(formula).value(VALUES);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '#', quoteCharacter = '~', value = {
			"return Verkauft / (Gesamt - Blockiert) * 100;# 50",
			"return Verkauft / (1+Gesamt - Blockiert)# 0.4",
			"return Leer ? Verkauft / Leer * 100 : 0# 0",
			"return Blockiert ? Verkauft / Blockiert * 100 : 0# 100",
			"Größe_m * 2 // twice, the group's \"share\" – 50 %# 14",
			"~/* it's\n [per head] */ return\n Gesamt / Verkauft~# 3",
			"[Marge %] + [Größe m] + Größe_m# 19",
			"10 - 4 - 3# 3", "12 / 3 / 2# 2", "2 + 3 * 4# 14", "7 % 4# 3", "-2 ** 2# -4", "2 ** 3 ** 2# 512", "2 * -3# -6", "1.5e2 + .5# 150.5",
			"1 < 2 && 2 <= 2 && 3 > 2 && 3 >= 3 && 1 != 2 && 1 == 1# 1", "Leer || 0# 0", "!Leer# 1",
			"Leer ? 1 : Gesamt > 5 ? 2 : 3# 2", "1 + 1 == 2 ? 5 : 6# 5",
			"abs(-3) + min(4, 2, 3) + max(1, 5)# 10", "round(2.5) + round(1.005, 2)# 4.01", "round(1234, -2)# 1200" })
	void calculates(String formula, double expected) {
		assertEquals(expected, value(formula), 1e-9);
	}

	/** As before with Groovy's doubles; the View shows what comes of it. */
	@Test
	void dividingByZero() {
		assertEquals(Double.POSITIVE_INFINITY, value("Verkauft / Leer"));
		assertTrue(Double.isNaN(value("Leer / Leer")));
		assertEquals(0, value("Leer && Verkauft / Leer"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '#', value = {
			"''# the formula is empty",
			"return ;# unexpected \";\" at position 8",
			"// only a comment# the formula is empty",
			"Verkauft /# the formula ends too early",
			"(Verkauft# a ) is missing at the end of the formula",
			"Größe m * 2# unexpected \"m\" at position 7; a space",
			"a = 2# unexpected \"=\" at position 3; two values are compared with ==",
			"1,5 * 2# unexpected \",\" at position 2",
			"if (Leer) { return 0 }# there is no \"if\" in a formula; write: condition ?",
			"sqrt(2)# there is no function sqrt",
			"min(2)# min takes two or more values", "abs(1, 2)# abs takes one value", "round(1, 2, 3)# round takes",
			"1 ? 2# a : is missing at the end",
			"[Marge %# the ] after the name" })
	void saysWhatIsWrong(String formula, String message) {
		String found = assertThrows(Formula.FormulaException.class, () -> Formula.parse(formula)).getMessage();
		assertTrue(found.startsWith(message), found);
	}

	/** Text that was code for the Groovy script this replaced is no formula, or names an element that doesn't exist. */
	@ParameterizedTest
	@ValueSource(strings = {
			"@groovy.transform.ASTTest(value={ System.exit(0) }) def x",
			"\\u0040groovy.transform.ASTTest(value={ 1 }) def x",
			"new File('/etc/hostname').text", "java.lang.System.exit(0)", "Verkauft.class", "'id'.execute()", "\"${1}\"",
			"while (1) { }", "System", "({ 1 })()", "Verkauft; Gesamt" })
	void isNoCode(String formula) {
		assertTrue(Formula.problem(formula, List.of("Verkauft", "Gesamt")) != null);
	}

	@Test
	void endlessFormulasAreRefused() {
		for (String f : List.of("(".repeat(100_000), "-".repeat(100_000) + "1", "1?".repeat(100_000), "1" + "+1".repeat(100_000), "2" + "**2".repeat(100_000))) {
			assertThrows(Formula.FormulaException.class, () -> Formula.parse(f));
		}
		assertEquals(900, value("1" + "+1".repeat(449) + "+450"), 1e-9);
	}

	@Test
	void unknownElements() {
		assertNull(Formula.problem("return Total_Pay / [Total Pay]", List.of("Total Pay")));
		assertEquals("the formula uses Brutto, which is not among the selected elements (Netto, Anzahl)",
				Formula.problem("return Brutto / Anzahl", List.of("Netto", "Anzahl")));
		assertThrows(Formula.FormulaException.class, () -> value("Brutto"));
	}
}

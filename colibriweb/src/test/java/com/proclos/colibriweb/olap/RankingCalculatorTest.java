package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.RankingCalculator.Candidate;
import com.proclos.colibriweb.olap.RankingCalculator.Group;
import com.proclos.colibriweb.olap.RankingDefinition.Method;

/** The ranking on values already read (plan olap-abc-analysis.md §4). */
class RankingCalculatorTest {

	/** a..f with 50, 30, 10, 5, 3, 2: a total of 100, so the shares are the values. */
	private static List<Candidate> hundred() {
		return new ArrayList<>(List.of(new Candidate("c", 10.0), new Candidate("a", 50.0), new Candidate("f", 2.0), new Candidate("b", 30.0),
				new Candidate("e", 3.0), new Candidate("d", 5.0)));
	}

	private static RankingDefinition definition(String xml) {
		return RankingDefinition.parse(xml);
	}

	private static List<String> members(List<Group> groups, int i) {
		return groups.get(i).members();
	}

	@Test
	void abcClassesTakeTheElementWhoseShareStartsBelowTheThreshold() {
		List<Group> groups = RankingCalculator.rank(definition("<ranking method=\"abc\"/>"), hundred());
		assertEquals(List.of("A", "B", "C"), groups.stream().map(Group::name).toList());
		// a starts at 0, b at 50 (below 80: A), c at 80 (B), d at 90 (B), e at 95 (C), f at 98
		assertEquals(List.of("a", "b"), members(groups, 0));
		assertEquals(List.of("c", "d"), members(groups, 1));
		assertEquals(List.of("e", "f"), members(groups, 2));
	}

	@Test
	void theElementCrossingTheThresholdIsStillInTheClass() {
		List<Candidate> c = List.of(new Candidate("big", 90.0), new Candidate("small", 10.0));
		List<Group> groups = RankingCalculator.rank(definition("<ranking method=\"abc\"/>"), c);
		assertEquals(List.of("big"), members(groups, 0), "90 % in one element: A is never empty while the total is positive");
		assertEquals(List.of("small"), members(groups, 1), "starts at 90: B");
		assertEquals(List.of(), members(groups, 2));
	}

	@Test
	void emptyAndZeroGoToTheLastClassNegativesAddNothingToTheTotal() {
		List<Candidate> c = new ArrayList<>(hundred());
		c.add(new Candidate("zero", 0.0));
		c.add(new Candidate("none", null));
		c.add(new Candidate("credit", -40.0));
		List<Group> groups = RankingCalculator.rank(definition("<ranking method=\"abc\"/>"), c);
		assertEquals(List.of("a", "b"), members(groups, 0), "the total stays 100: the credit note doesn't shift the shares");
		assertEquals(List.of("e", "f", "credit", "none", "zero"), members(groups, 2), "negatives last by value, then the empty ones by name");
	}

	@Test
	void ownThresholdsAndClasses() {
		List<Group> groups = RankingCalculator.rank(definition("<ranking method=\"abc\" thresholds=\"50\" classes=\"Top,Others\"/>"), hundred());
		assertEquals(List.of("Top", "Others"), groups.stream().map(Group::name).toList());
		assertEquals(List.of("a"), members(groups, 0));
	}

	@Test
	void tiesByName() {
		List<Candidate> c = List.of(new Candidate("y", 5.0), new Candidate("x", 5.0), new Candidate("z", 9.0));
		List<Group> groups = RankingCalculator.rank(definition("<ranking method=\"top\" count=\"3\"/>"), c);
		assertEquals(List.of("z", "x", "y"), members(groups, 0));
	}

	@Test
	void topAndBottomWithTheRest() {
		List<Candidate> c = new ArrayList<>(hundred());
		c.add(new Candidate("empty", null));
		List<Group> top = RankingCalculator.rank(definition("<ranking method=\"top\" count=\"2\" rest=\"Others\"/>"), c);
		assertNull(top.get(0).name());
		assertEquals(List.of("a", "b"), members(top, 0));
		assertEquals("Others", top.get(1).name());
		assertEquals(List.of("c", "d", "e", "f", "empty"), members(top, 1));
		List<Group> bottom = RankingCalculator.rank(definition("<ranking method=\"top\" order=\"bottom\" count=\"2\"/>"), c);
		assertEquals(1, bottom.size(), "no rest unless named");
		assertEquals(List.of("f", "e"), members(bottom, 0), "an empty cell is never in a bottom");
	}

	@Test
	void moreThanThereAre() {
		List<Group> top = RankingCalculator.rank(definition("<ranking method=\"top\" count=\"50\"/>"), hundred());
		assertEquals(6, members(top, 0).size());
	}

	@Test
	void shareTakesTheElementsWhoseShareStartsBelowIt() {
		List<Group> share = RankingCalculator.rank(definition("<ranking method=\"share\" share=\"60\"/>"), hundred());
		assertEquals(List.of("a", "b"), members(share, 0), "b starts at 50");
		List<Group> bottom = RankingCalculator.rank(definition("<ranking method=\"share\" order=\"bottom\" share=\"10\"/>"), hundred());
		assertEquals(List.of("f", "e", "d"), members(bottom, 0), "f 0, e 2, d 5: below 10; c starts at 10");
	}

	@Test
	void nothingPositiveNothingInATopShareAllInTheLastClass() {
		List<Candidate> c = List.of(new Candidate("x", -3.0), new Candidate("y", null));
		assertEquals(List.of(), members(RankingCalculator.rank(definition("<ranking method=\"share\" share=\"80\"/>"), c), 0));
		assertEquals(List.of("x", "y"), members(RankingCalculator.rank(definition("<ranking method=\"abc\"/>"), c), 2));
	}

	@Test
	void conditionInValueOrderEmptyAsZero() {
		List<Candidate> c = new ArrayList<>(hundred());
		c.add(new Candidate("empty", null));
		List<Group> between = RankingCalculator.rank(definition("<ranking method=\"condition\" condition=\"&gt;=10 and &lt;50\" rest=\"R\"/>"), c);
		assertEquals(List.of("b", "c"), members(between, 0));
		assertEquals(List.of("a", "d", "e", "f", "empty"), members(between, 1));
		List<Group> below = RankingCalculator.rank(definition("<ranking method=\"condition\" condition=\"&lt;3\"/>"), c);
		assertEquals(List.of("f", "empty"), members(below, 0));
	}

	@Test
	void conditions() {
		assertTrue(RankingCalculator.Condition.parse(">1000").test(1000.5));
		assertFalse(RankingCalculator.Condition.parse(">1000").test(1000));
		assertTrue(RankingCalculator.Condition.parse(" >= 1,5 AND <> 2").test(1.5));
		assertFalse(RankingCalculator.Condition.parse(">=1.5 and <>2").test(2));
		assertTrue(RankingCalculator.Condition.parse("=-3").test(-3));
		assertThrows(IllegalArgumentException.class, () -> RankingCalculator.Condition.parse("1000"));
		assertThrows(IllegalArgumentException.class, () -> RankingCalculator.Condition.parse(">1 and <5 and <>3"));
		assertThrows(IllegalArgumentException.class, () -> RankingCalculator.Condition.parse(""));
	}

	@Test
	void theConfigurationRoundTrips() {
		RankingDefinition d = definition("<ranking method=\"abc\" base=\"Alle Kunden\" thresholds=\"70, 90\" classes=\"A, B ,C\">"
				+ "<value dimension=\"Kennzahl\" element=\"Umsatz\"/><value dimension=\"Jahr\" element=\"2025\"/></ranking>");
		assertEquals(Method.ABC, d.getMethod());
		assertEquals("Alle Kunden", d.getBase());
		assertEquals(List.of(70.0, 90.0), d.getThresholds());
		assertEquals(List.of("A", "B", "C"), d.getClasses());
		assertEquals(List.of("Kennzahl", "Jahr"), List.copyOf(d.getValues().keySet()));
		assertEquals(d, RankingDefinition.parse(d.toXml()));
		assertNull(d.problem());
		assertTrue(RankingDefinition.isRanking(d.toXml()));
		assertFalse(RankingDefinition.isRanking("<calendar/>"));
		assertFalse(RankingDefinition.isRanking(null));
		RankingDefinition top = definition("<ranking method=\"top\" order=\"bottom\" count=\"5\" rest=\"Others\" members=\"children\"/>");
		assertEquals(top, RankingDefinition.parse(top.toXml()));
		assertEquals(List.of("Others"), top.groupNames());
	}

	@Test
	void problems() {
		assertTrue(definition("<ranking thresholds=\"95,80\"/>").problem().contains("rise"));
		assertTrue(definition("<ranking thresholds=\"80,95\" classes=\"A,B\"/>").problem().contains("3 class names"));
		assertTrue(definition("<ranking thresholds=\"80\" classes=\"A,A\"/>").problem().contains("differ"));
		assertTrue(definition("<ranking method=\"top\" count=\"0\"/>").problem().contains("at least 1"));
		assertTrue(definition("<ranking method=\"share\" share=\"120\"/>").problem().contains("between 0 and 100"));
		assertTrue(definition("<ranking method=\"condition\" condition=\"big\"/>").problem().contains("Not a condition"));
		assertThrows(IllegalArgumentException.class, () -> definition("<ranking method=\"median\"/>"));
		assertThrows(IllegalArgumentException.class, () -> definition("<calendar/>"));
	}
}

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.PickupForecast.Method;
import com.proclos.colibriweb.olap.PickupForecast.Observation;
import com.proclos.joc.ICell.CellType;
import com.proclos.joc.core.Cell;

/** The forecast of a Time Comparison element (mode PROGNOSIS): the pickup methods, their choice, and the forecast cell. */
class PickupForecastTest {

	private static final double EPS = 1e-9;

	@Test
	void similarBuildUpsGiveTheMultiplicativeForecast() {
		// every comparison event doubled from the cut to its final: the target (80 so far) ends at 160
		PickupForecast.Result r = PickupForecast.forecast(80, List.of(new Observation(50, 100), new Observation(100, 200), new Observation(70, 140)));
		assertEquals(Method.MULTIPLICATIVE, r.method());
		assertEquals(160, r.value(), EPS);
		assertEquals(160, r.low(), EPS);
		assertEquals(160, r.high(), EPS);
		assertEquals(3, r.comparisons());
		assertEquals(0.0, r.meanError(), EPS);
		assertEquals(150, r.alternative(), EPS); // additive: 80 + median(50, 100, 70)
	}

	@Test
	void aConstantPickupGivesTheAdditiveForecast() {
		// every comparison event sold 30 more after the cut, whatever it had before: additive fits, multiplicative doesn't
		PickupForecast.Result r = PickupForecast.forecast(5, List.of(new Observation(10, 40), new Observation(50, 80), new Observation(100, 130)));
		assertEquals(Method.ADDITIVE, r.method());
		assertEquals(35, r.value(), EPS);
		assertEquals(0.0, r.meanError(), EPS);
	}

	@Test
	void theMedianKeepsAnExceptionalEventFromDraggingTheForecast() {
		PickupForecast.Result r = PickupForecast.forecast(100,
				List.of(new Observation(100, 200), new Observation(100, 210), new Observation(100, 190), new Observation(100, 2000)));
		assertEquals(Method.MULTIPLICATIVE, r.method());
		assertEquals(205, r.value(), EPS); // median of the ratios 1.9, 2.0, 2.1, 20
		assertEquals(190, r.low(), EPS);
		assertEquals(2000, r.high(), EPS);
	}

	@Test
	void smallValuesAreNotTakenForZero() {
		// totals in thousands: 0.4 sold at the cut is a real build-up (it used to count as 0)
		PickupForecast.Result r = PickupForecast.forecast(0.5, List.of(new Observation(0.4, 0.8), new Observation(0.6, 1.2)));
		assertEquals(Method.MULTIPLICATIVE, r.method());
		assertEquals(1.0, r.value(), EPS);
	}

	@Test
	void nothingSoldYetGivesTheAdditiveForecast() {
		PickupForecast.Result r = PickupForecast.forecast(0, List.of(new Observation(10, 100), new Observation(20, 120)));
		assertEquals(Method.ADDITIVE, r.method());
		assertEquals(95, r.value(), EPS);
	}

	@Test
	void comparisonEventsWithoutSalesAtTheCutDontEnterTheRatio() {
		assertEquals(200, PickupForecast.estimate(Method.MULTIPLICATIVE, 100, List.of(new Observation(0, 500), new Observation(50, 100))), EPS);
		assertNull(PickupForecast.estimate(Method.MULTIPLICATIVE, 100, List.of(new Observation(0, 500))));
	}

	@Test
	void fewerThanTwoComparisonEventsGiveNoForecast() {
		assertNull(PickupForecast.forecast(80, List.of()));
		assertNull(PickupForecast.forecast(80, List.of(new Observation(50, 100))));
	}

	@Test
	void tenAndMoreEventsGiveThe10To90PercentRange() {
		List<Observation> history = java.util.stream.IntStream.rangeClosed(1, 11).mapToObj(i -> new Observation(100, 100 + 10 * i)).toList();
		PickupForecast.Result r = PickupForecast.forecast(100, history);
		assertTrue(r.low() > 110 && r.high() < 210, r.low() + " to " + r.high());
	}

	private static Cell cell(double value) {
		return new Cell(List.of(1, 2), value, CellType.CELL_NUMERIC, null, null);
	}

	private static PrognosisCell comparison(double actual, double fin) {
		PrognosisCell c = new PrognosisCell(cell(fin), null, null);
		c.setActual(cell(actual));
		return c;
	}

	@Test
	void comparisonEventsEndingOnTheSameDayBothCount() {
		PrognosisCell target = new PrognosisCell(cell(80), null, null);
		target.addHistoryCell(11, comparison(50, 100)); // two shows on one day: kept apart by element id
		target.addHistoryCell(12, comparison(50, 300));
		target.addHistoryCell(13, comparison(50, 200));
		assertEquals(320, target.getValue(), EPS); // median ratio 4 (2, 4, 6)
		assertEquals("prognosis", target.getMarkup().getMarkup());
		assertTrue(target.getMarkup().getTitle().contains("3 comparison elements"), target.getMarkup().getTitle());
	}

	@Test
	void tooLittleHistoryShowsTheTotalSoFarMarkedAsNoForecast() {
		PrognosisCell target = new PrognosisCell(cell(80), null, null);
		target.addHistoryCell(11, comparison(50, 100));
		assertEquals(80, target.getValue(), EPS);
		assertEquals("prognosis-none", target.getMarkup().getMarkup());
		assertTrue(target.getMarkup().getTitle().startsWith("No forecast"));
	}

	@Test
	void theBoundsLimitTheForecastAndItsRange() {
		PrognosisCell target = new PrognosisCell(cell(100), 150, null); // at most 150 % of the largest final (200): 300
		target.addHistoryCell(11, comparison(10, 100));
		target.addHistoryCell(12, comparison(10, 200));
		assertEquals(300, target.getValue(), EPS); // unbounded: 100 * median(10, 20) = 1500
		assertTrue(target.getMarkup().getTitle().contains("range 300 to 300"), target.getMarkup().getTitle());
	}

	@Test
	void onlyElementsThatEndedBeforeTodayAreComparisonElements() {
		LocalDate today = LocalDate.of(2026, 10, 29);
		Set<Integer> finished = TimeCompareElement.finishedReferences(
				Map.of(1L, today.minusDays(3), 2L, today, 3L, today.plusDays(10), 4L, today.minusDays(1)), today);
		assertEquals(Set.of(1, 4), finished);
	}
}

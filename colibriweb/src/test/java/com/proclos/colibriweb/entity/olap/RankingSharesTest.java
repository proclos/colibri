package com.proclos.colibriweb.entity.olap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The bars of a ranking widget: percent of the largest value; empty and negative values get none. */
class RankingSharesTest {

	@Test
	void sharesOfTheLargest() {
		assertArrayEquals(new double[] { 100, 50, 33.3 }, Chart.rankingShares(List.of(120.0, 60.0, 40.0)), 0.001);
	}

	@Test
	void emptyAndNegativeValuesHaveNoBar() {
		assertArrayEquals(new double[] { 100, 0, 0, 25 }, Chart.rankingShares(Arrays.asList(8.0, null, -3.0, 2.0)), 0.001);
	}

	@Test
	void nothingPositiveNoBars() {
		assertArrayEquals(new double[] { 0, 0 }, Chart.rankingShares(Arrays.asList(-1.0, null)), 0.001);
		assertArrayEquals(new double[0], Chart.rankingShares(List.of()), 0.001);
	}
}

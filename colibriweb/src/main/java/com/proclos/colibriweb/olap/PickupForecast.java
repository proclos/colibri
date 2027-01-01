package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Forecast of a final total from its build-up so far (the pickup methods of revenue management), for the prognosis of a
 * Time Comparison element: the comparison elements are those of the user's selection whose final is known, each with its
 * total at the same distance from its end ({@code actual}) and its final ({@code fin}).
 * <ul>
 * <li>multiplicative: the target's total times the median of final / actual (elements with an actual of 0 left out);</li>
 * <li>additive: the target's total plus the median of final - actual (steadier while little is sold).</li>
 * </ul>
 * Which one is used is decided by leave-one-out: every comparison element is forecast from the others and compared with
 * its final; the method with the smaller mean absolute percentage error wins, and that error is reported as the
 * forecast's accuracy. No parameters. Fewer than two comparison elements give no forecast.
 */
public final class PickupForecast {

	public enum Method {
		MULTIPLICATIVE, ADDITIVE
	}

	/** A comparison element: its total at the target's distance from the end, and its final total. */
	public record Observation(double actual, double fin) {
	}

	/**
	 * The forecast and how it came about: the spread of the single elements' estimates ({@code low}, {@code high}: min and
	 * max, from ten elements on the 10 and 90 % values), the leave-one-out error (a fraction; null when it couldn't be
	 * computed) and the other method's forecast (null when it has nothing to go by).
	 */
	public record Result(double value, Method method, double low, double high, int comparisons, Double meanError, Double alternative) {
	}

	private PickupForecast() {
	}

	/** The forecast of a target that has {@code actual} so far, or null with fewer than two comparison elements. */
	public static Result forecast(double actual, List<Observation> history) {
		if (history.size() < 2) {
			return null;
		}
		Double multiplicativeError = actual != 0.0 ? leaveOneOutError(Method.MULTIPLICATIVE, history) : null;
		Double additiveError = leaveOneOutError(Method.ADDITIVE, history);
		boolean multiplicative = actual != 0.0 && estimate(Method.MULTIPLICATIVE, actual, history) != null
				&& (additiveError == null || multiplicativeError != null && multiplicativeError <= additiveError);
		Method method = multiplicative ? Method.MULTIPLICATIVE : Method.ADDITIVE;
		List<Double> single = new ArrayList<>();
		for (Observation o : history) {
			Double e = estimate(method, actual, List.of(o));
			if (e != null) {
				single.add(e);
			}
		}
		Collections.sort(single);
		int n = single.size();
		double low = n < 10 ? single.get(0) : single.get((int) Math.floor(0.1 * (n - 1)));
		double high = n < 10 ? single.get(n - 1) : single.get((int) Math.ceil(0.9 * (n - 1)));
		Double alternative = multiplicative ? estimate(Method.ADDITIVE, actual, history) : actual != 0.0 ? estimate(Method.MULTIPLICATIVE, actual, history) : null;
		return new Result(estimate(method, actual, history), method, low, high, history.size(), multiplicative ? multiplicativeError : additiveError, alternative);
	}

	/** The estimate by one method from the given elements, or null when the method has nothing to go by. */
	static Double estimate(Method method, double actual, List<Observation> history) {
		List<Double> values = new ArrayList<>();
		for (Observation o : history) {
			if (method == Method.ADDITIVE) {
				values.add(o.fin() - o.actual());
			} else if (o.actual() != 0.0) {
				values.add(o.fin() / o.actual());
			}
		}
		if (values.isEmpty()) {
			return null;
		}
		double m = median(values);
		return method == Method.ADDITIVE ? actual + m : actual * m;
	}

	/** Mean absolute percentage error of forecasting each element from the others; null when no element could be checked. */
	static Double leaveOneOutError(Method method, List<Observation> history) {
		double sum = 0;
		int count = 0;
		for (int j = 0; j < history.size(); j++) {
			Observation target = history.get(j);
			if (target.fin() == 0.0 || method == Method.MULTIPLICATIVE && target.actual() == 0.0) {
				continue;
			}
			List<Observation> others = new ArrayList<>(history);
			others.remove(j);
			Double predicted = estimate(method, target.actual(), others);
			if (predicted != null) {
				sum += Math.abs(predicted - target.fin()) / Math.abs(target.fin());
				count++;
			}
		}
		return count > 0 ? sum / count : null;
	}

	static double median(List<Double> values) {
		List<Double> sorted = new ArrayList<>(values);
		Collections.sort(sorted);
		int n = sorted.size();
		return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
	}
}

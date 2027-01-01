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

package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.proclos.colibriweb.olap.RankingDefinition.Method;

/**
 * The ranking itself, on values already read (plan {@code olap-abc-analysis.md} §4); the same on every OLAP backend.
 * <ul>
 * <li>A candidate without a value (empty or 0) is "empty": it goes to the last ABC class, is never in a top, a bottom or a
 * share, and meets a condition as 0.</li>
 * <li>Order: value descending (ascending for {@link RankingDefinition#isBottom()}), ties by name.</li>
 * <li>Shares are taken of the sum of the positive values, so that a negative value (a credit note) cannot push a share
 * above 100 %; a negative value adds nothing to the running sum.</li>
 * <li>An element's share <i>starts</i> at the running sum before it: it belongs to the first class whose threshold its start
 * lies below (so the element crossing 80 % is still A, and A is never empty while the total is positive); a share cut takes
 * the elements whose start lies below the share.</li>
 * </ul>
 */
public final class RankingCalculator {

	/** A candidate and its value; null for an empty cell. */
	public record Candidate(String name, Double value) {
	}

	/** A part of the result: an ABC class or the rest ({@code name}), or the selected elements themselves ({@code name} null). */
	public record Group(String name, List<String> members) {
	}

	private RankingCalculator() {
	}

	/**
	 * The groups of the ranking, in the order the tree shows them: the ABC classes (every class, empty ones too), or the
	 * selected elements (name null) followed by the rest when the definition names one.
	 */
	public static List<Group> rank(RankingDefinition definition, List<Candidate> candidates) {
		List<Candidate> valued = new ArrayList<>();
		List<Candidate> empty = new ArrayList<>();
		for (Candidate c : candidates) {
			if (c.value() == null || c.value() == 0.0 || c.value().isNaN()) {
				empty.add(c);
			} else {
				valued.add(c);
			}
		}
		Comparator<Candidate> byValue = Comparator.comparingDouble(Candidate::value);
		Comparator<Candidate> order = (definition.getMethod() != Method.ABC && definition.isBottom() ? byValue : byValue.reversed())
				.thenComparing(Candidate::name);
		valued.sort(order);
		empty.sort(Comparator.comparing(Candidate::name));
		double total = 0;
		for (Candidate c : valued) {
			total += Math.max(0, c.value());
		}
		switch (definition.getMethod()) {
			case ABC: {
				List<String> classes = definition.getClasses();
				List<Double> thresholds = definition.getThresholds();
				List<List<String>> members = new ArrayList<>();
				for (int i = 0; i < classes.size(); i++) {
					members.add(new ArrayList<>());
				}
				double running = 0;
				for (Candidate c : valued) {
					double start = total > 0 ? running / total * 100 : 100;
					int k = 0;
					while (k < thresholds.size() && start >= thresholds.get(k)) {
						k++;
					}
					members.get(Math.min(k, classes.size() - 1)).add(c.name());
					running += Math.max(0, c.value());
				}
				empty.forEach(c -> members.get(classes.size() - 1).add(c.name()));
				List<Group> result = new ArrayList<>();
				for (int i = 0; i < classes.size(); i++) {
					result.add(new Group(classes.get(i), members.get(i)));
				}
				return result;
			}
			case TOP:
				return withRest(definition, valued.subList(0, Math.min(definition.getCount(), valued.size())).stream().map(Candidate::name).toList(), valued,
						empty);
			case SHARE: {
				List<String> selected = new ArrayList<>();
				double running = 0;
				for (Candidate c : valued) {
					if (total <= 0 || running / total * 100 >= definition.getShare()) {
						break;
					}
					selected.add(c.name());
					running += Math.max(0, c.value());
				}
				return withRest(definition, selected, valued, empty);
			}
			case CONDITION: {
				Condition condition = Condition.parse(definition.getCondition());
				List<Candidate> all = new ArrayList<>(valued);
				all.addAll(empty);
				all.sort(Comparator.<Candidate>comparingDouble(c -> c.value() != null && !c.value().isNaN() ? c.value() : 0.0).reversed()
						.thenComparing(Candidate::name));
				List<String> selected = all.stream().filter(c -> condition.test(c.value() != null && !c.value().isNaN() ? c.value() : 0.0))
						.map(Candidate::name).toList();
				return withRest(definition, selected, all, List.of());
			}
			default:
				throw new IllegalStateException(definition.getMethod().name());
		}
	}

	private static List<Group> withRest(RankingDefinition definition, List<String> selected, List<Candidate> ordered, List<Candidate> empty) {
		List<Group> result = new ArrayList<>();
		result.add(new Group(null, List.copyOf(selected)));
		if (definition.getRest() != null) {
			java.util.Set<String> taken = new java.util.HashSet<>(selected);
			List<String> rest = new ArrayList<>();
			ordered.stream().map(Candidate::name).filter(n -> !taken.contains(n)).forEach(rest::add);
			empty.forEach(c -> rest.add(c.name()));
			result.add(new Group(definition.getRest(), rest));
		}
		return result;
	}

	/**
	 * A condition on a value: one or two comparisons joined by "and", each an operator ({@code > >= < <= = <>}, also
	 * {@code == !=}) and a number ({@code >1000}, {@code >=100 and <1000}; a decimal comma is read as a point).
	 */
	public record Condition(List<String> operators, List<Double> bounds) {

		private static final Pattern PART = Pattern.compile("\\s*(>=|<=|<>|!=|==|=|>|<)\\s*(-?[0-9]+(?:[.,][0-9]+)?)\\s*");

		public static Condition parse(String text) {
			if (text == null || text.isBlank()) {
				throw new IllegalArgumentException("The condition is empty");
			}
			List<String> operators = new ArrayList<>();
			List<Double> bounds = new ArrayList<>();
			for (String part : text.toLowerCase(Locale.ROOT).split("\\band\\b")) {
				Matcher m = PART.matcher(part);
				if (!m.matches()) {
					throw new IllegalArgumentException("Not a condition: " + text + " (e.g. >1000, or >=100 and <1000)");
				}
				operators.add(m.group(1));
				bounds.add(Double.parseDouble(m.group(2).replace(',', '.')));
			}
			if (operators.size() > 2) {
				throw new IllegalArgumentException("A condition has one or two comparisons: " + text);
			}
			return new Condition(operators, bounds);
		}

		public boolean test(double value) {
			for (int i = 0; i < operators.size(); i++) {
				double b = bounds.get(i);
				boolean ok = switch (operators.get(i)) {
					case ">" -> value > b;
					case ">=" -> value >= b;
					case "<" -> value < b;
					case "<=" -> value <= b;
					case "=", "==" -> value == b;
					default -> value != b; // <> and !=
				};
				if (!ok) {
					return false;
				}
			}
			return true;
		}
	}
}

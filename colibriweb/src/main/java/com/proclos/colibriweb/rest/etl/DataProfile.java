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

package com.proclos.colibriweb.rest.etl;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.util.NumberText;

/**
 * The profile of a read's rows for the design of a dimensional model (plan ai-mcp-integration §6.2): per column its
 * type, empty and distinct values, and what it shows of the values by cardinality (data minimisation,
 * 2026-12-01): every value of a column with few values, the most frequent of a column with some, only the shape
 * (length, character pattern) of one with many; numbers and dates as ranges. Between columns with few enough values,
 * functional dependencies (each value of A has one value of B), the candidates for levels of a hierarchy. Memory is
 * bounded: value counts stop at {@link #DISTINCT_CAP} per column, dependencies are followed only below the top limit.
 */
final class DataProfile {

	/** Default and maximum: columns with up to this many distinct values show every value. */
	static final int ALL_VALUES = 50;
	/** Default and maximum: columns with up to this many distinct values show the most frequent ones. */
	static final int TOP_VALUES = 1000;
	static final int TOP_COUNT = 10;
	/** Distinct values are counted up to this many per column; above it the column has "many". */
	static final int DISTINCT_CAP = 10_000;
	private static final int PATTERN_CAP = 50;
	/** Dependencies are followed between at most this many columns (the first with few values). */
	private static final int MAX_DEPENDENCY_COLUMNS = 40;

	private static final List<DateTimeFormatter> DATE_FORMATS = List.of(DateTimeFormatter.ISO_LOCAL_DATE, DateTimeFormatter.ofPattern("dd.MM.yyyy"),
			DateTimeFormatter.ofPattern("d.M.yyyy"));
	private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(DateTimeFormatter.ISO_LOCAL_DATE_TIME,
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss[.SSS][.SS][.S]"), DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm[:ss]"));

	private final List<String> names;
	private final List<ColumnStats> columns = new ArrayList<>();
	private final int allValues;
	private final int topValues;
	private long rows;
	/** The dependencies {@link #render} found. */
	private final List<EtlPayloads.ColumnDependency> found = new ArrayList<>();
	/** dependency[a][b]: how far each value of a has one value of b; null where not followed (a == b, or given up). */
	private final Dependency[][] dependency;

	/** A dependency's state: the first value of b seen per value of a, and the values of a seen with a second b. */
	private static final class Dependency {
		final Map<String, String> parent = new HashMap<>();
		/** Value of a → a second value of b (an example of the conflict). */
		final Map<String, String> conflicts = new LinkedHashMap<>();
	}

	/** A dependency with more conflicting values than this is given up (no hierarchy). */
	private static final int MAX_CONFLICTS = 200;
	/** Values that occur in two columns: shown as examples. */
	private static final int OVERLAP_EXAMPLES = 3;

	DataProfile(List<String> names, int allValues, int topValues) {
		this.names = List.copyOf(names);
		this.allValues = Math.max(0, Math.min(allValues, ALL_VALUES));
		this.topValues = Math.max(this.allValues, Math.min(topValues, TOP_VALUES));
		for (String n : names) {
			columns.add(new ColumnStats(n));
		}
		int d = Math.min(names.size(), MAX_DEPENDENCY_COLUMNS);
		dependency = new Dependency[d][d];
		for (int a = 0; a < d; a++) {
			for (int b = 0; b < d; b++) {
				if (a != b) {
					dependency[a][b] = new Dependency();
				}
			}
		}
	}

	void add(List<?> values) {
		rows++;
		String[] text = new String[columns.size()];
		for (int i = 0; i < columns.size(); i++) {
			Object v = i < values.size() ? values.get(i) : null;
			text[i] = columns.get(i).add(v);
		}
		for (int a = 0; a < dependency.length; a++) {
			for (int b = 0; b < dependency.length; b++) {
				Dependency dep = dependency[a][b];
				if (dep == null) {
					continue;
				}
				if (columns.get(a).distinctOver(topValues) || columns.get(b).distinctOver(topValues)) {
					dependency[a][b] = null;
					continue;
				}
				String seen = dep.parent.putIfAbsent(text[a], text[b]);
				if (seen != null && !seen.equals(text[b])) {
					dep.conflicts.putIfAbsent(text[a], text[b]);
					if (dep.conflicts.size() > MAX_CONFLICTS) {
						dependency[a][b] = null;
					}
				}
			}
		}
	}

	long rows() {
		return rows;
	}

	/** The profile as Markdown; {@code complete}: every row was read. */
	String render(boolean complete, String stoppedBy) {
		StringBuilder out = new StringBuilder();
		out.append(rows).append(" rows ").append(complete ? "(all there are)" : "read (" + stoppedBy + "; the figures are of these rows)").append(", ")
				.append(columns.size()).append(" columns.\n\n");
		for (ColumnStats c : columns) {
			c.render(out, rows, allValues, topValues);
		}
		dependencies(out);
		overlaps(out);
		return out.toString();
	}

	/** Both columns have more than one and at most topValues values: dependencies between them are meaningful. */
	private boolean followed(int a, int b) {
		ColumnStats ca = columns.get(a);
		ColumnStats cb = columns.get(b);
		return dependency[a][b] != null && rows > 0 && ca.distinct() > 1 && cb.distinct() > 1 && !ca.distinctOver(topValues) && !cb.distinctOver(topValues)
				&& !ca.decimalValues() && !cb.decimalValues();
	}

	private void dependencies(StringBuilder out) {
		found.clear();
		int d = dependency.length;
		boolean[][] holds = new boolean[d][d];
		for (int a = 0; a < d; a++) {
			for (int b = 0; b < d; b++) {
				holds[a][b] = followed(a, b) && dependency[a][b].conflicts.isEmpty();
			}
		}
		List<String> hierarchy = new ArrayList<>();
		List<String> same = new ArrayList<>();
		List<String> almost = new ArrayList<>();
		for (int a = 0; a < d; a++) {
			for (int b = 0; b < d; b++) {
				if (!holds[a][b]) {
					// nearly: a few values of a under several b, a has more values than b (a child level below b)
					if (followed(a, b) && columns.get(a).distinct() > columns.get(b).distinct()) {
						Dependency dep = dependency[a][b];
						int n = dep.conflicts.size();
						if (2 * n < columns.get(a).distinct()) {
							found.add(dependency("mostly", a, b, n));
							almost.add(names.get(a) + " → " + names.get(b) + " except " + n + " of " + columns.get(a).distinct() + " values ("
									+ dep.conflicts.entrySet().stream().limit(3)
											.map(e -> e.getKey() + " with " + dep.parent.get(e.getKey()) + " and " + e.getValue()).reduce((x, y) -> x + "; " + y)
											.orElse("")
									+ (n > 3 ? "; …" : "") + ")");
						}
					}
					continue;
				}
				if (holds[b][a]) {
					if (a < b) {
						found.add(dependency("oneToOne", a, b, 0));
						same.add(names.get(a) + " ↔ " + names.get(b) + " (" + columns.get(a).distinct() + " values)");
					}
					continue;
				}
				// only direct steps: no c with a → c → b (c not the same as a or b)
				boolean direct = true;
				for (int c = 0; c < d && direct; c++) {
					if (c != a && c != b && holds[a][c] && holds[c][b] && !holds[c][a] && !holds[b][c]) {
						direct = false;
					}
				}
				if (direct) {
					found.add(dependency("parent", a, b, 0));
					hierarchy.add(names.get(a) + " → " + names.get(b) + " (" + columns.get(a).distinct() + " → " + columns.get(b).distinct() + ")");
				}
			}
		}
		out.append("## Dependencies between columns with up to ").append(topValues).append(" values\n\n");
		List<String> skipped = new ArrayList<>();
		for (int i = 0; i < d; i++) {
			ColumnStats c = columns.get(i);
			if (c.decimalValues() && c.distinct() > 1 && !c.distinctOver(topValues)) {
				skipped.add(names.get(i));
			}
		}
		if (!skipped.isEmpty()) {
			out.append("Left out: ").append(String.join(", ", skipped))
					.append(" (numbers with decimals: values such as amounts or sizes, measures or attributes rather than levels).\n\n");
		}
		if (hierarchy.isEmpty() && same.isEmpty() && almost.isEmpty()) {
			out.append("None found.\n\n");
			return;
		}
		if (!hierarchy.isEmpty()) {
			out.append("Each value of the left column has exactly one of the right (candidates for levels of a hierarchy, child → parent):\n\n");
			hierarchy.forEach(h -> out.append("- ").append(h).append('\n'));
			out.append('\n');
		}
		if (!same.isEmpty()) {
			out.append("One to one (the same thing twice, e.g. a code and its name: element name and attribute):\n\n");
			same.forEach(h -> out.append("- ").append(h).append('\n'));
			out.append('\n');
		}
		if (!almost.isEmpty()) {
			out.append("Mostly child → parent, but some values occur with several parents. As element names they are not unique (a technical name "
					+ "is needed, the readable one goes to the attribute Name), or the data have errors:\n\n");
			almost.forEach(h -> out.append("- ").append(h).append('\n'));
			out.append('\n');
		}
	}

	private EtlPayloads.ColumnDependency dependency(String kind, int a, int b, int exceptions) {
		EtlPayloads.ColumnDependency dep = new EtlPayloads.ColumnDependency();
		dep.kind = kind;
		dep.from = names.get(a);
		dep.to = names.get(b);
		dep.exceptions = exceptions;
		return dep;
	}

	/** The profile with its text ({@link #render}, which finds the dependencies). */
	EtlPayloads.Profile result(boolean complete, String stoppedBy) {
		EtlPayloads.Profile p = new EtlPayloads.Profile();
		p.report = render(complete, stoppedBy);
		p.rows = rows;
		p.complete = complete;
		p.columns = columns.stream().map(c -> c.result(allValues, topValues)).toList();
		p.dependencies = found;
		return p;
	}

	/** Values that occur in two text columns with few values: as elements of one dimension they would not be unique. */
	private void overlaps(StringBuilder out) {
		List<String> found = new ArrayList<>();
		for (int a = 0; a < columns.size(); a++) {
			for (int b = a + 1; b < columns.size(); b++) {
				ColumnStats ca = columns.get(a);
				ColumnStats cb = columns.get(b);
				// flags (ja/nein in two columns) are no levels: both need more than two values
				if (!ca.type().startsWith("text") || !cb.type().startsWith("text") || ca.distinctOver(topValues) || cb.distinctOver(topValues)
						|| ca.distinct() <= 2 || cb.distinct() <= 2) {
					continue;
				}
				List<String> shared = ca.counts.keySet().stream().filter(cb.counts::containsKey).sorted().toList();
				// the same values in both (one to one with equal texts): one column twice, not a collision
				if (shared.isEmpty() || shared.size() == ca.counts.size() && shared.size() == cb.counts.size()) {
					continue;
				}
				found.add(ca.name + " and " + cb.name + ": " + shared.size() + " (" + String.join(", ", shared.subList(0, Math.min(OVERLAP_EXAMPLES, shared.size())))
						+ (shared.size() > OVERLAP_EXAMPLES ? ", …" : "") + ")");
			}
		}
		if (found.isEmpty()) {
			return;
		}
		out.append("## Values in two columns\n\nThese values occur in both columns; as elements of one dimension (e.g. two levels) "
				+ "their names would not be unique:\n\n");
		found.forEach(f -> out.append("- ").append(f).append('\n'));
		out.append('\n');
	}

	/** The statistics of one column. */
	static final class ColumnStats {

		final String name;
		long empty;
		long numbers;
		long dates;
		long texts;
		long leadingZeros;
		/** Value → count, up to {@link #DISTINCT_CAP}; then {@link #overflow}. */
		final Map<String, Long> counts = new HashMap<>();
		boolean overflow;
		long rowsAtOverflow;
		final Map<String, Long> patterns = new LinkedHashMap<>();
		boolean manyPatterns;
		int minLength = Integer.MAX_VALUE;
		int maxLength;
		BigDecimal min;
		BigDecimal max;
		BigDecimal sum = BigDecimal.ZERO;
		long zeros;
		long negatives;
		boolean decimals;
		LocalDate firstDate;
		LocalDate lastDate;
		boolean timeOfDay;
		boolean notFirstOfMonth;
		boolean notJanuary;
		final java.util.Set<Long> months = new java.util.HashSet<>();

		ColumnStats(String name) {
			this.name = name;
		}

		/** Every value is a number and some have decimals: a value (amount, size), not the level of a hierarchy. */
		boolean decimalValues() {
			return decimals && numbers > 0 && dates == 0 && texts == 0;
		}

				boolean distinctOver(int limit) {
			return overflow || counts.size() > limit;
		}

		int distinct() {
			return counts.size();
		}

		/** Counts the value; returns its text (empty: ""). */
		String add(Object v) {
			String text = v == null ? "" : v instanceof TemporalAccessor || v instanceof java.util.Date ? dateText(v) : v.toString().trim();
			if (text.isEmpty()) {
				empty++;
				return "";
			}
			if (!overflow) {
				counts.merge(text, 1L, Long::sum);
				if (counts.size() > DISTINCT_CAP) {
					overflow = true;
					rowsAtOverflow = numbers + dates + texts + 1;
					counts.clear();
				}
			}
			minLength = Math.min(minLength, text.length());
			maxLength = Math.max(maxLength, text.length());
			if (!manyPatterns) {
				String p = pattern(text);
				if (patterns.containsKey(p) || patterns.size() < PATTERN_CAP) {
					patterns.merge(p, 1L, Long::sum);
				} else {
					manyPatterns = true;
				}
			}
			BigDecimal n = v instanceof Number num ? toDecimal(num) : NumberText.parse(text);
			if (n != null) {
				numbers++;
				if (!(v instanceof Number) && text.length() > 1 && text.startsWith("0") && !text.startsWith("0.") && !text.startsWith("0,")) {
					leadingZeros++;
				}
				min = min == null || n.compareTo(min) < 0 ? n : min;
				max = max == null || n.compareTo(max) > 0 ? n : max;
				sum = sum.add(n);
				if (n.signum() == 0) {
					zeros++;
				} else if (n.signum() < 0) {
					negatives++;
				}
				if (n.stripTrailingZeros().scale() > 0) {
					decimals = true;
				}
				return text;
			}
			LocalDateTime d = v instanceof java.util.Date date ? toDateTime(date) : parseDate(text);
			if (d != null) {
				dates++;
				LocalDate day = d.toLocalDate();
				firstDate = firstDate == null || day.isBefore(firstDate) ? day : firstDate;
				lastDate = lastDate == null || day.isAfter(lastDate) ? day : lastDate;
				timeOfDay |= d.toLocalTime().toSecondOfDay() != 0;
				notFirstOfMonth |= day.getDayOfMonth() != 1;
				notJanuary |= day.getMonthValue() != 1;
				months.add(day.getYear() * 12L + day.getMonthValue() - 1);
				return text;
			}
			texts++;
			return text;
		}

		private static String dateText(Object v) {
			if (v instanceof java.util.Date d) {
				LocalDateTime t = toDateTime(d);
				return t.toLocalTime().toSecondOfDay() == 0 ? t.toLocalDate().toString() : t.toString();
			}
			return v.toString();
		}

		/** java.sql.Date has no instant (toInstant throws). */
		private static LocalDateTime toDateTime(java.util.Date d) {
			if (d instanceof java.sql.Date sql) {
				return sql.toLocalDate().atStartOfDay();
			}
			return LocalDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault());
		}

		void render(StringBuilder out, long rows, int allValues, int topValues) {
			long filled = rows - empty;
			out.append("## ").append(name).append('\n');
			String type = type();
			out.append("- type: ").append(type);
			if (empty > 0) {
				out.append("; empty: ").append(empty).append(" (").append(percent(empty, rows)).append(')');
			}
			out.append('\n');
			if (filled == 0) {
				out.append('\n');
				return;
			}
			if (overflow) {
				out.append("- distinct: more than ").append(DISTINCT_CAP);
				if (rowsAtOverflow > 0 && rowsAtOverflow <= DISTINCT_CAP + 1) {
					out.append(", every value different at that point (a key or free text)");
				}
				out.append('\n');
			} else {
				out.append("- distinct: ").append(counts.size());
				if (counts.size() == filled && filled > 1) {
					out.append(", each value once (a key?)");
				}
				out.append('\n');
			}
			if ("number".equals(type)) {
				out.append("- range: ").append(plain(min)).append(" … ").append(plain(max)).append(", sum ").append(plain(sum)).append(", average ")
						.append(plain(sum.divide(BigDecimal.valueOf(numbers), 4, java.math.RoundingMode.HALF_UP))).append(decimals ? ", with decimals" : ", whole numbers");
				if (zeros > 0) {
					out.append(", zeros ").append(percent(zeros, filled));
				}
				if (negatives > 0) {
					out.append(", negative ").append(negatives).append(" (").append(percent(negatives, filled)).append(')');
				}
				out.append('\n');
			} else if ("date".equals(type) || "date and time".equals(type)) {
				out.append("- range: ").append(firstDate).append(" … ").append(lastDate).append(", granularity ")
						.append(!notFirstOfMonth ? (!notJanuary ? "year" : "month") : timeOfDay ? "time of day" : "day");
				long span = ChronoUnit.MONTHS.between(firstDate.withDayOfMonth(1), lastDate.withDayOfMonth(1)) + 1;
				if (span > months.size()) {
					out.append(", ").append(span - months.size()).append(" of ").append(span).append(" months without a value");
				}
				out.append('\n');
			}
			if (!overflow && counts.size() <= allValues) {
				out.append("- values: ").append(values(counts.size())).append('\n');
			} else if (!overflow && counts.size() <= topValues) {
				out.append("- most frequent: ").append(values(TOP_COUNT)).append('\n');
			} else if (!"number".equals(type) && !type.startsWith("date")) {
				out.append("- shape: length ").append(minLength).append(minLength == maxLength ? "" : "–" + maxLength).append("; ");
				if (manyPatterns) {
					out.append("many character patterns (free text)");
				} else {
					out.append("patterns ").append(patterns.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(3)
							.map(e -> "`" + (e.getKey().length() > 40 ? e.getKey().substring(0, 40) + "…" : e.getKey()) + "` " + percent(e.getValue(), filled))
							.toList().toString().replace("[", "").replace("]", ""));
				}
				out.append(" (A upper case, a lower case, 9 digit, + repeated)\n");
			}
			out.append('\n');
		}

		EtlPayloads.ProfiledColumn result(int allValues, int topValues) {
			EtlPayloads.ProfiledColumn c = new EtlPayloads.ProfiledColumn();
			c.name = name;
			c.type = type();
			c.empty = empty;
			c.distinct = overflow ? null : counts.size();
			if ("number".equals(c.type)) {
				c.min = plain(min);
				c.max = plain(max);
				c.sum = sum;
			} else if (firstDate != null && c.type.startsWith("date")) {
				c.min = firstDate.toString();
				c.max = lastDate.toString();
			}
			if (maxLength > 0) {
				c.minLength = minLength;
				c.maxLength = maxLength;
			}
			if (!overflow && counts.size() <= topValues) {
				c.values = new LinkedHashMap<>();
				frequent(counts.size() <= allValues ? counts.size() : TOP_COUNT).forEach(e -> c.values.put(e.getKey(), e.getValue()));
				c.allValues = c.values.size() == counts.size();
			}
			return c;
		}

		String type() {
			long filled = numbers + dates + texts;
			if (filled == 0) {
				return "empty";
			}
			if (numbers == filled) {
				return leadingZeros > 0 ? "text (digits, some with leading zeros: a code)" : "number";
			}
			if (dates == filled) {
				return timeOfDay ? "date and time" : "date";
			}
			if (texts == filled) {
				return "text";
			}
			return "text (mixed: " + numbers + " numbers, " + dates + " dates, " + texts + " texts)";
		}

		private String values(int limit) {
			return frequent(limit).map(e -> e.getKey() + " (" + e.getValue() + ")").reduce((a, b) -> a + ", " + b).orElse("");
		}

		private java.util.stream.Stream<Map.Entry<String, Long>> frequent(int limit) {
			return counts.entrySet().stream()
					.sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey(Comparator.naturalOrder())))
					.limit(limit);
		}
	}

	/** The character pattern: digits 9, upper case A, lower case a, a run of one class shortened to it and +. */
	static String pattern(String text) {
		StringBuilder p = new StringBuilder();
		char last = 0;
		boolean repeated = false;
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			char cls = Character.isDigit(ch) ? '9' : Character.isUpperCase(ch) ? 'A' : Character.isLetter(ch) ? 'a' : Character.isWhitespace(ch) ? ' ' : ch;
			if (cls == last && (cls == '9' || cls == 'A' || cls == 'a')) {
				if (!repeated) {
					p.append('+');
					repeated = true;
				}
				continue;
			}
			p.append(cls);
			last = cls;
			repeated = false;
		}
		return p.toString();
	}

	static LocalDateTime parseDate(String text) {
		if (text.length() < 6 || text.length() > 30 || !Character.isDigit(text.charAt(0))) {
			return null;
		}
		for (DateTimeFormatter f : DATE_TIME_FORMATS) {
			try {
				return LocalDateTime.parse(text, f);
			} catch (DateTimeParseException e) {
				// next
			}
		}
		for (DateTimeFormatter f : DATE_FORMATS) {
			try {
				return LocalDate.parse(text, f).atStartOfDay();
			} catch (DateTimeParseException e) {
				// next
			}
		}
		return null;
	}

	private static BigDecimal toDecimal(Number n) {
		try {
			return n instanceof BigDecimal b ? b : new BigDecimal(n.toString());
		} catch (NumberFormatException e) {
			return null; // NaN, Infinity
		}
	}

	private static final ThreadLocal<DecimalFormat> PLAIN = ThreadLocal
			.withInitial(() -> new DecimalFormat("0.####", DecimalFormatSymbols.getInstance(Locale.ROOT)));

	private static String plain(BigDecimal n) {
		return n == null ? "" : PLAIN.get().format(n);
	}

	private static String percent(long part, long whole) {
		if (whole == 0) {
			return "0 %";
		}
		double p = 100.0 * part / whole;
		return (p < 1 && part > 0 ? "<1" : String.valueOf(Math.round(p))) + " %";
	}
}

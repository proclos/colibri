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

package com.proclos.etl.components.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.calendar.CalendarModel.Period;
import com.proclos.etl.components.calendar.CalendarModel.Unit;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelDescriptor;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Options;
import com.proclos.etl.components.extract.CalendarGenerator;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;

/**
 * {@link CalendarModel} against the generator of the {@code Calendar} extract: the names it gives are the names of the
 * generated elements, every day's ancestors are the elements it names, every element's days are the period it
 * computes, and the attribute values are its {@code format}.
 */
class CalendarModelTest {

	/** As on stage (Rechnungsdatum): root, years newest first, months, days, an attribute iso. */
	static final String STAGE = calendar("de", "", """
			<root><pattern>'Alle Jahre'</pattern></root>
			<years invertOrder="true"><start>2016</start><end>2026</end><pattern>yyyy</pattern></years>
			<months><pattern>MM.yyyy</pattern><attributes><attribute name="iso"><pattern>yyyy-MM</pattern></attribute></attributes></months>
			<days><pattern>dd.MM.yyyy</pattern><attributes><attribute name="iso"><pattern>yyyy-MM-dd</pattern></attribute>
			  <attribute name="weekday"><pattern>EEEE</pattern><language>en</language></attribute></attributes></days>
			""");

	static final String HALF_AND_QUARTERS = calendar("en", "", """
			<years><start>2024</start><end>2027</end><pattern>yyyy</pattern></years>
			<halfyears><pattern>yyyy 'H'q</pattern></halfyears>
			<quarters><pattern>yyyy 'Q'Q</pattern></quarters>
			<months><pattern>MMM yyyy</pattern></months>
			<days><pattern>yyyy-MM-dd</pattern></days>
			""");

	static String fiscal(int offset) {
		return calendar("de", "<monthsOffset>" + offset + "</monthsOffset>", """
				<root><pattern>'All'</pattern></root>
				<years><start>2024</start><end>2026</end><pattern>'FY' yyyy</pattern></years>
				<quarters><pattern>'FY' yyyy 'Q'Q</pattern></quarters>
				<months><pattern>MM.yyyy '(FM 'OMM')'</pattern></months>
				<days><pattern>dd.MM.yyyy</pattern><attributes><attribute name="fy"><pattern>Oyyyy/OQ</pattern></attribute></attributes></days>
				""");
	}

	/** Weeks below years, weeks from Sunday, week zero numbering ({@code v}). */
	static final String WEEKS_IN_YEARS = calendar("en", "<firstDayOfWeek>sunday</firstDayOfWeek><minDaysInWeek>1</minDaysInWeek>", """
			<years><start>2025</start><end>2027</end><pattern>yyyy</pattern></years>
			<weeks><pattern>yyyy-'W'vv</pattern></weeks>
			<days><pattern>dd.MM.yyyy</pattern></days>
			""");

	/** Weeks below months, week of the month ({@code W}). */
	static final String WEEKS_IN_MONTHS = calendar("de", "", """
			<years><start>2025</start><end>2027</end><pattern>yyyy</pattern></years>
			<months><pattern>MM.yyyy</pattern></months>
			<weeks><pattern>MM.yyyy 'W'W</pattern></weeks>
			<days><pattern>dd.MM.yyyy</pattern></days>
			""");

	/** Complete weeks across the turn of the year ({@code YYYY}, {@code ww}): the generator merges the two halves. */
	static final String COMPLETE_WEEKS = calendar("de", "<firstDayOfWeek>monday</firstDayOfWeek><minDaysInWeek>4</minDaysInWeek>", """
			<years><start>2025</start><end>2027</end><pattern>yyyy</pattern></years>
			<weeks><pattern>YYYY-'W'ww</pattern></weeks>
			<days><pattern>dd.MM.yyyy</pattern></days>
			""");

	static String calendar(String language, String options, String levels) {
		return "<extract name=\"Time\" type=\"Calendar\"><options><language>" + language + "</language>" + options + "</options><levels>" + levels
				+ "</levels></extract>";
	}

	static CalendarExtractConfigurator configurator(String xml) throws Exception {
		CalendarExtractConfigurator c = new CalendarExtractConfigurator();
		c.setXML(XMLUtil.stringTojdom(xml), new ArrayList<>());
		c.configure();
		return c;
	}

	static CalendarModel model(String xml) throws Exception {
		return CalendarModel.of(configurator(xml));
	}

	/** The generator's tree of the calendar (its own configurator: the generator changes a weeks level's pattern). */
	static ITreeManager tree(String xml) throws Exception {
		CalendarExtractConfigurator c = configurator(xml);
		Options options = c.getOptions();
		return new CalendarGenerator(c.getLevels(options), options, new TreeManager("Time"), null).buildTree();
	}

	static LocalDate d(int year, int month, int day) {
		return LocalDate.of(year, month, day);
	}

	/** Per day leaf: its date (by the model) and the names of its ancestors from the root down to it. */
	static Map<LocalDate, List<String>> chains(ITreeManager tree, CalendarModel model) throws Exception {
		Map<LocalDate, List<String>> result = new HashMap<>();
		LevelDescriptor days = model.level(Levels.days);
		for (ITreeElement e : tree.getElements()) {
			if (e.getChildCount() > 0) {
				continue;
			}
			LocalDate date = model.dateOf(days, e.getName()).orElseThrow(() -> new AssertionError("no date for " + e.getName()));
			List<String> chain = new ArrayList<>();
			for (ITreeElement p = e; p != null; p = p.getParents().length > 0 ? p.getParents()[0] : null) {
				chain.add(0, p.getName());
			}
			result.put(date, chain);
		}
		return result;
	}

	/** The names the model gives a day on every level, root down to days. */
	static List<String> expected(CalendarModel model, LocalDate date) {
		List<String> names = new ArrayList<>();
		for (LevelDescriptor level : model.levels()) {
			names.add(level.getName() == Levels.root ? level.getPattern().replace("'", "") : model.nameOf(level, date));
		}
		return names;
	}

	static void assertSameTree(String xml) throws Exception {
		CalendarModel model = model(xml);
		Map<LocalDate, List<String>> chains = chains(tree(xml), model);
		Set<LocalDate> days = new TreeSet<>();
		for (LocalDate day = model.firstDay(); !day.isAfter(model.lastDay()); day = day.plusDays(1)) {
			days.add(day);
			assertEquals(expected(model, day), chains.get(day), "the elements above " + day);
		}
		assertEquals(days, new TreeSet<>(chains.keySet()), "the days generated are the days from firstDay to lastDay");
	}

	@Test
	void namesAndAncestorsAreTheGenerators() throws Exception {
		assertSameTree(STAGE);
		assertSameTree(HALF_AND_QUARTERS);
		assertSameTree(WEEKS_IN_YEARS);
		assertSameTree(WEEKS_IN_MONTHS);
		for (int offset : new int[] { 3, 6, -2 }) {
			assertSameTree(fiscal(offset));
		}
	}

	@Test
	void completeWeeksKeepTheirName() throws Exception {
		// the generator moves the days of a week across the turn of the year below one of the two years, so only the
		// week above each day is the model's
		CalendarModel model = model(COMPLETE_WEEKS);
		ITreeManager tree = tree(COMPLETE_WEEKS);
		for (ITreeElement e : tree.getElements()) {
			if (e.getChildCount() == 0) {
				LocalDate date = model.dateOf(model.level(Levels.days), e.getName()).orElseThrow();
				assertEquals(model.nameOf(model.level(Levels.weeks), date), e.getParents()[0].getName(), "the week of " + date);
			}
		}
		// the generator names complete weeks with y/v first, but no longer by changing the configuration's level
		CalendarExtractConfigurator c = configurator(COMPLETE_WEEKS);
		Options options = c.getOptions();
		List<LevelDescriptor> levels = c.getLevels(options);
		new CalendarGenerator(levels, options, new TreeManager("Time"), null).buildTree();
		assertEquals("YYYY-'W'ww", levels.stream().filter(l -> l.getName() == Levels.weeks).findFirst().orElseThrow().getPattern());
		assertEquals("2026-W53", model.nameOf(model.level(Levels.weeks), d(2027, 1, 3)), "ISO week 53 of 2026 ends on Sunday 3 January 2027");
		assertEquals("2027-W01", model.nameOf(model.level(Levels.weeks), d(2027, 1, 4)));
	}

	/** Every element's days are the model's period of its level. */
	static void assertPeriods(String xml, Map<Levels, Unit> units) throws Exception {
		CalendarModel model = model(xml);
		Map<String, LocalDate[]> spans = new HashMap<>();
		Map<String, Levels> levelOf = new HashMap<>();
		for (Map.Entry<LocalDate, List<String>> chain : chains(tree(xml), model).entrySet()) {
			for (int i = 0; i < model.levels().size(); i++) {
				String name = chain.getValue().get(i);
				levelOf.put(name, model.levels().get(i).getName());
				spans.merge(name, new LocalDate[] { chain.getKey(), chain.getKey() }, (a, b) -> new LocalDate[] {
						a[0].isBefore(b[0]) ? a[0] : b[0], a[1].isAfter(b[1]) ? a[1] : b[1] });
			}
		}
		int checked = 0;
		for (Map.Entry<String, LocalDate[]> span : spans.entrySet()) {
			Unit unit = units.get(levelOf.get(span.getKey()));
			if (unit != null) {
				assertEquals(new Period(span.getValue()[0], span.getValue()[1]), model.period(unit, span.getValue()[0]), span.getKey());
				checked++;
			}
		}
		assertTrue(checked > 40, "elements checked: " + checked);
	}

	@Test
	void elementsHoldTheirPeriod() throws Exception {
		Map<Levels, Unit> units = Map.of(Levels.years, Unit.YEARS, Levels.halfyears, Unit.HALFYEARS, Levels.quarters, Unit.QUARTERS, Levels.months,
				Unit.MONTHS);
		assertPeriods(STAGE, units);
		assertPeriods(HALF_AND_QUARTERS, units);
		for (int offset : new int[] { 3, 6, -2 }) {
			assertPeriods(fiscal(offset), units);
		}
	}

	@Test
	void attributeValuesAreTheModelsFormat() throws Exception {
		for (String xml : List.of(STAGE, fiscal(3))) {
			CalendarModel model = model(xml);
			ITreeManager tree = tree(xml);
			LevelDescriptor days = model.level(Levels.days);
			int checked = 0;
			for (CalendarExtractConfigurator.LevelAttribute a : days.getAttributes()) {
				IAttribute attribute = tree.getAttributeByName(a.getName());
				for (ITreeElement e : tree.getElements()) {
					if (e.getChildCount() == 0) {
						LocalDate date = model.dateOf(days, e.getName()).orElseThrow();
						assertEquals(model.format(date.atStartOfDay(model.zone()), a.getPattern(), a.getLocale()), e.getAttributeValue(attribute),
								a.getName() + " of " + e.getName());
						checked++;
					}
				}
			}
			assertTrue(checked > 1000);
		}
		assertEquals("Sunday", model(STAGE).format(d(2026, 5, 17).atStartOfDay(java.time.ZoneOffset.UTC), "EEEE", java.util.Locale.ENGLISH));
		assertEquals("2026/4", model(fiscal(3)).format(d(2027, 2, 10).atStartOfDay(java.time.ZoneOffset.UTC), "Oyyyy/OQ", java.util.Locale.GERMAN), "fiscal Q4 of 2026");
		assertEquals("invalid", model(STAGE).format(d(2026, 5, 17).atStartOfDay(java.time.ZoneOffset.UTC), "yyyy {", java.util.Locale.GERMAN));
	}

	@Test
	void periods() throws Exception {
		CalendarModel de = model(STAGE);
		LocalDate sunday = d(2026, 5, 17);
		assertEquals(new Period(d(2026, 1, 1), d(2026, 12, 31)), de.period(Unit.YEARS, sunday));
		assertEquals(new Period(d(2026, 1, 1), d(2026, 6, 30)), de.period(Unit.HALFYEARS, sunday));
		assertEquals(new Period(d(2026, 4, 1), d(2026, 6, 30)), de.period(Unit.QUARTERS, sunday));
		assertEquals(new Period(d(2026, 5, 1), d(2026, 5, 31)), de.period(Unit.MONTHS, sunday));
		assertEquals(new Period(sunday, sunday), de.period(Unit.DAYS, sunday));
		// the language alone (new Locale("de")) has Java's default week: Sunday, one day in week 1, in German too
		assertEquals(java.time.temporal.WeekFields.of(DayOfWeek.SUNDAY, 1), de.weekFields());
		assertEquals(new Period(d(2026, 5, 17), d(2026, 5, 23)), de.period(Unit.WEEKS, sunday), "weeks from Sunday without firstDayOfWeek");
		// KJUB's spans count weeks from Monday unless the calendar sets its first day (plan calendar-core §10 (a))
		assertEquals(false, de.hasFirstDayOfWeek());
		assertEquals(DayOfWeek.MONDAY, de.forTimeSpans().weekFields().getFirstDayOfWeek());
		assertEquals(DayOfWeek.SUNDAY, de.weekFields().getFirstDayOfWeek(), "forTimeSpans leaves the model as it is");
		assertEquals(DayOfWeek.SUNDAY, model(WEEKS_IN_YEARS).forTimeSpans().weekFields().getFirstDayOfWeek(), "set: kept");
		CalendarModel monday = model(COMPLETE_WEEKS);
		assertEquals(new Period(d(2026, 5, 11), d(2026, 5, 17)), monday.period(Unit.WEEKS, sunday), "firstDayOfWeek monday");
		assertEquals(new Period(d(2026, 12, 28), d(2027, 1, 3)), monday.period(Unit.WEEKS, d(2026, 12, 31)), "across the turn of the year");
		assertEquals(new Period(d(2028, 2, 1), d(2028, 2, 29)), de.period(Unit.MONTHS, d(2028, 2, 10)), "leap year");

		CalendarModel fy3 = model(fiscal(3));
		assertEquals(3, fy3.fiscalOffset());
		assertEquals(new Period(d(2026, 4, 1), d(2027, 3, 31)), fy3.period(Unit.YEARS, d(2027, 2, 10)));
		assertEquals(new Period(d(2027, 1, 1), d(2027, 3, 31)), fy3.period(Unit.QUARTERS, d(2027, 2, 10)));
		assertEquals(new Period(d(2026, 10, 1), d(2027, 3, 31)), fy3.period(Unit.HALFYEARS, d(2026, 12, 31)));
		assertEquals(new Period(d(2027, 1, 1), d(2027, 1, 31)), fy3.period(Unit.MONTHS, d(2027, 1, 31)), "months are not shifted");
		assertEquals("FY 2026", fy3.nameOf(fy3.level(Levels.years), d(2027, 3, 31)));
		assertEquals("FY 2027", fy3.nameOf(fy3.level(Levels.years), d(2027, 4, 1)));
		assertEquals(new Period(d(2026, 11, 1), d(2027, 10, 31)), model(fiscal(-2)).period(Unit.YEARS, d(2026, 11, 15)));

		CalendarModel noMonths = model(calendar("de", "<monthsOffset>3</monthsOffset>",
				"<years><start>2025</start><end>2026</end><pattern>yyyy</pattern></years><days><pattern>dd.MM.yyyy</pattern></days>"));
		assertEquals(0, noMonths.fiscalOffset(), "without months the offset does not shape the tree");
		assertEquals(new Period(d(2026, 1, 1), d(2026, 12, 31)), noMonths.period(Unit.YEARS, d(2026, 2, 1)));

		CalendarModel iso = CalendarModel.iso();
		assertEquals(DayOfWeek.MONDAY, iso.weekFields().getFirstDayOfWeek());
		assertEquals(new Period(d(2026, 5, 11), d(2026, 5, 17)), iso.period(Unit.WEEKS, sunday));
		assertEquals(new Period(d(2026, 1, 1), d(2026, 12, 31)), iso.period(Unit.YEARS, sunday));
	}

	@Test
	void rangeDeepestLevelAndDates() throws Exception {
		CalendarModel stage = model(STAGE);
		assertEquals(d(2016, 1, 1), stage.firstDay());
		assertEquals(d(2026, 12, 31), stage.lastDay());
		assertEquals(Levels.days, stage.deepest().getName());
		assertEquals(Optional.of(d(2026, 5, 17)), stage.dateOf(stage.level(Levels.days), "17.05.2026"));
		assertEquals(Optional.of(d(2026, 5, 1)), stage.dateOf(stage.level(Levels.months), "05.2026"));
		assertEquals(Optional.of(d(2026, 1, 1)), stage.dateOf(stage.level(Levels.years), "2026"));
		assertEquals(Optional.empty(), stage.dateOf(stage.level(Levels.days), "01.01.2027"), "after the calendar");
		assertEquals(Optional.empty(), stage.dateOf(stage.level(Levels.days), "Alle Jahre"));

		CalendarModel fy3 = model(fiscal(3));
		assertEquals(d(2024, 4, 1), fy3.firstDay());
		assertEquals(d(2027, 3, 31), fy3.lastDay());

		assertEquals(Levels.months, model(calendar("de", "", "<years><start>2025</start><end>2026</end><pattern>yyyy</pattern></years>"
				+ "<months><pattern>MM.yyyy</pattern></months>")).deepest().getName());
		// the Live calendar on stage: one day 'heute' with hours and minutes
		CalendarModel live = model(calendar("de", "", "<days><start>1</start><end>1</end><pattern>'heute'</pattern></days>"
				+ "<hours><pattern>HH</pattern></hours><minutes><pattern>HH:mm</pattern></minutes>"));
		assertEquals(Levels.days, live.deepest().getName());
		assertEquals(LocalDate.now(live.zone()).getYear(), live.firstDay().getYear(), "without years: the current year");
	}

	@Test
	void everyNameOfALevelIsUnique() throws Exception {
		// dateOf's inverse holds for patterns that name each day once: the stage calendars' day patterns do
		CalendarModel stage = model(STAGE);
		Set<String> seen = new HashSet<>();
		for (LocalDate day = stage.firstDay(); !day.isAfter(stage.lastDay()); day = day.plusDays(1)) {
			String name = stage.nameOf(stage.level(Levels.days), day);
			assertTrue(seen.add(name), name);
			assertEquals(Optional.of(day), stage.dateOf(stage.level(Levels.days), name));
		}
	}

	@Test
	void weeksBelowQuartersOrHalfYearsKeepEveryDay() throws Exception {
		// without a months level a week is cut at the quarter (half-year), not at the month: before 2026-12-03 the days after
		// a month's end were lost (351 of 365 days in 2025)
		for (String above : List.of("<quarters><pattern>yyyy 'Q'Q</pattern></quarters>", "<halfyears><pattern>yyyy 'H'q</pattern></halfyears>")) {
			String xml = calendar("de", "<firstDayOfWeek>monday</firstDayOfWeek>", """
					<years><start>2025</start><end>2026</end><pattern>yyyy</pattern></years>
					""" + above + """
					<weeks><pattern>'W' dd.MM.yyyy</pattern></weeks>
					<days><pattern>dd.MM.yyyy</pattern></days>
					""");
			assertEquals(730, chains(tree(xml), model(xml)).size(), above);
			assertSameTree(xml);
		}
	}
}

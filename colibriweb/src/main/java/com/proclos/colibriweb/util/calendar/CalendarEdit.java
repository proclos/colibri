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

package com.proclos.colibriweb.util.calendar;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import org.jdom2.Element;
import org.jdom2.JDOMException;

import com.proclos.colibriweb.editors.olap.DynamicAccessUI;
import com.proclos.colibriweb.editors.olap.IElementAccessProvider;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.olap.DimensionTimeUtil;
import com.proclos.colibriweb.olap.OlapTimeUtil;
import com.proclos.colibriweb.util.LogOnce;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IElement;
import com.proclos.joc.IElementProxy;

public class CalendarEdit implements IElementAccessProvider, IElementProxy {

	private static final Logger log = LogManager.getLogger(CalendarEdit.class);

	public static class CalendarItem {

		private String mode;
		private CalendarSelector selector;

		public CalendarItem(String mode, CalendarSelector selector) {
			this.mode = mode;
			this.selector = selector;
		}

		public CalendarItem(String mode) {
			setMode(mode);
		}

		public String getMode() {
			return mode;
		}

		public void setMode(String mode) {
			String oldMode = this.mode;
			this.mode = mode;
			if (!Objects.equals(mode, oldMode)) {
				onModeChanged();
			}
		}

		public CalendarSelector getSelector() {
			return selector;
		}

		public void setSelector(CalendarSelector selector) {
			this.selector = selector;
		}

		public String getView() {
			if (mode == null) {
				return null;
			}
			switch (mode) {
				case MONTHS:
					return "month";
				case DAYS:
					return "date";
				default:
					return null;
			}
		}

		public boolean hasYearNavigation() {
			return true;
		}

		public void onModeChanged() {
			if (mode == null) {
				return; // CalendarEdit reads stored modes and warns about unknown ones; until 2026-11-30 this was an NPE
			}
			switch (mode) {
				case YEARS:
					selector = new CalendarYearItem(LocalDate.now().getYear());
					break;
				case MONTHS:
					selector = new CalendarMonthItem(LocalDate.now().getYear(), LocalDate.now().getMonthValue() - 1);
					break;
				case DAYS:
					selector = new CalendarDateItem(LocalDate.now());
					break;
				case DYNAMIC:
					selector = new CalendarTimeItem(7, CalendarTimeItem.FIELD.DAYS.getValue());
					break;
			}
		}

	}

	public static final String PRESET1D = "last day";
	public static final String PRESET7D = "last 7 days";
	public static final String PRESET30D = "last 30 days";
	public static final String PRESET1FM = "last full month";

	public static final String[] PRESETS = { PRESET1D, PRESET7D, PRESET30D, PRESET1FM };

	public static final String YEARS = "Years";
	public static final String MONTHS = "Months";
	public static final String DAYS = "Days";
	public static final String DYNAMIC = "Dynamic";

	// ---------------------------------------------------------------
	// begin - Properties
	// ---------------------------------------------------------------
	private OlapTimeUtil timeUtil;

	// -------------------------------------------

	private CalendarTimeItem shiftOption = new CalendarTimeItem(0, CalendarTimeItem.FIELD.DAYS.getValue());
	private CalendarItem startOption = new CalendarItem(DAYS);
	private CalendarItem endOption = new CalendarItem(DAYS);

	// --- Start & End Date ----------------------
	private LocalDate startDate = LocalDate.now();
	private LocalDate endDate = LocalDate.now();

	private String yearRange;
	private Integer yearStart;
	private Integer yearEnd;

	private Runnable changeListener;

	// ---------------------------------------------------------------
	// end - Properties
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - constructors
	// ---------------------------------------------------------------
	public CalendarEdit(OlapTimeUtil timeUtil) {
		this(timeUtil, null);
	}

	public CalendarEdit(OlapTimeUtil timeUtil, Element config) {
		this.timeUtil = timeUtil;

		if (config != null) {
			if (config.getName().equals("calendar")) {
				loadLegacyConfig(config);
			} else if (config.getName().equals("timespan")) {
				loadConfig(config);
			} else {
				warn("<" + config.getName() + "> is no time span", "today used");
				setToday(startOption);
				setToday(endOption);
			}
			Element ele = config.getChild("projection");
			if (ele != null && timeUtil != null) {
				String level = ele.getAttributeValue("level");
				try {
					timeUtil.getProjectionSelector().setSelection(Levels.valueOf(level));
					timeUtil.setProjectionPattern(ele.getText());
				} catch (IllegalArgumentException | NullPointerException e) {
					warn("projection level '" + level + "' unknown", "no projection");
				}
			}
			reportWarnings();
		}
		autoName = generatedName();
	}

	/**
	 * A time span from a dynamic element's stored script. No script (a new element): the defaults. A script that is no
	 * valid XML: today, with a warning (until 2026-11-30 it failed the whole View).
	 */
	public static CalendarEdit fromScript(OlapTimeUtil timeUtil, String script) {
		if (script == null || script.isBlank()) {
			return new CalendarEdit(timeUtil, (Element) null);
		}
		Element config;
		try {
			config = XMLUtil.stringTojdom(script);
		} catch (JDOMException | IOException e) {
			CalendarEdit edit = new CalendarEdit(timeUtil, (Element) null);
			edit.warn("stored settings are no valid XML (" + firstLine(e.getMessage()) + ")", "today used");
			setToday(edit.startOption);
			setToday(edit.endOption);
			edit.reportWarnings();
			return edit;
		}
		return new CalendarEdit(timeUtil, config);
	}

	private static String firstLine(String text) {
		if (text == null) {
			return "unreadable";
		}
		String line = text.strip().lines().findFirst().orElse("");
		return line.length() > 160 ? line.substring(0, 160) + "…" : line;
	}

	// ---------------------------------------------------------------
	// reading stored time spans: what cannot be read is today, with a warning
	// ---------------------------------------------------------------

	private final List<String> warnings = new ArrayList<>();

	private void warn(String problem, String fallback) {
		warnings.add(problem + ", " + fallback);
	}

	/** What could not be read from the stored time span and what was used instead (empty when all was read). */
	public List<String> getWarnings() {
		return Collections.unmodifiableList(warnings);
	}

	/** The warnings as one message naming the element and its dimension, null when all was read. */
	public String getWarningMessage() {
		if (warnings.isEmpty()) {
			return null;
		}
		String name = timeUtil != null && timeUtil.getExtName() != null ? " '" + timeUtil.getExtName() + "'" : "";
		String dimension = timeUtil != null && timeUtil.getDimension() != null ? " of dimension '" + timeUtil.getDimension().getName() + "'" : "";
		return "Time span" + name + dimension + ": " + String.join("; ", warnings);
	}

	/**
	 * Logs the warnings, the same once a day: a View with such an element reads it on every calculation. The dynamic
	 * element editor shows them when the element is opened (DynamicAccessUI); a View's calculation does not.
	 */
	private void reportWarnings() {
		String message = getWarningMessage();
		if (message == null) {
			return;
		}
		if (LogOnce.firstToday("timespan\u0001" + message)) {
			log.warn(message + " (logged once a day)");
		} else {
			log.debug(message);
		}
	}

	private static CalendarTimeItem today() {
		return new CalendarTimeItem(0, CalendarTimeItem.FIELD.DAYS.getValue());
	}

	private static void setToday(CalendarItem item) {
		set(item, today());
	}

	/** Sets the selector with the mode that fits it. */
	private static void set(CalendarItem item, CalendarSelector selector) {
		item.setMode(selector instanceof CalendarTimeItem ? DYNAMIC
				: selector instanceof CalendarMonthItem ? MONTHS : selector instanceof CalendarYearItem ? YEARS : DAYS);
		item.setSelector(selector);
	}

	private static boolean selected(Element element) {
		return element != null && Boolean.parseBoolean(element.getAttributeValue("selected"));
	}

	private static String reason(RuntimeException e) {
		return e instanceof IllegalArgumentException && e.getMessage() != null ? e.getMessage() : Errors.describe(e);
	}

	/** A child of a legacy option read by {@code reader}; null (with a warning) when it is missing or cannot be read. */
	private <T extends CalendarSelector> T read(Element option, String child, Function<Element, T> reader, String label, String fallback) {
		Element element = option.getChild(child);
		if (element == null) {
			warn(label + " missing", fallback);
			return null;
		}
		try {
			return reader.apply(element);
		} catch (RuntimeException e) {
			warn(label + " not read (" + reason(e) + ")", fallback);
			return null;
		}
	}

	/**
	 * The legacy format (<calendar>, the option classes before 2026-03-06): the last selected option counts. "from"
	 * of Date, Month, Year and Past to Current is always used, as those classes did (they forced it selected).
	 */
	protected void loadLegacyConfig(Element config) {
		boolean found = false;
		// --- dateOption, monthOption, yearOption: from (to) a fixed day, month or year -----------
		String[][] fixed = { { "dateOption", "Date" }, { "monthOption", "Month" }, { "yearOption", "Year" } };
		for (String[] option : fixed) {
			Element ele = config.getChild(option[0]);
			if (!selected(ele)) {
				continue;
			}
			found = true;
			Function<Element, CalendarSelector> reader = switch (option[0]) {
				case "dateOption" -> CalendarDateItem::new;
				case "monthOption" -> CalendarMonthItem::new;
				default -> CalendarYearItem::new;
			};
			CalendarSelector from = read(ele, "fromOption", reader, option[1] + " from", "today used");
			CalendarSelector start = from != null ? from : today();
			CalendarSelector to = selected(ele.getChild("toOption")) ? read(ele, "toOption", reader, option[1] + " to", "the from date used") : null;
			set(startOption, start);
			set(endOption, to != null ? to : start);
			// a Date option's before/after (span around the day) is not read; stage had none selected (2026-11-30)
		}
		// --- currentDateOption: before and after today --------------------------------------------
		Element ele = config.getChild("currentDateOption");
		if (selected(ele)) {
			found = true;
			CalendarTimeItem before = selected(ele.getChild("beforeOption"))
					? read(ele, "beforeOption", CalendarTimeItem::new, "Current Date before", "today used")
					: null;
			CalendarTimeItem after = selected(ele.getChild("afterOption"))
					? read(ele, "afterOption", CalendarTimeItem::new, "Current Date after", "today used")
					: null;
			// The side that is not selected is today, except next to a full year, month or week: as the old option
			// class did, the span is then closed with that period. "last full Month" alone ends with the previous
			// month, "next full 0 Years" alone starts with the current year. From 2026-03-06 to 2026-11-30 the
			// side was today (on stage 85 elements, e.g. "Aktuelles Jahr" from today to 31.12.).
			if (before != null) {
				set(startOption, before);
			} else if (after != null && isFullPeriod(after)) {
				set(startOption, fullPeriod(0, after.getField())); // the current period's first day
			} else {
				setToday(startOption);
			}
			if (after != null) {
				set(endOption, after);
			} else if (before != null && isFullPeriod(before)) {
				set(endOption, fullPeriod(-1, before.getField())); // the previous period's last day
			} else {
				setToday(endOption);
			}
			readLegacyOffset(ele, "Current Date");
		}
		// --- currentPastOption: from a fixed day to today -------------------------------------------
		// From 2026-04-13 to 2026-11-30 this read beforeOption and afterOption (the Current Date option's children),
		// found no start and gave today only.
		ele = config.getChild("currentPastOption");
		if (selected(ele)) {
			found = true;
			CalendarDateItem from = read(ele, "fromOption", CalendarDateItem::new, "Past to Current from", "today used");
			set(startOption, from != null ? from : today());
			setToday(endOption);
			readLegacyOffset(ele, "Past to Current");
		}
		if (!found) {
			warn("no option selected", "today used");
			setToday(startOption);
			setToday(endOption);
		}
	}

	/** The shift of today of a legacy option, when selected. */
	private void readLegacyOffset(Element option, String label) {
		if (selected(option.getChild("offsetOption"))) {
			CalendarTimeItem offset = read(option, "offsetOption", CalendarTimeItem::new, label + " offset", "no shift of today");
			if (offset != null) {
				setShiftOption(offset);
			}
		}
	}

	/** A full year, month or week (full days are plain days). */
	private static boolean isFullPeriod(CalendarTimeItem item) {
		Integer field = item.getField();
		return Boolean.TRUE.equals(item.getFull()) && field != null && (field.equals(CalendarTimeItem.FIELD.YEARS.getValue())
				|| field.equals(CalendarTimeItem.FIELD.MONTHS.getValue()) || field.equals(CalendarTimeItem.FIELD.WEEKS.getValue()));
	}

	private static CalendarTimeItem fullPeriod(int value, Integer field) {
		CalendarTimeItem item = new CalendarTimeItem(value, field);
		item.setFull(true);
		return item;
	}

	/**
	 * The calendar full periods count with: the time dimension's, with weeks from Monday unless it sets its first day
	 * ({@code CalendarModel.forTimeSpans}); without a dimension calendar years and Monday weeks.
	 */
	private com.proclos.etl.components.calendar.CalendarModel spanCalendar() {
		com.proclos.etl.components.calendar.CalendarModel calendar = timeUtil != null ? timeUtil.getCalendar() : null;
		return calendar != null ? calendar.forTimeSpans() : com.proclos.etl.components.calendar.CalendarModel.iso();
	}

	/** The span as of {@code today}, without changing the time utility (tests fix the day with it). */
	CalendarCalculator calculate(LocalDate today) {
		return calculate(today, spanCalendar());
	}

	/** The span as of {@code today} with full periods as {@code calendar} has them. */
	CalendarCalculator calculate(LocalDate today, com.proclos.etl.components.calendar.CalendarModel calendar) {
		CalendarCalculator calculator = new CalendarCalculator(startOption.getSelector(), endOption.getSelector(), shiftOption);
		calculator.setCalendar(calendar);
		calculator.calculate(today);
		return calculator;
	}

	/** The current format (<timespan>): start, end and the shift of today. */
	protected void loadConfig(Element config) {
		loadSide(startOption, config.getChild("start"), "start");
		loadSide(endOption, config.getChild("end"), "end");
		Element offset = config.getChild("offset");
		if (offset != null) {
			try {
				setShiftOption(new CalendarTimeItem(offset));
			} catch (RuntimeException e) {
				warn("shift of today not read (" + reason(e) + ")", "no shift");
			}
		}
	}

	/**
	 * One side of a <timespan>; today when it is missing or cannot be read. Until 2026-11-30 a side without a type
	 * threw an NPE that failed the whole View, and a missing side or value was today without a word.
	 */
	private void loadSide(CalendarItem item, Element side, String label) {
		if (side == null) {
			warn(label + " missing", "today used");
			setToday(item);
			return;
		}
		String type = side.getAttributeValue("type");
		if (!getModes().contains(type)) {
			warn(label + (type == null ? " without type" : " of unknown type '" + type + "'"), "today used");
			setToday(item);
			return;
		}
		item.setMode(type);
		try {
			item.getSelector().loadConfig(side);
		} catch (RuntimeException e) {
			warn(label + " not read (" + reason(e) + ")", "today used");
			setToday(item);
		}
	}

	public List<String> getModes() {
		return Arrays.asList(YEARS, MONTHS, DAYS, DYNAMIC);
	}

	public CalendarItem getStartOption() {
		return startOption;
	}

	public void setStartOption(CalendarItem startOption) {
		this.startOption = startOption;
	}

	public CalendarItem getEndOption() {
		return endOption;
	}

	public void setEndOption(CalendarItem endOption) {
		this.endOption = endOption;
	}

	public static boolean isPreset(String name) {
		for (String p : PRESETS) {
			if (p.equals(name))
				return true;
		}
		return false;
	}

	public String getYearRange() {
		if (yearRange == null) {
			try {
				Tuple<java.time.LocalDate, java.time.LocalDate> range = DimensionTimeUtil.getDimensionDateRange(timeUtil,
						getDimension().getOlapDimension().getRoot());
				yearStart = Math.min(java.time.LocalDate.now().getYear(), range.getFirst().getYear());
				yearEnd = Math.max(java.time.LocalDate.now().getYear(), range.getSecond().getYear());
				yearRange = yearStart + ":" + yearEnd;
			} catch (Exception e) {
				yearRange = "2016:2036";
			}
		}
		return yearRange;
	}

	public Integer getYearStart() {
		if (yearStart == null) {
			getYearRange();
		}
		return yearStart;
	}

	public Integer getYearEnd() {
		if (yearEnd == null) {
			getYearRange();
		}
		return yearEnd;
	}

	// ---------------------------------------------------------------
	// end - constructors
	// ---------------------------------------------------------------

	public ManagedDimension getDimension() {
		return (timeUtil != null && timeUtil.getDimension() != null) ? timeUtil.getDimension() : null;
	}

	public OlapTimeUtil getTimeUtil() {
		return timeUtil;
	}

	public void setTimeUtil(OlapTimeUtil timeUtil) {
		this.timeUtil = timeUtil;
	}

	public void setStartDate(LocalDate startDate) {
		this.startDate = startDate;
	}

	public void setEndDate(LocalDate endDate) {
		this.endDate = endDate;
	}

	// -------------------------------------------
	public LocalDate getStartDate() {
		return startDate;
	}

	public LocalDate getEndDate() {
		return endDate;
	}

	/** Start of the preset "last 1 days" ("-1 Day", yesterday). */
	static CalendarTimeItem yesterdayStart() {
		return new CalendarTimeItem(1, CalendarTimeItem.FIELD.DAYS.getValue());
	}

	/**
	 * End of the preset "last 1 days": yesterday as well, so that the span is that one day (an end offset counts
	 * forward, hence -1). Until 2026-10-05 the end was today.
	 */
	static CalendarTimeItem yesterdayEnd() {
		return new CalendarTimeItem(-1, CalendarTimeItem.FIELD.DAYS.getValue());
	}

	/** A start of {@code days} complete days back: with an end of today, the span ends yesterday. */
	static CalendarTimeItem completeDays(int days) {
		CalendarTimeItem start = new CalendarTimeItem(days, CalendarTimeItem.FIELD.DAYS.getValue());
		start.setFull(true);
		return start;
	}

	/** Start of the preset "last full month": the first day of the previous month. */
	static CalendarTimeItem lastFullMonthStart() {
		CalendarTimeItem start = new CalendarTimeItem(1, CalendarTimeItem.FIELD.MONTHS.getValue());
		start.setFull(true);
		return start;
	}

	/**
	 * End of the preset "last full month": the last day of the previous month, so that the span is that closed
	 * month (an end offset counts forward, hence -1). Until 2026-10-05 the end was today.
	 */
	static CalendarTimeItem lastFullMonthEnd() {
		CalendarTimeItem end = new CalendarTimeItem(-1, CalendarTimeItem.FIELD.MONTHS.getValue());
		end.setFull(true);
		return end;
	}

	public boolean setPreset(String preset) {

		switch (preset) {
			case PRESET1D: {
				startOption.setMode(DYNAMIC);
				endOption.setMode(DYNAMIC);
				startOption.setSelector(yesterdayStart());
				endOption.setSelector(yesterdayEnd());
				break;
			}
			case PRESET7D: {
				startOption.setMode(DYNAMIC);
				endOption.setMode(DYNAMIC);
				startOption.setSelector(completeDays(7)); // the 7 days up to yesterday (until 2026-11-30 8 days up to today)
				endOption.setSelector(new CalendarTimeItem(0, CalendarTimeItem.FIELD.DAYS.getValue()));
				break;
			}
			case PRESET30D:
				startOption.setMode(DYNAMIC);
				endOption.setMode(DYNAMIC);
				startOption.setSelector(completeDays(30)); // the 30 days up to yesterday (until 2026-11-30 31 days up to today)
				endOption.setSelector(new CalendarTimeItem(0, CalendarTimeItem.FIELD.DAYS.getValue()));
				break;
			case PRESET1FM:
				startOption.setMode(DYNAMIC);
				endOption.setMode(DYNAMIC);
				startOption.setSelector(lastFullMonthStart());
				endOption.setSelector(lastFullMonthEnd());
				break;
			default:
				return false;
		}
		applyChanges();
		return true;

	}

	// -----------------------------------------------------
	// public void applyChanges()
	// -----------------------------------------------------
	//
	// -----------------------------------------------------
	public void applyChanges() {
		if (timeUtil != null) {
			CalendarCalculator calculator = calculate(LocalDate.now());
			startDate = calculator.getStart();
			endDate = calculator.getEnd();
			String name = timeUtil.getDynamicForrest().getPrefix() + calculator.getName();
			timeUtil.setStartDate(startDate);
			timeUtil.setEndDate(endDate);
			// ----------------------------------------------

			timeUtil.setExtName(name);
			timeUtil.setParams(getConfig());
		}
	}
	// -----------------------------------------------------

	public Element getConfig() {
		Element config = new Element("timespan");
		config.addContent(startOption.getSelector().getConfig("start"));
		config.addContent(endOption.getSelector().getConfig("end"));
		config.addContent(shiftOption.getConfig("offset"));
		if (timeUtil != null && timeUtil.isProjectionAllowed() && timeUtil.getProjectionSelector().getSelection() != null) {
			Element projection = new Element("projection");
			projection.setAttribute("level", timeUtil.getProjectionSelector().getSelection().name());
			projection.addContent(XMLUtil.cdata(timeUtil.getProjectionPattern()));
			config.addContent(projection);
		}
		return config;
	}

	// -------------------------------------------------------------------------
	// end - grafic display of timespan
	// -------------------------------------------------------------------------

	@Override
	public void save(DynamicAccessUI<?> holder, boolean allowNameAutoUpdate) {
		IDynamicAccess element = holder.getElement();
		if (getConfig() != null) {
			try {
				element.setScript(XMLUtil.jdomToString(getConfig()));
				element.getElementFilters().clear(); // remove any filters left over from potential typ change
				if (allowNameAutoUpdate) {
					element.setName(followingName(element.getName()));
				}
			} catch (Exception e) {
				log.warn("Time span not saved: " + Errors.describe(e), e);
			}
		}
	}

	/** The generated name of the span as loaded or last named; a name equal to it follows the span. */
	private String autoName;

	private String generatedName() {
		return new CalendarCalculator(startOption.getSelector(), endOption.getSelector(), shiftOption).getName();
	}

	/**
	 * The element's name after a change of the span: the new generated name while the element has none or still has
	 * the generated one, else the name the user gave. Until 2026-11-30 every refresh of the editor (opening the
	 * element, any change of the span) replaced the name with the generated one, also a name such as "Jahr aktuell".
	 */
	String followingName(String currentName) {
		String generated = generatedName();
		String result = currentName == null || currentName.isBlank() || currentName.equals(autoName) ? generated : currentName;
		autoName = generated;
		return result;
	}

	public void calculate() {
		// let external dynamic element calculation do its job using our xml config
		notifyChange();
	}

	public Runnable getChangeListener() {
		return changeListener;
	}

	public void setChangeListener(Runnable changeListener) {
		this.changeListener = changeListener;
	}

	public void notifyChange() {
		if (changeListener != null) {
			changeListener.run();
		}
	}

	@Override
	public IElement getElement() {
		return getTimeUtil().createTimeElement();
	}

	public CalendarTimeItem getShiftOption() {
		return shiftOption;
	}

	public void setShiftOption(CalendarTimeItem shiftOption) {
		this.shiftOption = shiftOption;
	}

}

/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.components.config.extract;

import java.time.DayOfWeek;
import java.time.Year;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.WeekFields;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.util.DateFormatUtil;

public class CalendarExtractConfigurator extends TreeSourceConfigurator {

	public static enum Levels {
		root, years, halfyears, quarters, months, weeks, days, hours, minutes, seconds
	}

	public static enum TTDmodes {
		timeToDate, timeFromDate, timeToDateDeep, timeFromDateDeep, storedTTDValues
	}

	private DateFormatUtil dateFormater = new DateFormatUtil();

	public class Options {
		private Locale locale = Locale.getDefault();
		// use a default timezone without daylight saving (for generating hours level)
		private ZoneId zoneId = ZoneId.of("UTC");
		private DayOfWeek firstDayOfWeek;
		private Integer minDaysInWeek;
		private String standard = "Standard";
		private Integer monthsOffset = 0;

		public Locale getLocale() {
			return locale;
		}

		public void setLocale(String language) {
			if (language != null) {
				for (String isoLanguage : Locale.getISOLanguages()) {
					if (isoLanguage.equalsIgnoreCase(language)) {
						this.locale = new Locale(isoLanguage);
						return;
					}
				}
				log.warn("Invalid Language " + language + ". Using default " + Locale.getDefault().getLanguage());
			}
		}

		public ZoneId getZoneId() {
			return zoneId;
		}

		public void setTimeZone(String timezoneString) {
			if (timezoneString != null) {
				Optional<String> match = ZoneId.getAvailableZoneIds().stream().filter(id -> id.equalsIgnoreCase(timezoneString)).findFirst();
				if (match.isPresent()) {
					this.zoneId = ZoneId.of(match.get());
					log.debug("Using Calendar Timezone " + zoneId.getId());
				} else {
					log.warn("Invalid Timezone " + timezoneString + ". Using default " + zoneId.getId());
				}
			}
		}

		public DayOfWeek getFirstDayOfWeek() {
			return firstDayOfWeek;
		}

		public void setFirstDayInWeek(DayOfWeek day) {
			this.firstDayOfWeek = day;
		}

		public void setFirstDayInWeek(String day) throws ConfigurationException {
			if (day != null && !day.equalsIgnoreCase(standard)) {
				this.firstDayOfWeek = new DateFormatUtil().getWeekday(day);
			}
		}

		public Integer getMinDaysInWeek() {
			return minDaysInWeek;
		}

		public void setMinDaysInWeek(String days) {
			if (days != null && !days.equalsIgnoreCase(standard)) {
				this.minDaysInWeek = Integer.parseInt(days);
			}
		}

		public void setMinDaysInWeek(Integer minDaysInWeek) {
			this.minDaysInWeek = minDaysInWeek;
		}

		public Integer getMonthsOffset() {
			return monthsOffset;
		}

		public void setMonthsOffset(String offsetString) throws ConfigurationException {
			if (offsetString != null)
				monthsOffset = Integer.parseInt(offsetString);
		}

	}

	public class LevelAttribute {
		private Locale locale;
		private String pattern;
		private String name;
		private String ttdPattern;
		private String[] specialElementsPattern;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public Locale getLocale() {
			return locale;
		}

		public void setLocale(Locale locale) {
			this.locale = locale;
		}

		public String getPattern() {
			return pattern;
		}

		public void setPattern(String pattern) {
			this.pattern = pattern;
		}

		public String getTTDPattern() {
			return ttdPattern;
		}

		public String[] getSpecialElementsPattern() {
			return specialElementsPattern;
		}

		public void setTTDPattern(String ttdPattern) {
			this.ttdPattern = ttdPattern;
		}

		public void setSpecialElementsPattern(String[] specialElementsPattern) {
			this.specialElementsPattern = specialElementsPattern;
		}

	}

	public class LevelDescriptor {
		private Levels name;
		private int start = 0;
		private int end = Integer.MAX_VALUE;
		private Locale locale;
		private String pattern;
		private String defaultPattern;
		private List<LevelAttribute> attributes;
		private boolean timeToDate = false;
		private TTDmodes ttdMode = TTDmodes.timeToDate;
		private String ttdPattern;
		private Levels ttdReferenceLevel;
		private String[] specialElementsDef;
		private String ttdRootNode = null;
		private boolean ascending = true;

		public Levels getName() {
			return name;
		}

		public void setName(Levels name) {
			this.name = name;
		}

		public int getStart() {
			return start;
		}

		public void setStart(int start) throws ConfigurationException {
			if (start < 0)
				throw new ConfigurationException("Negatative value " + start + " is not allowed as start value " + start + " for level " + name);
			this.start = start;
		}

		public int getEnd() {
			return end;
		}

		public void setEnd(int end) throws ConfigurationException {
			if (start > end)
				throw new ConfigurationException("End value " + end + " is lower than start value " + start + " for level " + name);
			this.end = end;
		}

		public Locale getLocale() {
			return locale;
		}

		public void setLocale(Locale locale) {
			this.locale = locale;
		}

		public String getPattern() {
			return (pattern != null) ? pattern : getDefaultPattern();
		}

		public void setPattern(String pattern) {
			this.pattern = pattern;
		}

		public String getDefaultPattern() {
			return defaultPattern;
		}

		public void setDefaultPattern(String pattern) {
			this.defaultPattern = pattern;
		}

		public boolean isTimeToDate() {
			return timeToDate;
		}

		public List<LevelAttribute> getAttributes() {
			return attributes;
		}

		public void setAttributes(List<LevelAttribute> attributes) {
			this.attributes = attributes;
		}

		public void setTimeToDate(boolean timeToDate) {
			this.timeToDate = timeToDate;
		}

		public TTDmodes getTtdMode() {
			return ttdMode;
		}

		public void setTtdMode(String ttdMode) {
			if (ttdMode != null)
				this.ttdMode = TTDmodes.valueOf(ttdMode);
		}

		public String getTtdPattern() {
			return ttdPattern;
		}

		public void setTtdPattern(String ttdPattern) {
			this.ttdPattern = ttdPattern;
		}

		public String getTtdRootNode() {
			return ttdRootNode;
		}

		public void setTtdRootNode(String ttdRootNode) {
			this.ttdRootNode = ttdRootNode;
		}

		public boolean isParallelTTD() {
			return ttdRootNode != null;
		}

		public Levels getTtdReferenceLevel() {
			return ttdReferenceLevel;
		}

		public void setTtdReferenceLevel(String level) throws ConfigurationException {
			if (level != null)
				this.ttdReferenceLevel = Levels.valueOf(level);
			if (getName().equals(this.ttdReferenceLevel)) {
				throw new ConfigurationException("Reference level cannot be identical to level");
			}
		}

		public void setSpecialElementsDef(String[] specialElementsDef) throws ConfigurationException {
			HashSet<String> specialSet = new HashSet<String>();
			for (String s : specialElementsDef) {
				if (specialSet.contains(s))
					throw new ConfigurationException("Special elements list contain " + s + " more than once.");
				specialSet.add(s);
			}
			this.specialElementsDef = specialElementsDef;
		}

		public String[] getSpecialElementsDef() {
			return specialElementsDef;
		}

		public boolean isAscending() {
			return ascending;
		}

		public void setAscending(boolean ascending) {
			this.ascending = ascending;
		}

	}

	private static final Logger log = LogManager.getLogger(CalendarExtractConfigurator.class);

	public Options getOptions() throws ConfigurationException {
		Element o = getXML().getChild("options");
		Options options = new Options();
		if (o != null) {
			options.setLocale(o.getChildTextTrim("language"));
			options.setTimeZone(o.getChildTextTrim("timezone"));
			options.setFirstDayInWeek(o.getChildTextTrim("firstDayOfWeek"));
			options.setMinDaysInWeek(o.getChildTextTrim("minDaysInWeek"));
			options.setMonthsOffset(o.getChildTextTrim("monthsOffset"));
		}
		// set default values of for first/min day in weeks parameters if not configured
		WeekFields weekFields = WeekFields.of(options.getLocale());
		if (options.getFirstDayOfWeek() == null)
			options.setFirstDayInWeek(weekFields.getFirstDayOfWeek());
		if (options.getMinDaysInWeek() == null)
			options.setMinDaysInWeek(weekFields.getMinimalDaysInFirstWeek());
		return options;
	}

	private List<LevelAttribute> getAttributes(Element el, Locale locale) {
		LinkedList<LevelAttribute> result = new LinkedList<LevelAttribute>();
		LinkedList<Element> attributes = new LinkedList<Element>();
		attributes.addAll(getChildren(el, "attribute", "attributes"));
		for (Element a : attributes) {
			LevelAttribute attribute = new LevelAttribute();
			attribute.setName(a.getAttributeValue("name"));
			String language = a.getChildTextTrim("language");
			attribute.setPattern(a.getChildTextTrim("pattern"));
			attribute.setTTDPattern(a.getChildTextTrim("ttdPattern"));
			String specialElementsPatterns = a.getChildTextTrim("specialElementsPattern");
			if (specialElementsPatterns != null && !specialElementsPatterns.isEmpty()) {
				attribute.setSpecialElementsPattern(a.getChildTextTrim("specialElementsPattern").split(";"));
			}
			if (language != null)
				attribute.setLocale(new Locale(language));
			else
				attribute.setLocale(locale);
			result.add(attribute);
		}
		return result;
	}

	private String getPatternSeparator(Levels parent, Levels level) {
		if (parent == null)
			return "";
		switch (level) {
		case years:
			return "";
		case halfyears:
			return ".";
		case quarters:
			return ".";
		case weeks:
			return ".";
		case months:
			return ".";
		case days:
			return ".";
		case hours:
			return " ";
		case minutes:
			return "";
		case seconds:
			return ":";
		default:
			return "";
		}
	}

	public String getPattern(Levels parent, Levels level) {
		switch (level) {
		case years:
			return "yyyy";
		case halfyears:
			return "q";
		case quarters:
			return "Q";
		case months:
			return "MM";
		case weeks: {
			if (Levels.months.equals(parent))
				return "W";
			else
				return "ww";
		}
		case days: {
			if (Levels.weeks.equals(parent))
				return "E";
			else if (Levels.months.equals(parent))
				return "dd";
			else
				return "DD";
		}
		case hours:
			return "HH";
		case minutes:
			return "mm";
		case seconds:
			return "ss";
		default:
			return "";
		}
	}

	public int getMaximumEnd(Levels parent, Levels level) {
		switch (level) {
		case root:
			return 0;
		case years:
			return Integer.MAX_VALUE;
		case halfyears:
			return 2;
		case quarters:
			return 4;
		case months:
			return 12;
		case weeks: {
			if (Levels.months.equals(parent))
				return 5;
			else
				return 54;
		}
		case days: {
			if (Levels.weeks.equals(parent))
				return 7;
			else if (Levels.months.equals(parent))
				return 31;
			else
				return 366;
		}
		case hours:
			return 24;
		case minutes:
			return 60;
		case seconds:
			return 60;
		default:
			return 0;
		}
	}

	public int getMinimumStart(Levels level) {
		switch (level) {
		case root:
			return 0;
		case years:
			return Year.now().getValue();
		case halfyears:
			return 1;
		case quarters:
			return 1;
		case months:
			return 1;
		case weeks:
			return 0;
		case days:
			return 1;
		case hours:
			return 0;
		case minutes:
			return 0;
		case seconds:
			return 0;
		default:
			return 0;
		}
	}

	private int parseInt(String input) throws ConfigurationException {
		try {
			return Integer.parseInt(input);
		} catch (NumberFormatException e) {
			throw new ConfigurationException("The start/end value " + input + " has to be numerical", e);
		}
	}

	private int getStartEndYear(String input, int year) throws ConfigurationException {
		if (input == null)
			return year;
		else if (input.startsWith("+"))
			return year + parseInt(input.substring(1));
		else if (input.startsWith("-"))
			return year - parseInt(input.substring(1));
		else
			return parseInt(input);
	}

	public List<LevelDescriptor> getLevels(Options options) throws ConfigurationException {
		LinkedList<LevelDescriptor> result = new LinkedList<LevelDescriptor>();
		for (int i = 0; i < Levels.values().length; i++) {
			Levels name = Levels.values()[i];
			Element l = getXML().getChild("levels").getChild(name.toString());
			if (l != null) {
				LevelDescriptor level = new LevelDescriptor();
				level.setAscending(!Boolean.parseBoolean(l.getAttributeValue("invertOrder", "false")));
				level.setName(name);
				level.setPattern(l.getChildTextTrim("pattern"));

				String start = l.getChildTextTrim("start");
				String end = l.getChildTextTrim("end");
				if (name.equals(Levels.years)) {
					int year = ZonedDateTime.now(options.getZoneId()).getYear();
					level.setStart(getStartEndYear(start, year));
					level.setEnd(getStartEndYear(end, year));
				} else {
					if (start != null)
						level.setStart(parseInt(start));
					else
						level.setStart(getMinimumStart(name));
					if (end != null)
						level.setEnd(parseInt(end));
				}

				String language = l.getChildTextTrim("language");
				if (language != null)
					level.setLocale(new Locale(language));
				else
					level.setLocale(options.getLocale());
				level.setAttributes(getAttributes(l, level.getLocale()));
				Element timetodate = l.getChild("timetodate");
				if (timetodate != null) {
					level.setTimeToDate(true);
					level.setTtdMode(timetodate.getChildTextTrim("mode"));
					level.setTtdPattern(timetodate.getChildTextTrim("pattern"));
					String referenceLevel = timetodate.getChildTextTrim("referenceLevel");
					level.setTtdReferenceLevel(referenceLevel != null ? referenceLevel : Levels.root.toString());
					level.setTtdRootNode(timetodate.getChildTextTrim("root"));
				}
				if (!level.isTimeToDate()) {
					for (LevelAttribute levelatt : level.getAttributes()) {
						if (levelatt.getTTDPattern() != null) {
							throw new ConfigurationException(
									"TTDPattern " + levelatt.getTTDPattern() + " is only allowed if TimetoDate is defined for the level.");
						}
					}
				} else {
					if (level.isParallelTTD() && !level.getTtdReferenceLevel().equals(Levels.root)) {
						throw new ConfigurationException("Root node can only be defined for Time-To-Date level with reference root.");
					}
					if (level.isParallelTTD() && level.getTtdMode().equals(TTDmodes.storedTTDValues)) {
						throw new ConfigurationException("Root node is not possible for mode " + TTDmodes.storedTTDValues);
					}
				}
				Element specialElements = l.getChild("specialElements");
				if (specialElements != null) {
					level.setSpecialElementsDef(specialElements.getChildTextTrim("pattern").split(";"));
					if (i == 0 && level.getSpecialElementsDef() != null)
						throw new ConfigurationException("Special elements can not be defined on the first level.");
					for (LevelAttribute att : level.getAttributes()) {
						if (att.getSpecialElementsPattern() != null && att.getSpecialElementsPattern().length != level.specialElementsDef.length) {
							throw new ConfigurationException(
									"Number of special element attribute patterns doesn't match the number of special elements for attribute " + att.getName());
						}
					}
				} else {
					for (LevelAttribute att : level.getAttributes()) {
						if (att.getSpecialElementsPattern() != null) {
							throw new ConfigurationException("Special elements attribute for attribute " + att.getName()
									+ " can not be defined if no special Elements were defined for the level " + level.getName());
						}
					}
				}
				result.add(level);
			}
		}
		// apply default patterns
		Levels parentLevel = null;
		StringBuffer defaultPatternsStr = new StringBuffer();
		String defaultPatterns = "";
		for (int i = 0; i < result.size(); i++) {
			LevelDescriptor d = result.get(i);
			if (defaultPatterns.length() == 0)
				d.setDefaultPattern(getPattern(parentLevel, d.getName()));
			else
				d.setDefaultPattern(defaultPatterns + getPatternSeparator(parentLevel, d.getName()) + getPattern(parentLevel, d.getName()));
			defaultPatterns = d.getDefaultPattern();
			defaultPatternsStr.append(" '" + d.getDefaultPattern() + "' for " + d.getName().toString() + ",");
			int maxEnd = getMaximumEnd(parentLevel, d.getName());
			parentLevel = d.getName();
			if (d.getStart() > maxEnd)
				log.warn("Extract " + getName() + ": Parameter 'start' exeeds allowed maximum of " + maxEnd);
			if (d.getEnd() > maxEnd && d.getEnd() != Integer.MAX_VALUE)
				log.warn("Extract " + getName() + ": Parameter 'end' exeeds allowed maximum of " + maxEnd);

			if (dateFormater.containsSymbol("w", d.getPattern()) && dateFormater.containsSymbol("y", d.getPattern()))
				throw new ConfigurationException("Pattern " + d.getPattern() + " is invalid, symbols w (Week in year) and y (Year) can not be combined.");
			if (dateFormater.containsSymbol("v", d.getPattern()) && dateFormater.containsSymbol("Y", d.getPattern()))
				throw new ConfigurationException("Pattern " + d.getPattern() + " is invalid, symbols v (Week) and Y (Week year) can not be combined.");
		}
		if (defaultPatternsStr.length() > 0)
			log.debug("Extract " + getName() + ": Using default pattern" + defaultPatternsStr.substring(0, defaultPatternsStr.length() - 1));
		return result;
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}

}

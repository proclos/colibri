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

package com.proclos.etl.components.extract;

import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.TemporalUnit;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.calendar.CalendarModel;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelAttribute;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelDescriptor;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Options;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.TTDmodes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DateFormatUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class CalendarGenerator {

	private Options options;
	private List<LevelDescriptor> levels;
	private DateFormatUtil dateFormater = new DateFormatUtil();
	private static final Logger log = LogManager.getLogger(CalendarGenerator.class);
	private List<ITreeElement> uniqueLeaves = new ArrayList<>();

	private String dummyRoot = "#_DUMMYROOT_#";
	public static IAttribute timeAttribute = new Attribute("#_DUMMYTIME_#", ElementType.ELEMENT_NUMERIC);
	public static IAttribute levelAttribute = new Attribute("#_DUMMYLEVEL_#", ElementType.ELEMENT_STRING);
	private ITreeElement externalRoot;

	private ITreeManager manager;

	private HashMap<String, WeekMapSetting> weekMap = new HashMap<String, WeekMapSetting>();

	private class WeekMapSetting {
		public String mapTo;
		public boolean moveChildren;
		public boolean firstChildren;
	}

	/** The calendar's rules (week rules, names with the fiscal symbols): the same as KJUB's time elements use. */
	private final CalendarModel model;
	/**
	 * The pattern the generator names a level's elements with where it differs from the level's own: complete weeks are
	 * first generated with {@code y}/{@code v} and renamed at the turn of the year (generateWeeks, mapWeekNodes). Kept here
	 * instead of in the descriptor, which the configuration owns.
	 */
	private final java.util.Map<Levels, String> generationPatterns = new java.util.EnumMap<>(Levels.class);

	public CalendarGenerator(List<LevelDescriptor> levels, Options options, ITreeManager manager, ITreeElement externalRoot) {
		this.levels = levels;
		this.options = options;
		this.model = CalendarModel.of(options, levels, true); // week rules as the options give them
		this.manager = manager;
		this.externalRoot = externalRoot;
	}

	private Options getOptions() {
		return options;
	}

	private LevelDescriptor getLevel(Levels name) {
		for (LevelDescriptor l : getLevels())
			if (l.getName().equals(name))
				return l;
		return null;
	}

	private boolean existsLevel(Levels name) {
		return getLevel(name) != null;
	}

	private List<LevelDescriptor> getLevels() {
		return levels;
	}

	private ZonedDateTime getNodeDateTime(ITreeElement n) {
		ZonedDateTime stored = (ZonedDateTime) manager.getAttributeValue(timeAttribute, n, false);
		if (stored != null) {
			return stored.withZoneSameInstant(options.getZoneId());
		}
		return ZonedDateTime.now(options.getZoneId());
	}

	private WeekFields getWeekFields() {
		return model.weekFields();
	}

	/** The pattern this generator names the level's elements with (see {@link #generationPatterns}). */
	private String generationPattern(LevelDescriptor level) {
		return generationPatterns.getOrDefault(level.getName(), level.getPattern());
	}

	private Levels getNodeLevel(ITreeElement element) {
		Object level = manager.getAttributeValue(levelAttribute, element, false);
		if (level == null)
			return null;
		else
			return Levels.valueOf(level.toString());
	}

	private String getNameFromDateTime(ZonedDateTime zdt, String pattern, Locale attributeLocale) {
		return model.format(zdt, pattern, attributeLocale);
	}

	private String getNameFromDateTime(ZonedDateTime zdt, String pattern, String defaultPattern, Locale locale) {
		String name = getNameFromDateTime(zdt, pattern, locale);
		ITreeElement n = manager.getElement(name);
		if (n != null) {
			String oldName = name;
			name = getNameFromDateTime(zdt, pattern + " " + defaultPattern, locale);
			log.warn("Avoiding multiple consolidation of node " + oldName + " by renaming to " + name + ". Please verify your generation pattern!");
		}
		return name;
	}

	public ITreeManager buildTree() throws ComponentRuntimeException {
		uniqueLeaves = new ArrayList<>();
		manager.setAutoCommit(true);
		manager.addAttributes(new String[] { timeAttribute.getName(), levelAttribute.getName() },
				new ElementType[] { timeAttribute.getType(), levelAttribute.getType() });

		generateTemporaryRoot();

		// generate Levels
		generateYears(getLevel(Levels.years));
		generateLevel(getLevel(Levels.halfyears), ChronoUnit.MONTHS, 6);
		generateLevel(getLevel(Levels.quarters), ChronoUnit.MONTHS, 3);
		generateLevel(getLevel(Levels.months), ChronoUnit.MONTHS, 1);
		generateWeeks(getLevel(Levels.weeks));
		generateLevel(getLevel(Levels.days), ChronoUnit.DAYS, 1);
		generateLevel(getLevel(Levels.hours), ChronoUnit.HOURS, 1);
		generateLevel(getLevel(Levels.minutes), ChronoUnit.MINUTES, 1);
		generateLevel(getLevel(Levels.seconds), ChronoUnit.SECONDS, 1);

		mapWeekNodes();
		// generate timetodate for mode toNext
		generateTTD();

		addSpecialPeriods();

		// modify orders if needed
		for (LevelDescriptor level : getLevels()) {
			if (!level.isAscending()) {
				Set<IElement> doneSet = new HashSet<>();
				List<ITreeElement> levelElements = manager.getElementsByAttribute(levelAttribute, level.getName().toString());
				for (ITreeElement e : levelElements) {
					for (ITreeElement p : e.getParents()) {
						if (!doneSet.contains(p)) {
							p.invertChildrenOrder();
							doneSet.add(p);
						}
					}
				}
			}
		}

		finaliseRoot(getLevel(Levels.root));

		manager.removeAttributes(new IAttribute[] { levelAttribute, timeAttribute });

		manager.setAutoCommit(false);
		return manager;
	}

	private ITreeElement addNode(ZonedDateTime zdt, LevelDescriptor level, ITreeElement parent) {
		String name = getNameFromDateTime(zdt, generationPattern(level), level.getDefaultPattern(), level.getLocale());
		ITreeElement node = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
		manager.addConsolidation(parent, node, 1.0);
		manager.addAttributeValue(levelAttribute, node, level.getName().toString());
		for (LevelAttribute a : level.getAttributes()) {
			addAttribute(zdt, node, a, a.getPattern());
		}
		return node;
	}

	private void addAttribute(ZonedDateTime zdt, ITreeElement node, LevelAttribute a, String pattern) {
		if (pattern == null || pattern.isEmpty())
			return;
		String avalue = getNameFromDateTime(zdt, pattern, a.getLocale());
		if (manager.getAttributeByName(a.getName()) == null) {
			manager.addAttribute(a.getName(), ElementType.ELEMENT_STRING);
		}
		manager.addAttributeValue(manager.getAttributeByName(a.getName()), node, avalue);
	}

	private boolean getCondition(ITreeElement parent, ZonedDateTime zdt) {
		ZonedDateTime parentZdt = getNodeDateTime(parent);
		Levels parentLevel = getNodeLevel(parent);
		WeekFields weekFields = getWeekFields();
		switch (parentLevel) {
		case root:
			return parentZdt.getYear() == zdt.getYear();
		case years:
			return parentZdt.getYear() == zdt.getYear();
		case halfyears:
			return parentZdt.getYear() == zdt.getYear() && parentZdt.getMonthValue() + 6 > zdt.getMonthValue();
		case quarters:
			return parentZdt.getYear() == zdt.getYear() && parentZdt.getMonthValue() + 3 > zdt.getMonthValue();
		case months:
			return parentZdt.getMonthValue() == zdt.getMonthValue();
		case weeks:
			// a week is cut where the level above it starts a new period: a month, else a quarter, else a half-year (before
			// 2026-12-03 always the month, so below quarters or half-years without months a week lost its days after a month's end)
			return parentZdt.get(weekFields.weekOfWeekBasedYear()) == zdt.get(weekFields.weekOfWeekBasedYear()) && parentZdt.getYear() == zdt.getYear()
					&& (existsLevel(Levels.months) ? parentZdt.getMonthValue() == zdt.getMonthValue()
							: existsLevel(Levels.quarters) ? (parentZdt.getMonthValue() - 1) / 3 == (zdt.getMonthValue() - 1) / 3
									: !existsLevel(Levels.halfyears) || (parentZdt.getMonthValue() - 1) / 6 == (zdt.getMonthValue() - 1) / 6);
		case days:
			return parentZdt.getDayOfYear() == zdt.getDayOfYear();
		case hours:
			return parentZdt.getHour() == zdt.getHour();
		case minutes:
			return parentZdt.getMinute() == zdt.getMinute();
		default:
			return false;
		}
	}

	private void generateTemporaryRoot() {
		ITreeElement rootElement = externalRoot != null ? externalRoot : manager.provideElement(dummyRoot, ElementType.ELEMENT_NUMERIC);
		uniqueLeaves.add(rootElement);
		if (rootElement.getAttributeValue(timeAttribute) == null) {
			int year = ZonedDateTime.now(options.getZoneId()).getYear();
			ZonedDateTime jan1 = ZonedDateTime.of(year, 1, 1, 0, 0, 0, 0, options.getZoneId());
			manager.addAttributeValue(timeAttribute, rootElement, jan1);
		}
		if (rootElement.getAttributeValue(levelAttribute) == null) {
			int firstLevelIndex = ((getLevels().get(0).getName().equals(Levels.root) && getLevels().size() >= 2) ? 1 : 0);
			Levels temporaryRootLevel;
			switch (getLevels().get(firstLevelIndex).getName()) {
			case hours:
				temporaryRootLevel = Levels.days;
				break;
			case minutes:
				temporaryRootLevel = Levels.hours;
				break;
			case seconds:
				temporaryRootLevel = Levels.minutes;
				break;
			default:
				temporaryRootLevel = Levels.root;
			}
			manager.addAttributeValue(levelAttribute, rootElement, temporaryRootLevel.toString());
		}
	}

	private void finaliseRoot(LevelDescriptor level) {
		if (level != null) {
			ZonedDateTime rootZdt = getNodeDateTime(externalRoot != null ? externalRoot : manager.getElement(dummyRoot));
			String name = dateFormater.format(rootZdt, level.getPattern(), level.getLocale(), getWeekFields());
			ITreeElement e = externalRoot != null ? externalRoot : manager.renameElement(dummyRoot, name);
			for (LevelAttribute a : level.getAttributes()) {
				addAttribute(rootZdt, e, a, a.getPattern());
			}
		} else {
			ITreeElement e = manager.getElement(dummyRoot);
			manager.removeElements(new ITreeElement[] { e });
		}
	}

	private boolean generateYears(LevelDescriptor level) {
		if (level != null) {
			ArrayList<ITreeElement> newLeaves = new ArrayList<ITreeElement>();
			for (ITreeElement parent : uniqueLeaves) {
				for (int i = level.getStart(); i <= level.getEnd(); i++) {
					ZonedDateTime yearZdt = ZonedDateTime.of(i, 1, 1, 0, 0, 0, 0, options.getZoneId());
					ITreeElement e = addNode(yearZdt, level, parent);
					manager.addAttributeValue(timeAttribute, e, yearZdt);
					newLeaves.add(e);
				}
			}
			uniqueLeaves = newLeaves;
		}
		return level != null;
	}

	public void generateLevel(LevelDescriptor level, TemporalUnit temporalUnit, int calendarFactor) {
		if (level != null) {
			ArrayList<ITreeElement> newLeaves = new ArrayList<ITreeElement>();
			for (ITreeElement parent : uniqueLeaves) {
				ZonedDateTime zdt = getNodeDateTime(parent);
				for (int i = 1; getCondition(parent, zdt); i++) {
					if (i >= level.getStart() && i <= level.getEnd()) {
						ZonedDateTime adjusted = zdt;
						if (level.getName().equals(Levels.months))
							adjusted = zdt.plusMonths(getOptions().getMonthsOffset());
						ITreeElement e = addNode(adjusted, level, parent);
						manager.addAttributeValue(timeAttribute, e, adjusted);
						newLeaves.add(e);
					}
					zdt = zdt.plus(calendarFactor, temporalUnit);
				}
			}
			uniqueLeaves = newLeaves;
		}
	}

	private void generateWeeks(LevelDescriptor level) {
		if (level != null) {
			DayOfWeek firstDay = getWeekFields().getFirstDayOfWeek();
			ArrayList<ITreeElement> newLeaves = new ArrayList<ITreeElement>();

			String targetFormat = null;
			boolean doCompleteWeek = dateFormater.containsSymbol("w", level.getPattern());
			if (doCompleteWeek) {
				if (existsLevel(Levels.weeks) && (existsLevel(Levels.months) || existsLevel(Levels.quarters) || (existsLevel(Levels.halfyears))))
					log.warn("Level Months or Quarters is not possible if pattern letter 'w' is used in level weeks.");
				targetFormat = level.getPattern();
				String tempFormat = dateFormater.replaceSymbol("w", "v", dateFormater.replaceSymbol("Y", "y", level.getPattern()));
				generationPatterns.put(level.getName(), tempFormat);
			}

			for (ITreeElement parent : uniqueLeaves) {
				ZonedDateTime zdt = getNodeDateTime(parent);
				if (doCompleteWeek) {
					String name = dateFormater.format(zdt, generationPattern(level), options.getLocale(), getWeekFields());
					String newName = dateFormater.format(zdt, targetFormat, options.getLocale(), getWeekFields());
					if (!name.equals(newName)) {
						WeekMapSetting setting = new WeekMapSetting();
						setting.mapTo = newName;
						setting.firstChildren = false;
						setting.moveChildren = !parent.equals(uniqueLeaves.get(0));
						weekMap.put(name, setting);
					}
				}

				for (int i = 1; getCondition(parent, zdt); i++) {
					if (i >= level.getStart() && i <= level.getEnd()) {
						ITreeElement e = addNode(zdt, level, parent);
						manager.addAttributeValue(timeAttribute, e, zdt);
						newLeaves.add(e);
					}
					zdt = zdt.plusWeeks(1).with(TemporalAdjusters.previousOrSame(firstDay));
				}

				if (doCompleteWeek) {
					ZonedDateTime lastDayPrevYear = zdt.minusYears(1).with(TemporalAdjusters.lastDayOfYear());
					String name = dateFormater.format(lastDayPrevYear, generationPattern(level), options.getLocale(), getWeekFields());
					String newName = dateFormater.format(lastDayPrevYear, targetFormat, options.getLocale(), getWeekFields());
					if (!name.equals(newName)) {
						WeekMapSetting setting = new WeekMapSetting();
						setting.mapTo = newName;
						setting.firstChildren = true;
						setting.moveChildren = !parent.equals(uniqueLeaves.get(uniqueLeaves.size() - 1));
						weekMap.put(name, setting);
					}
				}
			}
			uniqueLeaves = newLeaves;
		}
	}

	public void mapWeekNodes() {
		for (String mapFrom : weekMap.keySet()) {
			WeekMapSetting setting = weekMap.get(mapFrom);
			ITreeElement mapFromNode = manager.getElement(mapFrom);
			if (mapFromNode != null) {
				if (setting.moveChildren) {
					String dummy = "#Dummy";
					ITreeElement mapToNode = manager.provideElement(setting.mapTo, ElementType.ELEMENT_NUMERIC);
					ITreeElement dummyNode = manager.provideElement(dummy, ElementType.ELEMENT_NUMERIC);
					if (setting.firstChildren) {
						for (ITreeElement tn : manager.getDescendants(mapToNode, false)) {
							manager.addConsolidation(dummyNode, tn, 1.0);
						}
						manager.removeConsolidation(mapToNode);
					}

					if (mapFromNode != null) {
						for (ITreeElement tn : manager.getDescendants(mapFromNode, false)) {
							manager.addConsolidation(mapToNode, tn, 1.0);
						}
					}
					if (setting.firstChildren) {
						for (ITreeElement tn : manager.getDescendants(dummyNode, false)) {
							manager.addConsolidation(mapToNode, tn, 1.0);
						}
					}
					manager.removeElements(new ITreeElement[] { dummyNode, mapFromNode });
				} else {
					manager.renameElement(mapFrom, setting.mapTo);
				}
			}
		}
	}

	private ITreeElement createTTDnode(ITreeElement child, LevelDescriptor level) {
		String name = getNameFromDateTime(getNodeDateTime(child), level.getTtdPattern(), "TTD: " + level.getTtdPattern(), level.getLocale());
		ITreeElement ttdNode = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
		for (LevelAttribute a : level.getAttributes()) {
			addAttribute(getNodeDateTime(child), ttdNode, a, a.getTTDPattern());
		}
		return ttdNode;
	}

	private ITreeElement generateTTDforParent(ITreeElement parent, LevelDescriptor level, ArrayList<ITreeElement> cachedElements) {
		ITreeElement[] children = parent.getChildren();

		if (children.length > 0) {
			switch (level.getTtdMode()) {
			case timeToDate: {
				for (int i = 0; i < children.length; i++) {
					ITreeElement child = children[i];
					ITreeElement ttdNode = createTTDnode(child, level);
					manager.addConsolidation(parent, ttdNode, 0.0);
					for (ITreeElement element : cachedElements) {
						manager.addConsolidation(ttdNode, element, 1.0);
					}
					// add all data nodes up to this date as children to the aggregate node
					for (int j = 0; j <= i; j++) {
						manager.addConsolidation(ttdNode, children[j], 1.0);
					}
				}
				cachedElements.addAll(Arrays.asList(children));
				break;
			}

			case timeFromDate: {
				for (int i = 0; i < children.length; i++) {
					ITreeElement child = children[i];
					ITreeElement ttdNode = createTTDnode(child, level);
					manager.addConsolidation(parent, ttdNode, 0.0);
					// add all data nodes from this node to the end as children to the aggregate node
					for (int j = i; j < children.length; j++) {
						manager.addConsolidation(ttdNode, children[j], 1.0);
					}
					for (ITreeElement element : cachedElements) {
						manager.addConsolidation(ttdNode, element, 1.0);
					}
				}
				cachedElements.addAll(0, Arrays.asList(children));
				break;
			}

			case timeToDateDeep: {
				// remove data node from manager
				manager.removeConsolidation(parent);
				ITreeElement aggNodePrev = null;
				boolean hasBaseElements = !cachedElements.isEmpty();
				for (int i = 0; i < children.length; i++) {
					ITreeElement child = children[i];
					ITreeElement aggNode = createTTDnode(child, level);
					manager.addConsolidation(aggNode, child, 1.0);
					if (aggNodePrev != null) {
						manager.addConsolidation(aggNode, aggNodePrev, 1.0);
					} else if (hasBaseElements) {
						manager.addConsolidation(aggNode, cachedElements.get(0), 1.0);
					}
					aggNodePrev = aggNode;
				}
				manager.addConsolidation(parent, aggNodePrev, 1.0);
				if (hasBaseElements)
					manager.addConsolidation(parent, cachedElements.get(0), -1.0);
				// only the last aggregated node is cached
				cachedElements.clear();
				cachedElements.add(aggNodePrev);
				break;
			}

			case timeFromDateDeep: {
				// remove data node from manager
				manager.removeConsolidation(parent);
				ITreeElement aggNodePrev = null;
				boolean hasBaseElements = !cachedElements.isEmpty();
				for (int i = children.length - 1; i >= 0; i--) {
					ITreeElement child = children[i];
					ITreeElement aggNode = createTTDnode(child, level);
					manager.addConsolidation(aggNode, child, 1.0);
					if (aggNodePrev != null) {
						manager.addConsolidation(aggNode, aggNodePrev, 1.0);
					} else if (hasBaseElements) {
						manager.addConsolidation(aggNode, cachedElements.get(0), 1.0);
					}
					aggNodePrev = aggNode;
				}
				manager.addConsolidation(parent, aggNodePrev, 1.0);
				if (hasBaseElements)
					manager.addConsolidation(parent, cachedElements.get(0), -1.0);
				// only the last aggregated node is cached
				cachedElements.clear();
				cachedElements.add(aggNodePrev);
				break;
			}

			case storedTTDValues: {
				manager.removeConsolidation(parent);
				for (int i = 0; i < children.length; i++) {
					ITreeElement child = children[i];
					ITreeElement aggNode = createTTDnode(child, level);
					manager.addConsolidation(parent, aggNode, 1.0);
					if (i > 0) {
						manager.addConsolidation(aggNode, children[i - 1], -1.0);
					}
					manager.addConsolidation(aggNode, children[i], 1.0);
				}
				cachedElements.addAll(Arrays.asList(children));
				break;
			}
			}
		}
		return parent;
	}

	private ITreeElement getParentOnLevel(ITreeElement element, Levels searchLevel) throws ComponentRuntimeException {
		Levels elementLevel = getNodeLevel(element);
		if (elementLevel != null && elementLevel.equals(searchLevel))
			return element;
		else if (element.getParentCount() == 0)
			throw new ComponentRuntimeException("The level " + searchLevel.name() + " is not above " + elementLevel + ", so it can't be the reference level.");
		else
			return getParentOnLevel(element.getParents()[0], searchLevel);
	}

	private void generateTTDParallel(LevelDescriptor level) {
		List<ITreeElement> elementsOnLevel = manager.getElementsByAttribute(levelAttribute, level.getName().toString());

		ITreeElement rootNode = manager.provideElement(level.getTtdRootNode(), ElementType.ELEMENT_NUMERIC);

		switch (level.getTtdMode()) {

		case timeToDate: {
			for (int i = 0; i < elementsOnLevel.size(); i++) {
				ITreeElement elementOnLevel = elementsOnLevel.get(i);
				ITreeElement aggNode = createTTDnode(elementOnLevel, level);
				manager.addConsolidation(rootNode, aggNode, (i == elementsOnLevel.size() - 1 ? 1.0 : 0.0));
				for (int j = 0; j <= i; j++) {
					manager.addConsolidation(aggNode, elementsOnLevel.get(j), 1.0);
				}
			}
			break;
		}

		case timeFromDate: {
			for (int i = 0; i < elementsOnLevel.size(); i++) {
				ITreeElement elementOnLevel = elementsOnLevel.get(i);
				ITreeElement aggNode = createTTDnode(elementOnLevel, level);
				manager.addConsolidation(rootNode, aggNode, (i == 0 ? 1.0 : 0.0));
				for (int j = i; j < elementsOnLevel.size(); j++) {
					manager.addConsolidation(aggNode, elementsOnLevel.get(j), 1.0);
				}
			}
			break;
		}

		case timeToDateDeep: {
			ITreeElement aggNodePrev = null;
			for (int i = 0; i < elementsOnLevel.size(); i++) {
				ITreeElement elementOnLevel = elementsOnLevel.get(i);
				ITreeElement aggNode = createTTDnode(elementOnLevel, level);
				if (aggNodePrev != null) {
					manager.addConsolidation(aggNode, aggNodePrev, 1.0);
				}
				manager.addConsolidation(aggNode, elementOnLevel, 1.0);
				aggNodePrev = aggNode;
			}
			manager.addConsolidation(rootNode, aggNodePrev, 1.0);
			break;
		}

		case timeFromDateDeep: {
			ITreeElement aggNodePrev = null;
			for (int i = elementsOnLevel.size() - 1; i >= 0; i--) {
				ITreeElement elementOnLevel = elementsOnLevel.get(i);
				ITreeElement aggNode = createTTDnode(elementOnLevel, level);
				if (aggNodePrev != null) {
					manager.addConsolidation(aggNode, aggNodePrev, 1.0);
				}
				manager.addConsolidation(aggNode, elementOnLevel, 1.0);
				aggNodePrev = aggNode;
			}
			manager.addConsolidation(rootNode, aggNodePrev, 1.0);
			break;
		}
		default:
			break;
		}
	}

	public void generateTTD() throws ComponentRuntimeException {
		for (LevelDescriptor l : getLevels()) {
			if (l.isTimeToDate()) {
				if (l.isParallelTTD()) {
					generateTTDParallel(l);
				} else {
					int parentPos = getLevels().indexOf(l) - 1;
					if (parentPos < 0) // there is a parent level
						throw new ComponentRuntimeException("Level " + l.getName() + " is the highest one, so it can't have a time-to-date hierarchy.");
					Levels referenceLevel = l.getTtdReferenceLevel();
					if (referenceLevel == null)
						referenceLevel = getLevels().get(parentPos).getName();
					if (!existsLevel(referenceLevel)) {
						throw new ComponentRuntimeException("The reference level " + referenceLevel.name() + " of the time-to-date hierarchy is not in the calendar.");
					}

					Levels parentLevel = getLevels().get(parentPos).getName();
					List<ITreeElement> parents = manager.getElementsByAttribute(levelAttribute, parentLevel.toString());
					ITreeElement referenceElement = getParentOnLevel(parents.get(0), referenceLevel);
					;

					ArrayList<ITreeElement> cachedElements = new ArrayList<ITreeElement>();
					if (l.getTtdPattern() == null || generationPattern(l).equals(l.getTtdPattern())) {
						l.setTtdPattern(generationPattern(l) + " 'TTD'");
						log.warn("Timetodate pattern is identical to pattern on level " + l.getName() + ". Resetting to " + l.getTtdPattern());
					}

					for (int i = 0; i < parents.size(); i++) {
						// Inverse order for TimeToGo-Hierarchy
						ITreeElement parent = (l.getTtdMode().equals(TTDmodes.timeToDate) || l.getTtdMode().equals(TTDmodes.timeToDateDeep)
								|| l.getTtdMode().equals(TTDmodes.storedTTDValues) ? parents.get(i) : parents.get(parents.size() - i - 1));
						ITreeElement newReferenceElement = getParentOnLevel(parent, referenceLevel);
						if (!newReferenceElement.equals(referenceElement)) {
							referenceElement = newReferenceElement;
							cachedElements.clear();
						}
						generateTTDforParent(parent, l, cachedElements);
					}
				}
			}
		}
	}

	private ITreeElement addSpecialNode(ZonedDateTime zdt, ITreeElement parent, LevelDescriptor level, String specialPattern, int specialPatternIndex) {
		String name = getNameFromDateTime(zdt, specialPattern, "'Special child' " + specialPattern, level.getLocale());
		ITreeElement node = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
		manager.addConsolidation(parent, node, 1.0);
		manager.addAttributeValue(levelAttribute, node, level.getName().toString());
		for (LevelAttribute a : level.getAttributes()) {
			if (a.getSpecialElementsPattern() != null)
				addAttribute(zdt, node, a, a.getSpecialElementsPattern()[specialPatternIndex]);
		}
		return node;
	}

	public void addSpecialPeriods() {
		LevelDescriptor previousLevel = getLevels().get(0);
		for (int i = 1; i < getLevels().size(); i++) { // no special elements on lowest level
			LevelDescriptor level = getLevels().get(i);
			if (level.getSpecialElementsDef() != null) {
				List<String> specialPatternsStart = new ArrayList<String>();
				List<String> specialPatternsEnd = new ArrayList<String>();
				HashMap<String, Integer> indexMap = new HashMap<String, Integer>();
				for (int j = 0; j < level.getSpecialElementsDef().length; j++) {
					String specialPattern = level.getSpecialElementsDef()[j];
					if (specialPattern.startsWith("^")) {
						indexMap.put(specialPattern.substring(1), j);
						specialPatternsStart.add(specialPattern.substring(1));
					} else {
						indexMap.put(specialPattern, j);
						specialPatternsEnd.add(specialPattern);
					}
				}

				List<ITreeElement> parents = manager.getElementsByAttribute(levelAttribute, previousLevel.getName().toString());
				for (ITreeElement parent : parents) {
					// is a special node added before
					if (parent.getAttributeValue(timeAttribute) == null) {
						continue;
					}
					if (!specialPatternsStart.isEmpty()) {
						ITreeElement[] children = parent.getChildren();
						HashMap<ITreeElement, Double> weights = new HashMap<ITreeElement, Double>();
						for (ITreeElement child : children)
							weights.put(child, child.getWeight(parent));
						manager.removeConsolidation(parent);
						ZonedDateTime c = getNodeDateTime(parent);
						for (String specialPattern : specialPatternsStart) {
							addSpecialNode(c, parent, level, specialPattern, indexMap.get(specialPattern));
						}
						for (ITreeElement child : children) {
							manager.addConsolidation(parent, child, weights.get(child));
						}
					}
					if (!specialPatternsEnd.isEmpty()) {
						ZonedDateTime c = getNodeDateTime(parent);
						for (String specialPattern : specialPatternsEnd) {
							addSpecialNode(c, parent, level, specialPattern, indexMap.get(specialPattern));
						}
					}
				}
			}
			previousLevel = level;

		}
	}

}

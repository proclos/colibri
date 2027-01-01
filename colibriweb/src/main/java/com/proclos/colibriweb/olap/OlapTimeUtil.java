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

import com.proclos.etl.core.util.Errors;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.commons.text.WordUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.util.UIMessageBuffer;
import com.proclos.etl.components.calendar.CalendarModel;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelDescriptor;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.tree.Consolidation;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;

public class OlapTimeUtil {
	private static final Logger log = LogManager.getLogger(OlapTimeUtil.class);

	private ManagedDimension dimension;
	private IDimension olapDimension;
	private DynamicForrest dynamicForrest;
	/** The dimension's calendar: names, dates and periods as its Calendar extract generated them. */
	private CalendarModel calendar;
	private List<LevelDescriptor> descriptors;
	private LevelDescriptor targetLevel;
	private LocalDate startDate;
	private LocalDate endDate;
	private LocalDate minDate;
	private LocalDate maxDate;
	private TreeNode<Object> uiRoot;
	private String yearRange;
	private Element params;
	private String extName = null;
	private ElementOperation operation = ElementOperation.SUM;
	private List<IElement.ElementOperation> operationValues;
	private SelectOneMenuListSelector<Levels> projectionSelector;
	private String projectionPattern;
	private UIMessageBuffer messageBuffer;

	private IElement oldValue;
	// the span of the time element being built, for its label (see ElementLabel)
	private LocalDate spanStart;
	private LocalDate spanEnd;

	public OlapTimeUtil(ManagedDimension dimension, DynamicForrest dynamicForrest, IElement oldValue, ElementOperation operation)
			throws ConfigurationException, ComponentRuntimeException {
		this.dimension = dimension;
		this.oldValue = oldValue;
		this.operation = operation;
		this.dynamicForrest = dynamicForrest;

		calendar = dimension.getCalendar();
		if (calendar == null || calendar.levels().isEmpty()) {
			throw new ConfigurationException("Unparsable time config");
		}
		descriptors = calendar.levels();
		targetLevel = calendar.deepest();
		yearRange = calculateYearRange();
		olapDimension = dimension.getConnection().getDatabase().getDimensionByName(dimension.getName());
	}

	public boolean isProjectionAllowed() {
		return Levels.days.equals(targetLevel.getName());
	}

	public SelectOneMenuListSelector<Levels> getProjectionSelector() {
		if (projectionSelector == null && Levels.days.equals(targetLevel.getName())) {
			List<Levels> selectionRoot = new ArrayList<>();
			for (Levels level : Levels.values()) {
				if (level.ordinal() > 0 && level.ordinal() < Levels.days.ordinal()) {
					selectionRoot.add(level);
				}
			}
			projectionSelector = new SelectOneMenuListSelector<>(new ArrayList<>(), selectionRoot);
		}
		return projectionSelector;
	}

	/** A time span the user chose that does not fit (shown to the user; nothing failed, so INFO in the log). */
	public void error(String message) {
		if (messageBuffer != null) {
			messageBuffer.getErrorMessages().add(message);
		}
		log.info("Refused time span: " + message);
	}

	/** The same out-of-range date comes with every load of the same View (dashboard filter Views): once a day, then DEBUG. */
	private void logOnceADay(String message) {
		if (com.proclos.colibriweb.util.LogOnce.firstToday("timerange\u0001" + message)) {
			log.warn(message + " (logged once a day)");
		} else {
			log.debug(message);
		}
	}

	public void warn(String message) {
		if (messageBuffer != null) {
			messageBuffer.getWarnMessages().add(message);
		}
		log.warn(message);
	}

	private String calculateYearRange() {
		LevelDescriptor years = calendar.level(Levels.years);
		if (years != null) {
			setMinDate(calendar.firstDay());
			setMaxDate(calendar.lastDay());
			return years.getStart() + ":" + years.getEnd();
		} else {
			int year = LocalDate.now().getYear();
			setMinDate(LocalDate.of(year, 1, 1));
			setMaxDate(LocalDate.of(year, 12, 31));
			return "c:c";
		}
	}

	/** The dimension's calendar (names, dates and periods of its elements). */
	public CalendarModel getCalendar() {
		return calendar;
	}

	public LevelDescriptor getMaxAvailableLevel() {
		return targetLevel;
	}

	static Set<IElement> compressElements(int levelIndex, Set<IElement> rawElements) {
		for (int i = levelIndex; i > 0; i--) {
			Set<IElement> levelSet = new LinkedHashSet<>();
			for (IElement e : rawElements) {
				IElement[] parents = e.getParents();
				if (parents.length > 0) {
					IElement parent = parents[0];
					List<IElement> childList = Arrays.asList(parent.getChildren());
					if (rawElements.containsAll(childList)) {
						levelSet.add(parent);
					} else {
						levelSet.add(e);
					}
				} else { // nothing above it (a day no month holds): it stays
					levelSet.add(e);
				}
			}
			if (levelSet.equals(rawElements)) {
				break;
			} else {
				rawElements = levelSet;
			}
		}
		return rawElements;
	}

	public String getDefaultProjectionPattern(Levels projection) {
		String yearPart = Levels.weeks.equals(projection) ? " YY" : " yy";
		return dimension.getTimeConfigurator().getPattern(Levels.root, projection) + "' "
				+ WordUtils.capitalize(projection.name()).substring(0, projection.name().length() - 1) + "'" + yearPart;
	}

	private ITreeElement projectElements(Levels projection, LevelDescriptor days, String name,
			Set<IElement> rawElements, Map<String, Object> configs) {
		try {
			ITreeElement result = updateElement(name, new ArrayList<>());
			final ITreeManager manager = dynamicForrest.getTreeManager(result.getName());
			manager.setType(DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES);
			String pattern = getProjectionPattern();
			if (pattern == null) {
				pattern = getDefaultProjectionPattern(projection);
			}
			List<IConsolidation> consList = new ArrayList<>();
			manager.addElements(rawElements.toArray(new IElement[rawElements.size()]), false, true);
			for (IElement e : rawElements) {
				ZonedDateTime zdt = (ZonedDateTime) configs.get(e.getKey());
				String cname = calendar.format(zdt, pattern, days.getLocale());
				IElement gen = manager.getElementByName(cname);
				if (gen == null) {
					gen = manager.addBaseElement(cname, ElementType.ELEMENT_CONSOLIDATED);
					consList.add(new Consolidation(result, gen, 1.0));
				}
				consList.add(new Consolidation(gen, e, 1.0));
			}
			manager.updateConsolidations(consList.toArray(new IConsolidation[consList.size()]));
			return result;
		} catch (Exception e) {
			log.warn("OlapTimeUtil.getDefaultProjectionPattern failed: " + Errors.describe(e), e);
			return null;
		}
	}

	public List<String> getValueHelp(LevelDescriptor level) {
		int levelIndex = descriptors.indexOf(level);
		List<String> result = new ArrayList<>();
		for (IElement e : olapDimension.getElements()) {
			if (PaloLibUtil.getElementDepth(e) == levelIndex) {
				result.add(e.getName());
			}
		}
		return result;
	}

	private ITreeElement updateElement(String timeElementName, List<INamedValue<Double>> children) {
		ITreeElement timeElement = null;
		if (oldValue != null) {
			timeElement = dynamicForrest.addSyntheticElement(oldValue.getName(), children, true, true, getOperation(), null); // update children with old name
			dynamicForrest.renameElement(oldValue.getName(), timeElementName); // rename now
		} else {
			timeElement = dynamicForrest.addSyntheticElement(timeElementName, children, true, true, getOperation(), null);
		}
		if (getParams() != null) {
			dynamicForrest.addAttributeValue(timeElement, DimensionMetadataUtil.ATT_TIMEINFO, getParams().clone());
		}
		if (ElementLabel.hasPlaceholder(timeElementName)) {
			// a name that names its dates ("... bis {end:dd.MM.}"): shown with the dates of the span just built
			String label = ElementLabel.resolve(timeElement.getName(), spanStart, spanEnd, calendar.locale());
			dynamicForrest.addAttributeValue(timeElement, DimensionMetadataUtil.ATT_LABEL, label);
		}
		return timeElement;
	}

	/**
	 * The elements of the days from start to end, each with its last day. A day the dimension doesn't have (a dimension built
	 * from the data) is skipped; only past the calendar's last day does the first missing one end the span.
	 */
	static <E> Map<E, LocalDate> elementsBetween(LocalDate start, LocalDate end, LocalDate lastDay, Function<LocalDate, E> elementOf) {
		Map<E, LocalDate> result = new LinkedHashMap<>();
		for (LocalDate day = start; day.equals(start) || !day.isAfter(end); day = day.plusDays(1)) {
			E element = elementOf.apply(day);
			if (element != null) {
				result.put(element, day);
			} else if (!result.isEmpty() && day.isAfter(lastDay)) {
				break;
			}
		}
		return result;
	}

	private ITreeElement createTimeElement(LocalDate start, LocalDate end) {
		spanStart = start;
		spanEnd = end;
		List<INamedValue<Double>> children = new ArrayList<>();
		LevelDescriptor level = getMaxAvailableLevel();
		ZoneId zoneId = calendar.zone();
		Map<String, Object> configs = new HashMap<>();
		String startName = calendar.nameOf(level, start);
		if (olapDimension.getElementByName(startName) == null) {
			logOnceADay("Start date not in dimension " + dimension.getName() + " date range: " + startName);
		}
		Map<IElement, LocalDate> days = elementsBetween(start, end, getMaxDate(), day -> olapDimension.getElementByName(calendar.nameOf(level, day)));
		Set<IElement> elements = new LinkedHashSet<>(days.keySet());
		days.forEach((element, day) -> configs.put(element.getKey(), day.atStartOfDay(zoneId)));
		String endName = calendar.nameOf(level, end);
		if (olapDimension.getElementByName(endName) == null) {
			logOnceADay("End date not in dimension " + dimension.getName() + " range: " + endName);
		}
		String timeElementName = "[" + startName + "-" + endName + "]";
		if (getExtName() != null) {
			timeElementName = getExtName();
		}
		if (isProjectionAllowed() && getProjectionSelector().getSelection() != null && elements.size() > 0) {
			return projectElements(getProjectionSelector().getSelection(), level, timeElementName, elements, configs);
		}
		if (ElementOperation.SUM.equals(getOperation())) {
			elements = compressElements(descriptors.indexOf(level), elements);
		}
		for (IElement e : elements) {
			children.add(new NamedValue<Double>(e.getName(), 1.0));
		}
		if (!children.isEmpty()) {
			return updateElement(timeElementName, children);
		} else {
			error("Time span does not match available time in dimension.");
		}
		return null;
	}

	private void buildTree(IElement[] children, TreeNode<Object> parentNode) {
		List<TreeNode<Object>> childNodes = new ArrayList<>(children.length);
		for (int i = 0; i < children.length; i++) {
			IElement element = children[i];
			TreeNode<Object> node = new DefaultTreeNode<>(element, null);
			childNodes.add(node);
			buildTree(element.getChildren(), node);
		}
		parentNode.getChildren().addAll(childNodes);
	}

	public ITreeElement createTimeElement() {
		return createTimeElement(startDate, endDate);
	}

	public boolean preview() {
		if (startDate != null && endDate != null) {
			if (startDate.isAfter(endDate)) {
				error("Start date must not be after end date.");
			} else {
				IElement timeElement = createTimeElement(startDate, endDate);
				if (timeElement != null && timeElement.getChildCount() > 0) {
					uiRoot = new DefaultTreeNode<>(null, null);
					buildTree(timeElement.getChildren(), uiRoot);
					dynamicForrest.setSelected(timeElement);
					oldValue = timeElement;
					return true;
				}
			}
		}
		return false;
	}

	public DynamicForrest getDynamicForrest() {
		return dynamicForrest;
	}

	public LocalDate getStartDate() {
		return startDate;
	}

	public void setStartDate(LocalDate startDate) {
		this.startDate = startDate;
	}

	/** Bridge for callers that still use java.util.Date. */
	public void setStartDate(Date startDate) {
		this.startDate = startDate != null ? startDate.toInstant().atZone(ZoneId.systemDefault()).toLocalDate() : null;
	}

	public LocalDate getEndDate() {
		return endDate;
	}

	public void setEndDate(LocalDate endDate) {
		this.endDate = endDate;
	}

	/** Bridge for callers that still use java.util.Date. */
	public void setEndDate(Date endDate) {
		this.endDate = endDate != null ? endDate.toInstant().atZone(ZoneId.systemDefault()).toLocalDate() : null;
	}

	public TreeNode<Object> getUiRoot() {
		return uiRoot;
	}

	public void setUiRoot(TreeNode<Object> uiRoot) {
		this.uiRoot = uiRoot;
	}

	public ManagedDimension getDimension() {
		return dimension;
	}

	public String getYearRange() {
		return yearRange;
	}

	public LocalDate getMinDate() {
		return minDate;
	}

	public void setMinDate(LocalDate minDate) {
		this.minDate = minDate;
	}

	public LocalDate getMaxDate() {
		return maxDate;
	}

	public void setMaxDate(LocalDate maxDate) {
		this.maxDate = maxDate;
	}

	public IElement getOldValue() {
		return oldValue;
	}

	public void setOldValue(IElement oldValue) {
		this.oldValue = oldValue;
	}

	public Element getParams() {
		return params;
	}

	public void setParams(Element params) {
		this.params = params;
	}

	public String getExtName() {
		return extName;
	}

	public void setExtName(String extName) {
		this.extName = extName;
	}

	public ElementOperation getOperation() {
		return operation;
	}

	public void setOperation(ElementOperation operation) {
		this.operation = operation;
	}

	public List<IElement.ElementOperation> getAvailableOperations() {
		if (operationValues == null) {
			operationValues = new ArrayList<>(Arrays.asList(IElement.ElementOperation.values()));
			operationValues.remove(ElementOperation.SCRIPT);
		}
		return operationValues;
	}

	public String getProjectionPattern() {
		return projectionPattern;
	}

	public void setProjectionPattern(String projectionPattern) {
		this.projectionPattern = projectionPattern;
	}

	public UIMessageBuffer getMessageBuffer() {
		return messageBuffer;
	}

	public void setMessageBuffer(UIMessageBuffer messageBuffer) {
		this.messageBuffer = messageBuffer;
	}

	public IDimension getOlapDimension() {
		return olapDimension;
	}

}

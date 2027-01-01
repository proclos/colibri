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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.google.common.collect.Lists;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.olap.DynamicAccessUI;
import com.proclos.colibriweb.editors.olap.IElementAccessProvider;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ElementAccess.Logic;
import com.proclos.colibriweb.entity.olap.ElementAccess.Mode;
import com.proclos.colibriweb.entity.olap.ElementAccess.Operator;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.util.LogOnce;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICell;
import com.proclos.joc.ICell.CellType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.IElementProxy;
import com.proclos.joc.core.Cell;

public class TimeCompareElement implements IElementProxy, IElementAccessProvider {

	private static final Logger log = LogManager.getLogger(TimeCompareElement.class);

	public enum CompareMode {
		DATE2DATE, TODAY2DATE, DATE2TODAY, PROGNOSIS
	}

	public enum ReferenceSelectionMode {
		MIN, MAX
	}

	private OlapTimeUtil timeUtil;
	private IElement referenceElement;
	private String referenceDimension;
	private Integer startPercent = 0;
	private Integer endPercent = 100;
	private String startAttribute;
	private String endAttribute;
	private String startFormat = LocaleUtil.getInstance().getDefaultDatePattern();
	private String endFormat = LocaleUtil.getInstance().getDefaultDatePattern();
	private LocalDate today;
	private Integer upperThreshold;
	private Integer lowerThreshold;

	private String config;
	private String todayFormat = "dd.MM.yyyy";
	private ITreeElement result = null;
	private CompareMode compareMode = CompareMode.DATE2DATE;
	private ReferenceSelectionMode refSelMode = ReferenceSelectionMode.MIN;
	private SelectOneMenuListSelector<String> referenceModeSelector;
	private SelectOneMenuListSelector<String> compareModeSelector;
	private SelectOneMenuListSelector<String> startAttributeSelector;
	private SelectOneMenuListSelector<String> endAttributeSelector;
	private SelectOneMenuListSelector<String> dimensionSelector;
	private Runnable changeListener;
	private Long offsetDays;
	private DynamicDimension dynamicDimension;
	private List<ElementWrapper> referenceElements = new ArrayList<>();
	private Long masterId;
	private Long offsetId;
	private Map<Long, LocalDate> referenceDates = new HashMap<Long, LocalDate>();

	public TimeCompareElement(DynamicDimension dynamicDimension, String config, IElement.ElementOperation operation) {
		try {
			if (config != null) {
				Element element = XMLUtil.stringTojdom(config);
				referenceDimension = element.getAttributeValue("dimension");
				startPercent = Integer.valueOf(element.getAttributeValue("startPercent"));
				endPercent = Integer.valueOf(element.getAttributeValue("endPercent"));
				startFormat = element.getAttributeValue("startFormat");
				endFormat = element.getAttributeValue("endFormat");
				startAttribute = element.getAttributeValue("startAttribute");
				endAttribute = element.getAttributeValue("endAttribute");
				compareMode = CompareMode.valueOf(element.getAttributeValue("compareMode", CompareMode.DATE2DATE.toString()));
				refSelMode = ReferenceSelectionMode.valueOf(element.getAttributeValue("refSelMode", ReferenceSelectionMode.MIN.toString()));
				// arimap, arimad, arimaq of older configurations (the forecast's former ARIMA part) are ignored
				if (element.getAttributeValue("upper") != null) {
					upperThreshold = Integer.valueOf(element.getAttributeValue("upper"));
				}
				if (element.getAttributeValue("lower") != null) {
					lowerThreshold = Integer.valueOf(element.getAttributeValue("lower"));
				}
				String todayString = element.getAttributeValue("today");
				if (todayString != null) {
					today = LocalDate.parse(todayString, DateTimeFormatter.ofPattern(todayFormat));
				}
			}
			this.dynamicDimension = dynamicDimension;
			DynamicForrest forrest = new DynamicForrest(dynamicDimension.getDynamicForrest());
			forrest.clear(); // remove all data
			timeUtil = new OlapTimeUtil(dynamicDimension.getManagedDimension(), forrest, null,
					ElementOperation.SUM.equals(operation) ? ElementOperation.LEAVES : operation);
			List<String> dimensions = dynamicDimension.getManagedDimension().getConnection().getDimensions().stream().map(d -> d.getName())
					.filter(n -> !n.equals(dynamicDimension.getName())).collect(Collectors.toList());
			setDimensionSelector(new SelectOneMenuListSelector<String>(referenceDimension, dimensions));
			getDimensionSelector().setSelectCallback(() -> setReferenceDimension(dimensionSelector.getSelection()));
			if (referenceDimension != null) {
				onDimensionSelect();
			} else {
				setStartAttributeSelector(new SelectOneMenuListSelector<String>(startAttribute, new ArrayList<>()));
				setEndAttributeSelector(new SelectOneMenuListSelector<String>(endAttribute, new ArrayList<>()));
			}
			List<String> modeValues = Arrays.asList(CompareMode.values()).stream().map(m -> m.toString()).collect(Collectors.toList());
			setCompareModeSelector(new SelectOneMenuListSelector<String>(compareMode.toString(), modeValues));
			getCompareModeSelector().setSelectCallback(() -> setCompareMode(CompareMode.valueOf(compareModeSelector.getSelection())));
			List<String> refSelValues = Arrays.asList(ReferenceSelectionMode.values()).stream().map(m -> m.toString()).collect(Collectors.toList());
			setReferenceModeSelector(new SelectOneMenuListSelector<String>(refSelMode.toString(), refSelValues));
			getReferenceModeSelector().setSelectCallback(() -> setRefSelMode(ReferenceSelectionMode.valueOf(referenceModeSelector.getSelection())));
		} catch (Exception e) {
			log.error("time comparison: configuration not readable: " + config, e);
		}
	}

	protected LocalDate getTodayLocal() {
		return today != null ? today : LocalDate.now();
	}

	public IElement getReferenceElement() {
		return referenceElement;
	}

	public void setReferenceElement(IElement referenceElement) {
		this.referenceElement = referenceElement;
		this.result = null; // force recalc on new reference element
	}

	public String getReferenceDimension() {
		return referenceDimension;
	}

	public void setReferenceDimension(String referenceDimension) {
		this.referenceDimension = referenceDimension;
	}

	public Integer getStartPercent() {
		return startPercent;
	}

	public void setStartPercent(Integer startPercent) {
		this.startPercent = startPercent;
	}

	public Integer getEndPercent() {
		return endPercent;
	}

	public void setEndPercent(Integer endPercent) {
		this.endPercent = endPercent;
	}

	public String getStartAttribute() {
		return startAttribute;
	}

	public void setStartAttribute(String startAttribute) {
		this.startAttribute = startAttribute;
	}

	public String getEndAttribute() {
		return endAttribute;
	}

	public void setEndAttribute(String endAttribute) {
		this.endAttribute = endAttribute;
	}

	public String getStartFormat() {
		return startFormat;
	}

	public void setStartFormat(String startFormat) {
		this.startFormat = startFormat;
	}

	public String getEndFormat() {
		return endFormat;
	}

	public void setEndFormat(String endFormat) {
		this.endFormat = endFormat;
	}

	public LocalDate getToday() {
		return today;
	}

	public void setToday(LocalDate today) {
		this.today = today;
	}

	public String getConfig() {
		return config;
	}

	public String getDisplayName() {
		switch (getCompareMode()) {
		case DATE2DATE:
			return "C*[" + getStartPercent() + "/" + getEndPercent() + "]";
		case TODAY2DATE:
			return "C*[now/" + getEndAttribute() + "]";
		case DATE2TODAY:
			return "C*[" + getStartAttribute() + "/now]";
		case PROGNOSIS:
			return "P*[now/" + getEndAttribute() + "]";
		default:
			return "C*[ERROR]";
		}

	}

	private Element generateConfig() {
		Element element = new Element("timeCompare");
		if (getReferenceDimension() != null) {
			element.setAttribute("dimension", getReferenceDimension());
		}
		element.setAttribute("startPercent", String.valueOf(getStartPercent()));
		element.setAttribute("endPercent", String.valueOf(getEndPercent()));
		element.setAttribute("startFormat", getStartFormat());
		element.setAttribute("endFormat", getEndFormat());
		element.setAttribute("refSelMode", getRefSelMode().toString());
		element.setAttribute("compareMode", getCompareMode().toString());
		if (getStartAttribute() != null) {
			element.setAttribute("startAttribute", getStartAttribute());
		}
		if (getEndAttribute() != null) {
			element.setAttribute("endAttribute", getEndAttribute());
		}
		if (today != null) {
			element.setAttribute("today", DateTimeFormatter.ofPattern(todayFormat).format(today));
		}
		if (upperThreshold != null) {
			element.setAttribute("upper", String.valueOf(upperThreshold));
		}
		if (lowerThreshold != null) {
			element.setAttribute("lower", String.valueOf(lowerThreshold));
		}
		return element;
	}

	/**
	 * An attribute's date, null where it has none or one that can't be read: one event without a date must not fail the View.
	 */
	static LocalDate dateOf(Object value, String format) {
		if (value == null || value.toString().isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(value.toString().trim(), DateTimeFormatter.ofPattern(format));
		} catch (DateTimeParseException e) {
			if (LogOnce.firstToday("timecompare\u0001" + value + "\u0001" + format)) {
				log.warn("time comparison: '" + value + "' is no date of the format " + format + ", left out (logged once a day)");
			}
			return null;
		}
	}

	private LocalDate getMinDimensionDate() {
		return DimensionTimeUtil.getDimensionDateRange(timeUtil, dynamicDimension.getRootElements().get(0)).getFirst();
	}

	@Override
	public IElement getElement() {
		if (result == null && referenceElement != null) {
			try {
				switch (getCompareMode()) {
				case DATE2DATE: {
					IAttribute startAtt = dynamicDimension.getAttributeByName(startAttribute);
					IAttribute endAtt = dynamicDimension.getAttributeByName(endAttribute);
					LocalDate startDate = dateOf(referenceElement.getAttributeValue(startAtt), startFormat);
					LocalDate endDate = dateOf(referenceElement.getAttributeValue(endAtt), endFormat);
					if (startDate != null && endDate != null) {
						long daysBetween = ChronoUnit.DAYS.between(startDate, endDate);
						long startOffset = (daysBetween * startPercent) / 100;
						long endOffset = (daysBetween * endPercent) / 100;
						endDate = startDate.plusDays(endOffset);
						startDate = startDate.plusDays(startOffset);
						timeUtil.setStartDate(startDate);
						timeUtil.setEndDate(endDate);
						timeUtil.setExtName(getDisplayName());
						result = timeUtil.createTimeElement();
					}
					break;
				}
				case DATE2TODAY: {
					IAttribute startAtt = dynamicDimension.getAttributeByName(startAttribute);
					LocalDate startDate = dateOf(referenceElement.getAttributeValue(startAtt), startFormat);
					if (startDate != null && getOffsetDays() != null) {
						LocalDate endDate = startDate.plusDays(getOffsetDays());
						timeUtil.setStartDate(startDate);
						timeUtil.setEndDate(endDate);
						timeUtil.setExtName(getDisplayName());
						result = timeUtil.createTimeElement();
					}
					break;
				}
				case PROGNOSIS: // fallthrough
				case TODAY2DATE: {
					IAttribute endAtt = dynamicDimension.getAttributeByName(endAttribute);
					LocalDate endDate = dateOf(referenceElement.getAttributeValue(endAtt), endFormat);
					if (endDate != null && getOffsetDays() != null) {
						endDate = endDate.minusDays(getOffsetDays());
						timeUtil.setStartDate(getMinDimensionDate());
						timeUtil.setEndDate(endDate);
						String name = getDisplayName() + (CompareMode.PROGNOSIS.equals(getCompareMode()) ? ".actual" : "");
						timeUtil.setExtName(name);
						result = timeUtil.createTimeElement();
					}
					break;
				}
				}
			} catch (Exception e) {
				log.error("time comparison " + getDisplayName() + ": element for " + referenceElement.getName() + " not built", e);
			} finally {
				if (result != null) {
					result.setValue(ElementType.ELEMENT_DYNAMIC_TIME_COMPARISON);
					result.setScript(getConfig());
				}
			}
		}
		return result;
	}

	private boolean isBetterMatch(long days, Long currentValue) {
		if (days < 0)
			return false;
		if (currentValue == null)
			return true;
		switch (getRefSelMode()) {
		case MIN: {
			return days < currentValue;
		}
		case MAX: {
			return days > currentValue;
		}
		}
		return false;
	}

	/** Counted back from the end: the days from yesterday, as the current day has no data until midnight; null once the end has passed. */
	static Long daysFromYesterday(LocalDate end, LocalDate today) {
		return today.isAfter(end) ? null : ChronoUnit.DAYS.between(today.minusDays(1), end);
	}

	/** Counted from the start: the days to yesterday; null for a period that starts today or later, it has no data yet. */
	static Long daysToYesterday(LocalDate start, LocalDate today) {
		return start.isBefore(today) ? ChronoUnit.DAYS.between(start, today.minusDays(1)) : null;
	}

	public void calculateDaysOffset(List<ElementWrapper> elements) {
		referenceElements.addAll(elements);
		Long calcOffset = null;
		switch (getCompareMode()) {
		case DATE2DATE:
			break;
		case PROGNOSIS: // fallthrough
		case TODAY2DATE: {
			IAttribute endAtt = dynamicDimension.getAttributeByName(endAttribute);
			for (ElementWrapper w : elements) {
				LocalDate endDate = dateOf(w.getElement().getAttributeValue(endAtt), endFormat);
				if (endDate != null) {
					referenceDates.put(w.getElement().getId(), endDate);
					Long days = daysFromYesterday(endDate, getTodayLocal());
					if (days != null && isBetterMatch(days, calcOffset)) {
						calcOffset = days;
						offsetId = w.getElement().getId();
					}

				}
			}
			break;
		}
		case DATE2TODAY: {
			IAttribute startAtt = dynamicDimension.getAttributeByName(startAttribute);
			IAttribute endAtt = dynamicDimension.getAttributeByName(endAttribute);
			for (ElementWrapper w : elements) {
				LocalDate endDate = dateOf(w.getElement().getAttributeValue(endAtt), endFormat);
				LocalDate startDate = dateOf(w.getElement().getAttributeValue(startAtt), startFormat);
				if (endDate != null && startDate != null) {
					Long days = getTodayLocal().isAfter(endDate) ? null : daysToYesterday(startDate, getTodayLocal());
					if (days != null && isBetterMatch(days, calcOffset)) {
						calcOffset = days;
					}
				}
			}
			break;
		}
		}
		if (calcOffset != null) {
			setOffsetDays(calcOffset);
			if (isPrognosis()) {
				IElement actualElement = dynamicDimension.getElementById(getMasterId());
				IElement parentElement = actualElement.getParents()[0];
				String parentTypePrefix = parentElement.getName().substring(0, 1);
				IElement prognosisElement = parentElement.getChildren()[0];
				String namePrefix = parentTypePrefix + "P*[" + getEndAttribute() + "-" + calcOffset + "days]";
				IAttribute nameAtt = new Attribute("Name", ElementType.ELEMENT_STRING);
				actualElement.setAttributeValue(nameAtt, namePrefix + ".actual");
				prognosisElement.setAttributeValue(nameAtt, namePrefix + ".prognosis");
				parentElement.setAttributeValue(nameAtt, namePrefix);
			}
		}
	}

	@Override
	public void save(DynamicAccessUI<?> holder, boolean allowNameAutoUpdate) {
		result = null;
		try {
			config = XMLUtil.jdomToString(generateConfig());
			IDynamicAccess element = holder.getElement();
			if (getConfig() != null) {
				element.setScript(getConfig());
				element.getElementFilters().clear(); // remove any filters left over from potential typ change and add filter for all base elements for default
				ElementAccess ea = new ElementAccess();
				ea.setAccept(Logic.accept);
				ea.setIgnoreCase(true);
				ea.setMode(Mode.onlyBases);
				ea.setOperator(Operator.like);
				ea.setValue(".");
				ea.setWeight(1.0);
				element.getElementFilters().add(ea);
				holder.handleFilterParent(ea);
				if (allowNameAutoUpdate) {
					element.setName(getDisplayName());
				}
			}
		} catch (Exception e) {
			log.error("time comparison: configuration not saved", e);
		}
	}

	public SelectOneMenuListSelector<String> getStartAttributeSelector() {
		return startAttributeSelector;
	}

	public void setStartAttributeSelector(SelectOneMenuListSelector<String> startAttributeSelector) {
		this.startAttributeSelector = startAttributeSelector;
	}

	public SelectOneMenuListSelector<String> getEndAttributeSelector() {
		return endAttributeSelector;
	}

	public void setEndAttributeSelector(SelectOneMenuListSelector<String> endAttributeSelector) {
		this.endAttributeSelector = endAttributeSelector;
	}

	public SelectOneMenuListSelector<String> getDimensionSelector() {
		return dimensionSelector;
	}

	public void setDimensionSelector(SelectOneMenuListSelector<String> dimensionSelector) {
		this.dimensionSelector = dimensionSelector;
	}

	public void onDimensionSelect() {
		try {
			String referenceDimension = getDimensionSelector().getSelection();
			List<String> attributes = Arrays
					.asList(timeUtil.getDimension().getConnection().managedDimension(referenceDimension).getOlapDimension().getAttributes()).stream()
					.map(a -> a.getName()).collect(Collectors.toList());
			setStartAttributeSelector(new SelectOneMenuListSelector<String>(startAttribute, attributes));
			getStartAttributeSelector().setSelectCallback(() -> setStartAttribute(startAttributeSelector.getSelection()));
			setEndAttributeSelector(new SelectOneMenuListSelector<String>(endAttribute, attributes));
			getEndAttributeSelector().setSelectCallback(() -> setEndAttribute(endAttributeSelector.getSelection()));
		} catch (Exception e) {
			log.error("time comparison: attributes of " + getDimensionSelector().getSelection() + " not readable", e);
		}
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

	public CompareMode getCompareMode() {
		return compareMode;
	}

	public void setCompareMode(CompareMode compareMode) {
		this.compareMode = compareMode;
	}

	public SelectOneMenuListSelector<String> getCompareModeSelector() {
		return compareModeSelector;
	}

	public void setCompareModeSelector(SelectOneMenuListSelector<String> compareModeSelector) {
		this.compareModeSelector = compareModeSelector;
	}

	public ReferenceSelectionMode getRefSelMode() {
		return refSelMode;
	}

	public void setRefSelMode(ReferenceSelectionMode refSelMode) {
		this.refSelMode = refSelMode;
	}

	public boolean needsStart() {
		return CompareMode.DATE2DATE.equals(getCompareMode()) || CompareMode.DATE2TODAY.equals(getCompareMode());
	}

	public boolean needsEnd() {
		return true;
	}

	public boolean needsPercent() {
		return CompareMode.DATE2DATE.equals(getCompareMode());
	}

	public SelectOneMenuListSelector<String> getReferenceModeSelector() {
		return referenceModeSelector;
	}

	public void setReferenceModeSelector(SelectOneMenuListSelector<String> referenceModeSelector) {
		this.referenceModeSelector = referenceModeSelector;
	}

	public Long getOffsetDays() {
		return offsetDays;
	}

	public void setOffsetDays(Long offsetDays) {
		this.offsetDays = offsetDays;
	}

	public boolean isPrognosis() {
		return CompareMode.PROGNOSIS.equals(getCompareMode());
	}

	public static boolean isPrognosis(String config) {
		try {
			if (config != null) {
				Element element = XMLUtil.stringTojdom(config);
				return CompareMode.PROGNOSIS.equals(CompareMode.valueOf(element.getAttributeValue("compareMode", CompareMode.DATE2DATE.toString())));
			}
		} catch (Exception e) {
			// not a valid configuration: not a prognosis
		}
		return false;
	}

	public static ITreeElement transformPrognosis(ITreeManager manager, IDimension dimension) {
		String resultName = manager.getName();
		ITreeElement actual = manager.renameElement(resultName, resultName + ".actual");
		ITreeElement prognosis = manager.addBaseElement(resultName + ".prognosis", ElementType.ELEMENT_DYNAMIC);
		ITreeElement newRoot = manager.addBaseElement(resultName, ElementType.ELEMENT_DYNAMIC);
		List<IElement> leaves = dimension.getElementsSet().stream().filter(e -> e.getChildCount() == 0).collect(Collectors.toList());
		Collections.sort(leaves, (o1, o2) -> Integer.valueOf(o1.getPosition()).compareTo(o2.getPosition()));
		manager.addElements(leaves.toArray(new IElement[leaves.size()]), false);
		manager.setAutoCommit(false);
		for (IElement l : leaves) {
			manager.addConsolidation(prognosis, l, null);
		}
		manager.addConsolidation(newRoot, prognosis, 0.0);
		manager.addConsolidation(newRoot, actual, 0.0);
		manager.commitConsolidations();
		manager.setAutoCommit(true);
		if (manager.getAttributeByName("Name") == null) {
			manager.addAttribute("Name", ElementType.ELEMENT_STRING);
		}
		return newRoot;
	}

	private List<Integer> getComparePath(List<Integer> origPath, Set<Integer> remove) {
		List<Integer> result = new ArrayList<Integer>(origPath.size() - remove.size());
		for (int i = 0; i < origPath.size(); i++) {
			if (!remove.contains(i)) {
				result.add(origPath.get(i));
			}
		}
		return result;
	}

	/**
	 * The reference elements whose end date lies before today: only their final is known, so only they serve as comparison
	 * for a forecast (an element still selling would pull it down).
	 */
	static Set<Integer> finishedReferences(Map<Long, LocalDate> referenceDates, LocalDate today) {
		return referenceDates.entrySet().stream().filter(e -> e.getValue() != null && e.getValue().isBefore(today)).map(e -> e.getKey().intValue())
				.collect(Collectors.toSet());
	}

	public void doPrognosis(Collection<DynamicDimension> dimensions, Map<List<Integer>, ICell> cells, Map<String, Integer> dimPosLookup) {
		Optional<DynamicDimension> measureDim = dimensions.stream().filter(d -> d.getManagedDimension().isMeasuresDimension()).findFirst();
		if (masterId != null) {
			IElement actualElement = dynamicDimension.getElementById(getMasterId());
			IElement parentElement = actualElement.getParents()[0];
			IElement prognosisElement = parentElement.getChildren()[0];
			Integer dimPos = dimPosLookup.get(dynamicDimension.getName());
			if (measureDim.isPresent() && offsetId != null && offsetDays != null) {
				// build visible selection coordinates
				List<List<Integer>> coordinates = new ArrayList<List<Integer>>(Collections.nCopies(dimPosLookup.size(), null));
				for (DynamicDimension d : dimensions) {
					List<Integer> dimCoordinates;
					if (d.getName().equals(getReferenceDimension())) {
						dimCoordinates = referenceElements.stream().map(e -> e.getPaloElementId().intValue()).collect(Collectors.toList());
					} else {
						dimCoordinates = d.getSelectionHandler().getCalculationSelection().stream().map(e -> e.getPaloElementId().intValue())
								.collect(Collectors.toList());
					}
					coordinates.set(dimPosLookup.get(d.getName()), dimCoordinates);
				}
				// build cartesion product - all cells adresses needed
				List<List<Integer>> cartesian = Lists.cartesianProduct(coordinates);
				Integer measurePos = dimPosLookup.get(measureDim.get().getName());
				Integer refPos = dimPosLookup.get(getReferenceDimension());
				Map<Integer, Map<List<Integer>, ICell>> actuals = new HashMap<Integer, Map<List<Integer>, ICell>>();
				Map<Integer, Map<List<Integer>, ICell>> forecasts = new HashMap<Integer, Map<List<Integer>, ICell>>();
				// dimensions to ignore for build
				Set<Integer> coordsIgnore = new HashSet<Integer>();
				Set<Integer> refIds = referenceElements.stream().map(e -> e.getId().intValue()).collect(Collectors.toSet());
				coordsIgnore.add(dimPos);
				coordsIgnore.add(refPos);
				// build seperate maps for actuals and forecast for each reference element
				for (List<Integer> c : cartesian) {
					if (c.get(measurePos) < 0) { // ignore measures dynamic elements
						continue;
					}
					Integer id = c.get(dimPos);
					Integer refId = c.get(refPos);
					if (refIds.contains(refId)) {
						if (id.equals(actualElement.getId().intValue())) {
							Map<List<Integer>, ICell> actualCells = actuals.get(refId);
							if (actualCells == null) {
								actualCells = new HashMap<List<Integer>, ICell>();
								actuals.put(refId, actualCells);
							}
							actualCells.put(getComparePath(c, coordsIgnore), cells.get(c));
						}
						if (id.equals(prognosisElement.getId().intValue())) {
							Map<List<Integer>, ICell> forecastCells = forecasts.get(refId);
							if (forecastCells == null) {
								forecastCells = new HashMap<List<Integer>, ICell>();
								forecasts.put(refId, forecastCells);
							}
							forecastCells.put(getComparePath(c, coordsIgnore), cells.get(c));
						}
					}
				}
				// combine actuals and forecast cells into prognosis cells
				Map<Integer, Map<List<Integer>, PrognosisCell>> progCells = new HashMap<>();
				Set<Integer> finished = finishedReferences(referenceDates, getTodayLocal());
				for (Integer refId : forecasts.keySet()) {
					Map<List<Integer>, ICell> fcs = forecasts.get(refId);
					for (List<Integer> cellKey : fcs.keySet()) {
						ICell sourceCell = fcs.get(cellKey);
						if (sourceCell != null) {
							PrognosisCell progCell = new PrognosisCell(sourceCell, getUpperThreshold(), getLowerThreshold());
							if (today != null) {
								progCell.filter(getTodayLocal(), dimPos, name -> timeUtil.getCalendar().dateOf(timeUtil.getMaxAvailableLevel(), name));
							}
							progCell.setActual(actuals.get(refId).get(cellKey));
							Map<List<Integer>, PrognosisCell> progMap = progCells.get(refId);
							if (progMap == null) {
								progMap = new HashMap<List<Integer>, PrognosisCell>();
								progCells.put(refId, progMap);
							}
							progMap.put(cellKey, progCell);
						}
					}
				}
				// combine historical data into cells used for prognosis: the other selected elements whose final is known
				Map<List<Integer>, PrognosisCell> progMap = progCells.remove(offsetId.intValue());
				if (progMap != null) {
					for (List<Integer> key : progMap.keySet()) {
						PrognosisCell target = progMap.get(key);
						for (Integer refKey : progCells.keySet()) {
							PrognosisCell source = finished.contains(refKey) ? progCells.get(refKey).get(key) : null;
							if (source != null) {
								target.addHistoryCell(refKey, source);
							}
						}
					}
					// apply prognosis overlay to cell buffer.
					for (PrognosisCell c : progMap.values()) {
						cells.put(c.getPathIds(), c);
					}

				}
			}
			// remap progosis cells to parent element
			Integer parentId = parentElement.getId().intValue();
			Integer progosisId = prognosisElement.getId().intValue();
			Set<List<Integer>> toRemove = new HashSet<>();
			Map<List<Integer>, ICell> toAdd = new HashMap<>();
			for (List<Integer> key : cells.keySet()) {
				if (key.get(dimPos).equals(progosisId)) {
					toRemove.add(key);
					ICell c = cells.get(key);
					List<Integer> path = new ArrayList<Integer>(key);
					path.set(dimPos, parentId);
					OverlayCell overlay = new OverlayCell(new Cell(path, null, CellType.CELL_NUMERIC, c.getDimensions(), null),
							CellsUtil.getNumericValue(c.getValue()));
					overlay.setMarkup(c.getMarkup());
					toAdd.put(path, overlay);
					toRemove.add(key);
				}
			}
			toRemove.forEach(k -> cells.remove(k));
			cells.putAll(toAdd);
		}
	}

	public Long getMasterId() {
		return masterId;
	}

	public void setMasterId(Long masterId) {
		this.masterId = masterId;
	}

	public Integer getUpperThreshold() {
		return upperThreshold;
	}

	public void setUpperThreshold(Integer upperThreshold) {
		this.upperThreshold = upperThreshold;
	}

	public Integer getLowerThreshold() {
		return lowerThreshold;
	}

	public void setLowerThreshold(Integer lowerThreshold) {
		this.lowerThreshold = lowerThreshold;
	}

	public DynamicDimension getDynamicDimension() {
		return dynamicDimension;
	}

}

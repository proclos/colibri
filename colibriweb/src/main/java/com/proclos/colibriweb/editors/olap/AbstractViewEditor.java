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

package com.proclos.colibriweb.editors.olap;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import io.quarkus.security.UnauthorizedException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.primefaces.event.ReorderEvent;
import org.primefaces.event.SelectEvent;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;
import com.proclos.colibriweb.modules.StoreHelper;
import com.proclos.colibriweb.modules.olap.DynamicElementList;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.CurrentProject;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.colibriweb.util.calendar.CalendarCalculator;
import com.proclos.colibriweb.util.calendar.CalendarDateItem;
import com.proclos.colibriweb.util.calendar.CalendarEdit;
import com.proclos.colibriweb.util.calendar.CalendarEdit.CalendarItem;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ElementAttribute;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

import jakarta.enterprise.inject.Instance;
import jakarta.faces.model.SelectItem;
import jakarta.inject.Inject;

public abstract class AbstractViewEditor<S extends View, T extends BaseEntity> extends ConnectionEditor<T> {

	private static final Logger log = LogManager.getLogger(AbstractViewEditor.class);

	private static record DropRoleTuple(Long id, ColumnRole role) {
	}

	@Inject
	protected CurrentProject globalProject;

	@Inject
	protected Instance<DynamicElementList> dynamicElementList;

	@Inject
	protected Instance<DynamicElementUI> dynamicElementUIInstance;

	public class DimensionConfig {

		private DynamicDimension dimension;
		private ColumnRole role;
		private SelectOneMenuListSelector<IAttribute> attributeSelector;
		private ElementSelector elementSelector;
		private Long filterId;
		private DynamicElementList dynamicElementList;
		private LocalDate startDate;
		private LocalDate endDate;
		private boolean calendarPanelExpanded;

		public DimensionConfig(DynamicDimension dimension, ColumnRole role) {
			this.dimension = dimension;
			this.role = role;
			refresh();
		}

		public ColumnRole getRole() {
			return role;
		}

		public Long getKey() {
			return dimension != null ? dimension.getId() : -1;
		}

		public void setRole(ColumnRole role) {
			this.role = role;
		}

		public DynamicDimension getDimension() {
			return dimension;
		}

		public void setDimension(DynamicDimension dimension) {
			this.dimension = dimension;
		}

		public boolean showAttribute() {
			return dimension != null && (role == ColumnRole.ROW || role == ColumnRole.COLUMN);
		}

		public boolean showSelection() {
			return dimension != null && role == ColumnRole.FILTER;
		}

		public SelectOneMenuListSelector<IAttribute> getAttributeSelector() {
			if (attributeSelector == null && dimension != null) {
				List<String> availableAttributes = dimension.getAvailableAttributes(true, false);
				List<IAttribute> attributes = availableAttributes.stream().map(a -> dimension.getAttributeByName(a)).collect(Collectors.toList());
				IAttribute elementAttribute = new ElementAttribute("-", dimension.getFriendlyName());
				attributes.add(0, elementAttribute);
				attributeSelector = new SelectOneMenuListSelector<IAttribute>(new ArrayList<>(), attributes);
				if (dimension.getSelectionHandler().getAttribute() != null) {
					attributeSelector.setSelection(dimension.getSelectionHandler().getAttribute());
				} else {
					attributeSelector.setSelection(elementAttribute);
				}
				attributeSelector.setSelectCallback(() -> onFilterAttributeChanged());
			}
			return attributeSelector;
		}

		public void setAttributeSelector(SelectOneMenuListSelector<IAttribute> attributeSelector) {
			this.attributeSelector = attributeSelector;
		}

		protected void onFilterAttributeChanged() {
			checkFilterChange();
			IAttribute sel = getAttributeSelector().getSelection();
			dimension.getSelectionHandler().setAttribute(sel);
			getViewDetail().resetOlapData(); // just reset presentation - no recalc
			updateUIViewTable();
			setUnsavedChanges(true);
		}

		public void selectionChanged() {
			getViewDetail().checkAutoCalc();
			updateUIViewTable();
			setUnsavedChanges(true);
		}

		public ElementSelector getElementSelector() {
			if (elementSelector == null) {
				elementSelector = new ElementSelector(getDimension(), getNumberFormat(), getLanguage(), getDynElementPrefix(), getAttributeSelector(), true);
				elementSelector.setMinFilterDigits(2);
			}
			return elementSelector;
		}

		public void setElementSelector(ElementSelector elementSelector) {
			this.elementSelector = elementSelector;
		}

		public void handleSelect(SelectEvent<Long> event) {
			checkFilterChange();
			Long id = event.getObject();
			if (id != null) {
				ElementWrapper w = new ElementWrapper(dimension.getElementById(id), new String[] {});
				dimension.getSelectionHandler().setSelectedFilterElement(w);
				selectionChanged();
			}
		}

		public Long getFilterId() {
			return filterId;
		}

		public void setFilterId(Long filterId) {
			this.filterId = filterId;
		}

		public String getFilterLabel(Long id) {
			return getFilterLabel(new ElementWrapper(dimension.getElementById(id), new String[] {}));
		}

		public String getFilterLabel(ElementWrapper w) {
			if (w != null && w.getElement() != null) {
				return w.toString(dimension.getSelectionHandler().getAttribute(), true);
			}
			return "-";
		}

		/** The selected filter element as text, for the report pages. */
		public String getFilterText() {
			return dimension != null ? getFilterLabel(dimension.getSelectionHandler().getSelectedFilterElement()) : "-";
		}

		private DynamicElementList getDynamicElementList() {
			if (dynamicElementList == null) {
				dynamicElementList = AbstractViewEditor.this.dynamicElementList.get();
				TransferableContext context = new TransferableContext();
				context.setProject(getPersistedView().getProject());
				context.setConnection(getPersistedView().getConnection());
				context.setDimension(dimension.getManagedDimension());
				dynamicElementList.setContext(context);
				dynamicElementList.setView(getPersistedView());
				ModuleConfig deConfig = new ModuleConfig();
				deConfig.setName("dynamicElements");
				deConfig.setLabel("Dynamic Elements");
				deConfig.setScope(userSession.getCurrentScope());
				dynamicElementList.initialize(deConfig);
			}
			return dynamicElementList;
		}

		public LocalDate getEndDate() {
			return endDate;
		}

		public void setEndDate(LocalDate endDate) {
			this.endDate = endDate;
		}

		public LocalDate getStartDate() {
			return startDate;
		}

		public void setStartDate(LocalDate startDate) {
			this.startDate = startDate;
		}

		public boolean isCalendarPanelExpanded() {
			return calendarPanelExpanded;
		}

		public void setCalendarPanelExpanded(boolean calendarPanelExpanded) {
			this.calendarPanelExpanded = calendarPanelExpanded;
		}

		public void toggleCalendarPanelExpanded() {
			calendarPanelExpanded = !calendarPanelExpanded;
		}

		protected DynamicElementUI getOrCreateLocalTimespan(String name) {
			DynamicElementUI ui = getSelectedDynamicElement();
			try {
				IElement selectedFilter = dimension.getSelectionHandler().getSelectedFilterElement().getElement();
				Optional<DynamicElement> optDyn = getDynamicElementList().getAllResults().stream().filter(d -> name.equals(d.getName())).findAny();
				if (!optDyn.isPresent() && selectedFilter != null && selectedFilter.getType().equals(ElementType.ELEMENT_DYNAMIC_TIME)) {
					// reuse existing if local time
					optDyn = getDynamicElementList().getAllResults().stream()
							.filter(d -> selectedFilter.getName().equals(DimensionMetadataUtil.SYNPREFIX + d.getName())).findAny();
				}
				if (optDyn.isPresent()) {
					DynamicElement dyn = optDyn.get();
					dyn.setActive(true); // in case we recycle deactiviated element
					ui.setId(dyn.getId());
				} else {
					DynamicElement dyn = createDynamicElement(dimension.getManagedDimension());
					ui.setInstance(dyn);
					ui.instanceSelected();
				}
				ui.initEditor(dimension);
			} catch (Exception e) {
				log.warn("Time span element not created: " + Errors.describe(e), e);
			} finally {
				calendarPanelExpanded = false;
			}
			return ui;
		}

		public void onCalendarCommand(String command) {
			checkFilterChange();
			// --- cast event --------------------------------------------
			DynamicDimension dd = dimension;
			boolean isFilter = role == ColumnRole.FILTER;

			try {
				DynamicElementUI dynUI = null;
				if (command == null) {
					if (startDate != null || endDate != null) {
						CalendarDateItem startOption = new CalendarDateItem(startDate != null ? startDate : LocalDate.of(2019, 1, 1));
						CalendarDateItem endOption = new CalendarDateItem(endDate != null ? endDate : LocalDate.now());
						String name = new CalendarCalculator(startOption, endOption, null).getName();
						dynUI = getOrCreateLocalTimespan(name);
						CalendarEdit cal = dynUI.getCalendarEdit();
						cal.setStartOption(new CalendarItem(CalendarEdit.DAYS, startOption));
						cal.setEndOption(new CalendarItem(CalendarEdit.DAYS, endOption));
						cal.applyChanges();
						dynUI.getElement().setName(name);
					}
				} else if (CalendarEdit.isPreset(command)) {
					dynUI = getOrCreateLocalTimespan(command);
					dynUI.getCalendarEdit().setPreset(command);
					dynUI.getElement().setName(command);
				}
				if (dynUI != null) {
					dynUI.applyChanges();

					ITreeManager manager = dynUI.getDynamicTree();
					IElement e = manager.getElementByName(manager.getName());
					dynUI.getCalendarEdit().getTimeUtil().getMessageBuffer().flush();
					if (e != null) {
						updateSampleSelection(dd, e, isFilter, true);
						getViewDetail().checkAutoCalc();
						updateUIViewTable();
						refreshConfigTree();
					}
				}
			} catch (UnauthorizedException e) {
				throw e; // a refusal is not a failed time span: it was swallowed here, so the filter silently kept its range
			} catch (Exception e) {
				log.error("Time span of " + dd.getName() + " not applied: " + e.getMessage(), e);
				AbstractViewEditor.this.error("Time span not applied: " + e.getMessage());
			}
		}

		public void refresh() {
			attributeSelector = null;
			if (elementSelector != null) {
				elementSelector.refresh();
			}
			if (dimension != null) {
				if (dimension.getSelectionHandler().getSelectedFilterElement() != null) {
					this.filterId = dimension.getSelectionHandler().getSelectedFilterElement().getId();
				} else {
					this.filterId = 0L;
					dimension.getSelectionHandler().setSelectedFilterElement(new ElementWrapper(dimension.getElementById(0), null));
				}
			}
		}
	}

	protected boolean dimChangesDone = false;
	private DimensionConfig selectedDimensionConfig;
	private StoreHelper storeHelper;
	protected List<DimensionConfig> dimensionConfig = null;
	protected String dimensionDropRoles = null;
	private SelectOneMenuListSelector<CellFormat> defaultFormatSelector = null;
	private SelectOneMenuListSelector<SelectItem> defaultLanguageSelector = null;

	public AbstractViewEditor() {
	}

	/**
	 * Rights for changing a filter's selection (element, attribute, time span): the change stays in the editor until a save, which
	 * has its own check. Here the edit permission; the portal's dashboards allow it to whoever may view them.
	 */
	protected void checkFilterChange() throws UnauthorizedException {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
	}

	@Override
	public void clear() {
		super.clear();
		selectedDimensionConfig = null;
		dimensionConfig = null;
		storeHelper = null;
		dimChangesDone = false;
	}

	protected abstract S getView();

	protected abstract S getPersistedView();

	protected abstract LayoutDetail<?> getViewDetail();

	public abstract boolean isEmbedded();

	public abstract String getOlapDatabaseName();

	protected boolean applyEditDimensionInternal(ElementSelector es) {
		DynamicDimension dd = es.getDimension();
		boolean selectionModified = false;
		if (getViewDetail() != null) {
			boolean isFilter = getViewDetail().getFilters().contains(dd) || getViewDetail().getUnused().contains(dd);
			selectionModified = selectionModified || es.updateElementSelection(isFilter);

			// --- set DisplayAttribute ---------------------------
			IAttribute selectedAttribute = es.getAttributeListSelector().getSelection();
			if (selectedAttribute != null && !ElementType.ELEMENT_CONSOLIDATED.equals(selectedAttribute.getType())) { // HACK: we use type CONSOLIDATED for dummy attribute to display element as attribute

				dd.getSelectionHandler().setAttribute(dd.getAttributeByName(selectedAttribute.getName()));
			} else {
				dd.getSelectionHandler().setAttribute(null);
			}
			getViewDetail().checkFilterUnused(dd);
		}
		return selectionModified;
	}

	protected void refreshConfigTree() {
		dimensionConfig.forEach(d -> d.refresh());
		updateUISettingsPanel();
		setUnsavedChanges(true);
	}

	public void applyEditDimensions(ElementSelector es) {
		if (es != null) {
			Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
			if (applyEditDimensionInternal(es) || dimChangesDone) {
				getViewDetail().checkAutoCalc();
				es.resetDirty();
				dimChangesDone = false;
			}
			refreshConfigTree();
			updateUIViewTable();
			info("Dimension applied");
		}
	}

	@Override
	public void applyDimensionEditor() {
		applyEditDimensions(getSelectedDimensionConfig().getElementSelector());
	}

	@Override
	protected DynamicDimension getDynamicDimension(ManagedDimension managedDimension) throws ComponentRuntimeException {
		return getViewDetail().getDynamicDimensionByName(managedDimension.getName()).get();
	}

	@Override
	protected DimensionAccess createDimensionAccess() {
		return null;
	}

	@Override
	protected void editDimensionAccess(DimensionAccess element) {
	}

	protected boolean updateSampleSelection(DynamicDimension dd, IElement element, boolean isFilter, boolean autoselect) {
		ElementWrapper es = new ElementWrapper(element, new String[0]);
		if (autoselect) {
			dd.getSelectionHandler().getSelectedElementObjects().remove(es);
			dd.getSelectionHandler().getSelectedElementObjects().add(0, es);
		}
		if (autoselect && isFilter) {
			dd.getSelectionHandler().setSelectedFilterElement(es);
		}
		return dd.getSelectionHandler().getSelectedElementObjects().contains(es);
	}

	protected void dynamicElementApplied(DynamicElement element, ITreeManager dynamicTree, boolean isFilter, boolean autoselect) {
		try {
			DynamicDimension dd = getDynamicDimension(element.getDimension());
			IElement e = dynamicTree.getElementByName(dynamicTree.getName());
			if (e != null) {
				updateSampleSelection(dd, e, isFilter, autoselect);
				getViewDetail().checkAutoCalc();
				updateUIViewTable();
				refreshConfigTree();
			}
		} catch (Exception e) {
			log.warn("Dynamic element not applied to the View: " + Errors.describe(e), e);
		}
	}

	protected abstract void updateUIViewTable();

	public DimensionConfig getSelectedDimensionConfig() {
		return selectedDimensionConfig;
	}

	public void setSelectedDimensionConfig(DimensionConfig selectedDimensionConfig) {
		this.selectedDimensionConfig = selectedDimensionConfig;
	}

	public ElementSelector getSelectedDimensionSelector() {
		return getSelectedDimensionConfig() != null ? getSelectedDimensionConfig().getElementSelector() : null;
	}

	protected void refreshSelectorAttributes() {
		if (getSelectedDimensionSelector() != null) {
			getSelectedDimensionSelector().setAttributeListSelector(null);
			getSelectedDimensionSelector().setAttributeTreeSelector(null);
			getSelectedDimensionConfig().setAttributeSelector(null);
			getSelectedDimensionSelector().setAttributeSelectorTemplate(getSelectedDimensionConfig().getAttributeSelector());
			getSelectedDimensionSelector().refreshKeepingSelection();
			getSelectedDimensionSelector().setDirty();
			selectedDimension.getAttributeList().setDirty();
		}
	}

	protected void ensureDimensionPlaceholders(List<DimensionConfig> dimensionConfig) {
		if (dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.ROW).findFirst().isEmpty()) {
			dimensionConfig.add(new DimensionConfig(null, ColumnRole.ROW));
		}
		if (dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.COLUMN).findFirst().isEmpty()) {
			dimensionConfig.add(new DimensionConfig(null, ColumnRole.COLUMN));
		}
		if (dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.FILTER).findFirst().isEmpty()
				&& dimensionConfig.stream().filter(d -> d.getRole() == ColumnRole.UNUSED).findFirst().isEmpty()) {
			dimensionConfig.add(new DimensionConfig(null, ColumnRole.FILTER));
		}
	}

	public List<DimensionConfig> getDimensionConfig() {
		if (dimensionConfig == null) {
			dimensionConfig = new ArrayList<>();
			for (DynamicDimension dw : getViewDetail().getRows()) {
				dimensionConfig.add(new DimensionConfig(dw, ColumnRole.ROW));
			}

			for (DynamicDimension dw : getViewDetail().getColumns()) {
				dimensionConfig.add(new DimensionConfig(dw, ColumnRole.COLUMN));
			}

			for (DynamicDimension dw : getViewDetail().getFilters()) {
				dimensionConfig.add(new DimensionConfig(dw, ColumnRole.FILTER));
			}
			for (DynamicDimension dw : getViewDetail().getUnused()) {
				dimensionConfig.add(new DimensionConfig(dw, ColumnRole.UNUSED));
			}
			ensureDimensionPlaceholders(dimensionConfig);
		}
		return dimensionConfig;
	}

	public void applyDimensionConfig() {
		java.util.Map<String, List<String>> outerBefore = getViewDetail().axisOuter();
		getViewDetail().getRows().clear();
		getViewDetail().getColumns().clear();
		getViewDetail().getFilters().clear();
		getViewDetail().getUnused().clear();
		for (DimensionConfig dc : getDimensionConfig()) {
			if (dc.getDimension() == null) {
				continue;
			}
			switch (dc.getRole()) {
			case ROW:
				getViewDetail().getRows().add(dc.getDimension());
				break;
			case COLUMN:
				getViewDetail().getColumns().add(dc.getDimension());
				break;
			case FILTER:
				getViewDetail().getFilters().add(dc.getDimension());
				break;
			case UNUSED:
				getViewDetail().getUnused().add(dc.getDimension());
				break;
			default:
				break;
			}
		}
		getViewDetail().resetMovedSections(outerBefore);
		getViewDetail().getSortMap().clear();
		getViewDetail().calculateOlapData();
		updateUIViewTable();
		setUnsavedChanges(true);
	}

	public String getDimensionDropRoles() {
		return dimensionDropRoles;
	}

	public void setDimensionDropRoles(String dimensionDropRoles) {
		this.dimensionDropRoles = dimensionDropRoles;
	}

	protected ColumnRole remapFilterRole(DimensionConfig dc, ColumnRole role) {
		if (dc.getDimension().getManagedDimension().isTimeDimension()) {
			return ColumnRole.FILTER;
		}
		boolean isFilter = dc.getDimension().getSelectionHandler().getSelectedElementObjects().size() > 1 || dc.getDimension().isFiltering();
		return isFilter ? ColumnRole.FILTER : ColumnRole.UNUSED;
	}

	public void onDimensionReorder(ReorderEvent event) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		if (dimensionDropRoles == null || dimensionDropRoles.isBlank()) {
			return;
		}

		try {
			List<DimensionConfig> originalConfig = getDimensionConfig();
			List<DropRoleTuple> tuples = parseDropRoleTuples(dimensionDropRoles);
			if (tuples.isEmpty()) {
				return;
			}

			// Build new config list in exact tuple order by id-based matching
			List<DimensionConfig> newConfig = new ArrayList<>();
			for (DropRoleTuple tuple : tuples) {
				DimensionConfig matched = originalConfig.stream()
						.filter(dc -> dc.getDimension() != null && Objects.equals(dc.getDimension().getId(), tuple.id())).findFirst().orElse(null);
				if (matched != null) {
					ColumnRole newRole = tuple.role();
					if (matched.getDimension() != null && (newRole == ColumnRole.FILTER || newRole == ColumnRole.UNUSED)) {
						newRole = remapFilterRole(matched, newRole);
					}
					boolean roleChanged = matched.getRole() != newRole;
					if (roleChanged) {
						matched.getDimension().setExpanded(false);
					}
					matched.setRole(newRole);
					newConfig.add(matched);
				}
			}

			// Replace dimensionConfig with new ordered list
			if (!newConfig.isEmpty()) {
				// what the page didn't send keeps its role, or the dimension would drop out of the View
				for (DimensionConfig config : originalConfig) {
					if (config.getDimension() != null && !newConfig.contains(config)) {
						newConfig.add(config);
					}
				}
				ensureDimensionPlaceholders(newConfig);
				dimensionConfig = newConfig;
				applyDimensionConfig();
			}
		} catch (Exception e) {
			log.error("The dimensions can't be moved: " + e.getMessage(), e);
		}
	}

	private List<DropRoleTuple> parseDropRoleTuples(String payload) {
		List<DropRoleTuple> tuples = new ArrayList<>();
		String stripped = payload.trim();
		if (!stripped.startsWith("[{")) {
			return tuples;
		}

		Pattern objectPattern = Pattern.compile("\\{[^}]*\\}");
		Pattern rolePattern = Pattern.compile("\"role\"\\s*:\\s*\"([^\"]+)\"");
		Pattern idPattern = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]*)\"");
		Matcher objectMatcher = objectPattern.matcher(stripped);
		while (objectMatcher.find()) {
			String objectJson = objectMatcher.group();
			Matcher roleMatcher = rolePattern.matcher(objectJson);
			if (!roleMatcher.find()) {
				continue;
			}
			ColumnRole role = ColumnRole.valueOf(roleMatcher.group(1));
			Long id = null;
			Matcher idMatcher = idPattern.matcher(objectJson);
			if (idMatcher.find()) {
				String idValue = idMatcher.group(1);
				if (idValue != null && !idValue.isBlank()) {
					try {
						id = Long.valueOf(idValue);
					} catch (NumberFormatException ignored) {
					}
				}
			}
			tuples.add(new DropRoleTuple(id, role));
		}
		return tuples;
	}

	public void onDimensionSelect(SelectEvent<DimensionConfig> event) {
		DimensionConfig dc = (DimensionConfig) event.getObject();
		if (dc != null && dc.getDimension() != null) {
			dc.getElementSelector().refresh();
			selectedDimension.setId(dc.getDimension().getManagedDimension().getId());
			getDimensionPanel().setPanelExpanded(true);
		}
	}

	protected void dynamicElementDeleted(DynamicElement element) {
		try {
			element.getDimension().getDynamicElements().remove(element);
			if (!element.isLocal()) {
				element.getDimension().getConnection().getDynamicElementCache().remove(element.getDimension().getDynCacheKey());
			}
			DynamicDimension dd = getDynamicDimension(element.getDimension());
			IElement dynTreeElement = dd.getElementByName(element.getTreeName(), ElementType.ELEMENT_DYNAMIC);
			if (dynTreeElement != null) {
				dd.getDynamicForrest().removeSyntheticElement(dynTreeElement);
			}
			if (getSelectedDimensionSelector() != null
					&& Objects.equals(element.getDimension().getName(), getSelectedDimensionSelector().getDimension().getName())) {
				getSelectedDimensionSelector().refreshKeepingSelection();
				getSelectedDimensionSelector().removeElement(element.getTreeName());
				selectedDimension.getDynamicElementList().setDirty();
			}
			updateUIDimensionPanel();
			updateUISettingsPanel();
		} catch (Exception e) {
			log.warn("Dynamic element not removed from the View: " + Errors.describe(e), e);
		}
	}

	protected void managedAttributeDeleted(ManagedAttribute ma) {
		if (ma.getDimension().getSyntheticAttributes().contains(ma)) {
			ma.getDimension().getSyntheticAttributes().remove(ma);
		}
		try {
			DynamicDimension dw = getDynamicDimension(ma.getDimension());
			dw.removeSyntheticAttribute(ma.getName());
			if (getSelectedDimensionSelector() != null
					&& Objects.equals(ma.getDimension().getName(), getSelectedDimensionSelector().getDimension().getName())) {
				refreshSelectorAttributes();
			}
			updateUIDimensionPanel();
			updateUISettingsPanel();
		} catch (ComponentRuntimeException e) {
			log.warn("AbstractViewEditor.managedAttributeDeleted failed: " + Errors.describe(e), e);
		}
	}

	protected void dynamicElementChanged(DynamicElement de, ITreeManager tree, boolean created) {
		try {
			tree.setId(de.getId());
			String oldName = de.getOldTreeName();
			DynamicDimension dimension = getDynamicDimension(de.getDimension());
			// update local dynamic dimension
			// rename old manager
			String newName = de.getTreeName();
			dimension.getDynamicForrest().renameElement(oldName, newName);
			// now we are sure we replace old manager
			boolean createCopy = dimension.getManagedDimension().isMeasuresDimension();
			dimension.getDynamicForrest().addTreeManager(newName, CompletableFuture.completedFuture(tree), false, createCopy);
			// update selection handler
			int index = dimension.getSelectionHandler().getSelectedPathIndex(newName); // we already have renamed
			if (index >= 0) {
				ElementWrapper w = dimension.getSelectionHandler().getSelectedElementObject(index);
				w.setElement(dimension.getDynamicForrest().getElementByName(newName)); // should not be necessary for name only, but you never know...
				dimension.setExpanded(false); // reenable auto expansion in case of expansion property has changed
			}
			IElement element = dimension.getDynamicForrest().getElementByName(newName);
			if (element == null) {
				element = tree.getElementByName(tree.getName());
			}
			boolean selectorShowsIt = isShownInSelector(de.getDimension());
			if (selectorShowsIt) {
				// the dimension editor shows this dimension: its selection, not yet applied to the View, is kept
				getSelectedDimensionSelector().refreshKeepingSelection();
				getSelectedDimensionSelector().replaceElement(oldName, element);
				getSelectedDimensionSelector().setDirty();
				selectedDimension.getDynamicElementList().setDirty();
			}
			if (created) {
				addNewDynamicElement(dimension, element, selectorShowsIt);
			}
			updateUIDimensionPanel();
			updateUISettingsPanel();
			setUnsavedChanges(true);
		} catch (Exception e) {
			log.error("Error applying dynamic element change: " + e.getMessage(), e);
		}
	}

	/**
	 * Views and dashboards are created in the OLAP project and opened by id. Their edit and report pages without one (e.g.
	 * restored after a login that followed a postback, whose URL has no id) go to the list instead of an empty View or
	 * dashboard without a connection.
	 */
	@Override
	protected boolean createsWithoutId() {
		return false;
	}

	private boolean isShownInSelector(ManagedDimension md) {
		return getSelectedDimensionSelector() != null
				&& Objects.equals(md.getName(), getSelectedDimensionSelector().getDimension().getName());
	}

	/**
	 * The one place a newly created dynamic element joins the View. While the dimension editor shows its dimension, the
	 * element goes to the top of the selection being edited there (Sync or Save and close applies it); otherwise straight
	 * into the View's selection.
	 */
	private void addNewDynamicElement(DynamicDimension dimension, IElement element, boolean selectorShowsIt) {
		if (selectorShowsIt) {
			getSelectedDimensionSelector().selectFirst(element);
		} else {
			updateSampleSelection(dimension, element, getViewDetail().getFilters().contains(dimension), true);
		}
	}

	protected void managedAttributeChanged(ManagedAttribute a) {
		try {
			if (getSelectedDimensionSelector() != null && Objects.equals(a.getDimension().getName(), getSelectedDimensionSelector().getDimension().getName())) {
				DynamicDimension w = getSelectedDimensionSelector().getDimension();
				boolean reselectNew = false;
				String origName = a.getOrigName();
				if (w != null) {
					if (origName != null) {
						if (origName.equals(w.getSelectionHandler().getSelectedAttribute())) {
							reselectNew = true;
						}
						w.removeSyntheticAttribute(origName);
					}
					SyntheticAttribute att = new SyntheticAttribute(a.getId(), a.getName(), a.getValueList(), w.getDimension(),
							Boolean.TRUE.equals(a.getMultiColumn()), a.getDelimiter());
					w.addSyntheticAttribute(att);
					if (reselectNew) {
						w.getSelectionHandler().setAttribute(att);
						getViewDetail().resetOlapData();
					}
				}
				refreshSelectorAttributes();
				updateUIDimensionPanel();
				updateUISettingsPanel();
			}
		} catch (Exception e) {
			log.error("Error applying dynamic element change: " + e.getMessage(), e);
		}
	}

	protected ITreeManager provideTree(DynamicElement de) {
		try {
			DynamicElementUI ui = dynamicElementUIInstance.get();
			ui.setId(de.getId());
			ui.initEditor(getDynamicDimension(de.getDimension()));
			return ui.getDynamicTree();
		} catch (Exception e) {
			log.error("Failed to inline calculate tree for dynamic element " + de.getName() + ": " + e.getMessage(), e);
			return null;
		}
	}

	public StoreHelper getStoreHelper() {
		if (storeHelper == null) {
			storeHelper = new StoreHelper();
			if (getView() != null) {
				storeHelper.setLocale(getView().getLocale());
			}
		}
		return storeHelper;
	}

	// -------------------------------------------------------------------------
	// -------------------------------------------------------------------------
	// -------------------------------------------------------------------------
	public SelectOneMenuListSelector<SelectItem> getDefaultLanguageSelector() {
		if (defaultLanguageSelector == null) {
			List<SelectItem> selectionRoot = new ArrayList<>();
			selectionRoot.add(new SelectItem("de-DE", "de-DE"));
			selectionRoot.add(new SelectItem("de-AT", "de-AT"));
			selectionRoot.add(new SelectItem("de-CH", "de-CH"));
			selectionRoot.add(new SelectItem("en-GB", "en-GB"));
			selectionRoot.add(new SelectItem("en-US", "en-US"));
			selectionRoot.add(new SelectItem("fr-FR", "fr-FR"));
			selectionRoot.add(new SelectItem("it-IT", "it-IT"));
			selectionRoot.add(new SelectItem("en", "English"));
			selectionRoot.add(new SelectItem("de", "German"));
			defaultLanguageSelector = new SelectOneMenuListSelector<SelectItem>(new ArrayList<>(), selectionRoot);
		}
		return defaultLanguageSelector;
	}

	// -------------------------------------------------------------------------
	public void setDefaultLanguageSelector(SelectOneMenuListSelector<SelectItem> defaultLanguageSelector) {
		this.defaultLanguageSelector = defaultLanguageSelector;
	}

	// -------------------------------------------------------------------------
	// ViewEditor
	// -------------------------------------------------------------------------
	public SelectOneMenuListSelector<CellFormat> getDefaultFormatSelector() {
		if (defaultFormatSelector == null) {
			List<CellFormat> selectionRoot = ViewFormats.getInstance().getFormats();
			List<CellFormat> selectionList = new ArrayList<>();
			defaultFormatSelector = new SelectOneMenuListSelector<CellFormat>(selectionList, selectionRoot);
		}
		return defaultFormatSelector;
	}

	// -------------------------------------------------------------------------
	public void setDefaultFormatSelector(SelectOneMenuListSelector<CellFormat> defaultFormatSelector) {
		this.defaultFormatSelector = defaultFormatSelector;
	}

}

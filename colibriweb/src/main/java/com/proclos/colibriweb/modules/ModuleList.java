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

package com.proclos.colibriweb.modules;

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.addGlobalInfo;

import com.proclos.etl.core.util.Errors;

import java.io.OutputStream;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jdom2.Element;
import org.primefaces.PrimeFaces;
import org.primefaces.event.FileUploadEvent;
import org.primefaces.event.ReorderEvent;
import org.primefaces.event.SelectEvent;
import org.primefaces.event.ToggleSelectEvent;
import org.primefaces.event.UnselectEvent;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.MatchMode;

import com.proclos.colibriweb.ColibriEvents;
import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.editors.ExcelHelper;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.DisplayDescriptor;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.ITransferable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.olap.UserFavorit;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.system.ColibriAnnotationInfo;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.CurrentProject;
import com.proclos.colibriweb.system.config.FilterCondition;
import com.proclos.colibriweb.system.config.FilterDefinition;
import com.proclos.colibriweb.system.config.FilterGroup;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.OneMenuFilter;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.colibriweb.util.Downloads;
import com.proclos.colibriweb.util.EntityUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.faces.application.Application;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.transaction.Transactional;

public abstract class ModuleList<T extends IBaseEntity> extends ResultController<T> implements IModuleList<T> {

	private static final long serialVersionUID = -3630722579482169843L;

	@Inject
	protected Security security;

	@Inject
	protected UIDisplayManager uiDisplayManager;

	@Inject
	protected CurrentProject globalProject;

	private ModuleConfig config;
	private String sortValue;
	private boolean sortAsc = true;
	private Set<String> sortables;

	private List<T> moduleSelection = new ArrayList<>();

	private List<DisplayDescriptor> displayDescriptors;
	private TableUtil myDisplay;

	private Map<Long, UserFavorit> favorits = null;
	private List<T> favoriteEntities = new ArrayList<>();

	private TransferableContext context;
	private String searchValue;

	private Consumer<T> unselectCallback;
	private Consumer<T> selectCallback;
	private Consumer<T> deleteCallback;
	private Consumer<T> activateCallback;
	private Consumer<T> deactivateCallback;

	protected Security getSecurity() {
		return security;
	}

	public void activate(T instance) {
		if (instance.isNew()) {
			return;
		}
		instance.setActive(true);
		if (activateCallback != null) {
			activateCallback.accept(instance);
		}
	}

	@SuppressWarnings("unchecked")
	public void activateAndPersist(T instance) {
		if (instance.isNew()) {
			return;
		}
		instance = (T) getEntityManager().find(instance.getClass(), instance.getId());
		UndoRecorder.touch(instance);
		activate(instance);
		getEntityManager().persist(instance);
		getEntityManager().flush();
		setDirty();
	}

	public void setDirty() {
		reloadResults();
		moduleSelection.clear();
		searchValue = null;
	}

	@Override
	protected void addSearchPredicate(CriteriaWrapper<T, ?> criteriaWrapper) {
		if (!StringUtils.isEmpty(getSearchValue())) {
			List<Predicate> searchFieldRestrictions = new ArrayList<>();
			Map<String, ColibriAnnotationInfo<UIDisplay>> map = uiDisplayManager.getAnnotations(getEntityClass());
			List<FilterMeta> filters = new ArrayList<>();
			for (String field : map.keySet()) {
				ColibriAnnotationInfo<UIDisplay> info = map.get(field);
				if (info.getAnnotation().searchable()) {
					String searchField = info.getAnnotation().searchField().isEmpty() ? field : info.getAnnotation().searchField();
					if (java.util.Date.class.isAssignableFrom(info.getType()) || java.time.Instant.class.isAssignableFrom(info.getType())
							|| java.time.LocalDate.class.isAssignableFrom(info.getType()) || java.time.LocalDateTime.class.isAssignableFrom(info.getType())) {
						String dateFormat = "YYYYMMDD";
						Expression<String> formatExpression = criteriaWrapper.b().literal(dateFormat);
						Expression<String> dateStringFunction = criteriaWrapper.b().function("to_char", String.class,
								criteriaWrapper.getRoot().get(searchField), formatExpression);
						Predicate p = criteriaWrapper.b().like(dateStringFunction, getSearchValue() + "%");
						searchFieldRestrictions.add(p);
						continue;
					}
					FilterMeta fm = FilterMeta.builder().field(searchField).filterValue(getSearchValue()).matchMode(MatchMode.CONTAINS).build();
					filters.add(fm);
				}
			}
			if (!filters.isEmpty()) {
				this.applyFiltersFromFilterMeta(getEntityClass(), filters, criteriaWrapper.b(), null, criteriaWrapper.getRoot(), searchFieldRestrictions);
				Predicate disjunction = criteriaWrapper.b().or(searchFieldRestrictions.toArray(new Predicate[searchFieldRestrictions.size()]));
				criteriaWrapper.addPredicate(disjunction);
			}
		}
	}

	@Override
	protected void applyDefaultOrder(CriteriaWrapper<T, ?> criteriaWrapper) {
		if (!criteriaWrapper.hasOrders()) { // not yet set otherwise
			if (getSortValue() != null) {
				if (getSortAsc()) {
					criteriaWrapper.addOrder(criteriaWrapper.b().asc(criteriaWrapper.getRoot().get(getSortValue())));
				} else {
					criteriaWrapper.addOrder(criteriaWrapper.b().desc(criteriaWrapper.getRoot().get(getSortValue())));
				}
			} else if (!getConfig().getSorterValues().isEmpty()) {
				SelectItem s = getConfig().getSorterValues().get(0);
				boolean asc = "asc".equalsIgnoreCase(s.getDescription());
				if (asc) {
					criteriaWrapper.addOrder(criteriaWrapper.b().asc(criteriaWrapper.getRoot().get(s.getValue().toString())));
				} else {
					criteriaWrapper.addOrder(criteriaWrapper.b().desc(criteriaWrapper.getRoot().get(s.getValue().toString())));
				}
			}
		}
	}

	@Override
	protected String applyCustomRestrictions() {
		StringBuilder whereQuery = new StringBuilder();

		for (FilterGroup<?> filterGroup : getAvailableFilterGroups()) {
			List<FilterDefinition> filters = filterGroup.getEffectiveFilters();
			for (FilterDefinition filterDefinition : filters) {
				FilterCondition condition = filterDefinition.getCondition();
				if (condition != null && !condition.getDefinition().isEmpty()) {
					whereQuery.append(" and (");
					whereQuery.append(condition.resolve(this::resolveExpressions));
					whereQuery.append(")");
				}
			}
		}

		if (whereQuery.length() > 0) {
			whereQuery.delete(0, 5);
			whereQuery.insert(0, " where ");
		}

		return whereQuery.toString();
	}

	@Override
	public void clearAll() {
		setDirty();
		sortables = null;
		handleEvent(ColibriEvents.CLEAR);
		clearFavorits();
	}

	public void close() {
		redirect(getConfig().getPath() + "/list.xhtml");
	}

	public void deactivate(T instance) {
		if (instance.isNew()) {
			return;
		}
		instance.setActive(false);
		if (deactivateCallback != null) {
			deactivateCallback.accept(instance);
		}

	}

	@Transactional
	public void deactivateAndPersist(T instance) {
		if (instance.isNew()) {
			return;
		}
		if (!getEntityManager().contains(instance)) {
			instance = getEntityManager().find(getEntityClass(), instance.getId());
		}
		UndoRecorder.touch(instance);
		deactivate(instance);
		setDirty();
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (obj == null) {
			return false;
		}
		if (!(obj instanceof ModuleList<?>)) {
			return false;
		}
		ModuleList<?> other = (ModuleList<?>) obj;
		if (getName() == null) {
			if (other.getName() != null) {
				return false;
			}
		} else if (!getName().equals(other.getName())) {
			return false;
		}
		return true;
	}

	protected boolean equalsEntity(BaseEntity e1, BaseEntity e2) {
		return EntityUtil.equalsEntity(e1, e2);
	}

	public List<FilterGroup<?>> getAvailableFilterGroups() {
		return getConfig().getFilters();
	}

	@Override
	public ModuleConfig getConfig() {
		return config;
	}

	@Override
	public String getLabel() {
		return getConfig().getLabel();
	}

	@Override
	public String getName() {
		try {
			if (getConfig() != null) {
				return getConfig().getName();
			}
			String name = getClass().getAnnotation(Named.class).value();
			name = name.substring(0, name.lastIndexOf("Module"));
			return name;
		} catch (Exception e) {
			log.error("Could not get component name", e);
			return null;
		}
	}

	public boolean getSortAsc() {
		return sortAsc;
	}

	public String getSortValue() {
		return sortValue;
	}

	public void setSortValue(String sortValue) {
		this.sortValue = sortValue;
	}

	protected void handleEvent(String event) {
		// let the module manager handle the event
		// ModuleManager.instance().handleEvent(event, this);
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((getName() == null) ? 0 : getName().hashCode());
		return result;
	}

	protected void initDisplayDescriptors() {
		displayDescriptors.clear();
		Map<Integer, DisplayDescriptor> map = new TreeMap<>();
		for (ColibriAnnotationInfo<UIDisplay> info : uiDisplayManager.getAnnotations(getEntityClass()).values()) {
			DisplayDescriptor d = new DisplayDescriptor(info, getName());
			map.put(d.getPos(), d);
		}
		displayDescriptors.addAll(map.values());
	}

	@Override
	public void initialize(ModuleConfig config) {
		security.checkNavigation(config.getScope().getName(), Security.VIEW);
		this.config = config;
		this.config.applyDynamicConditions(getEntityManager(), getEntityClass());
		// --- setup ModuleList Display-Descriptors ---------------------
		displayDescriptors = new ArrayList<DisplayDescriptor>();
		initDisplayDescriptors();
		myDisplay = new TableUtil(displayDescriptors);
		calculateSortables();
	}

	public List<DisplayDescriptor> getDisplayDescriptors() {
		return displayDescriptors;
	}

	public boolean isAuthorized(T object) {
		if (object instanceof IAccessControlled) {
			return AccessUtil.hasAccess(getCurrentUser(), (IAccessControlled) object, getConfig().getScope());
		}
		return true;
	}

	protected boolean isRefreshAfterPersist() {
		return false;
	}

	@Override
	protected void initializeResults(List<T> results, int initLevel) {
		super.initializeResults(results, initLevel);
		if (initLevel >= 0) {
			for (T result : results) {
				for (DisplayDescriptor d : myDisplay.getDescriptors()) {
					d.eval(result);
				}
			}
		}
	}

	@Override
	protected String translateSortField(String field) {
		if (myDisplay != null) {
			for (DisplayDescriptor d : myDisplay.getDescriptors()) {
				if (d.getName().equals(field)) {
					return d.getSort();
				}
			}
		}
		return field;
	}

	protected String resolveExpressions(String value) {
		FacesContext ctx = FacesContext.getCurrentInstance();
		Application app = ctx.getApplication();
		Object resolvedValue = app.evaluateExpressionGet(ctx, value, Object.class);
		if (resolvedValue != null) {
			return resolvedValue.toString();
		}
		return null;
	}

	private void calculateSortables() {
		sortables = new LinkedHashSet<>();
		for (SelectItem s : getConfig().getSorterValues()) {
			sortables.add(s.getValue().toString());
		}
	}

	/**
	 * The share (0-100) of a {@code @UIDisplay(type = "bar")} column's value, drawn as an inline bar in front of it
	 * (tableItem.xhtml). Lists with such a column override it; the default draws an empty bar.
	 */
	public int barPercent(String column, T item) {
		return 0;
	}

	public boolean isSortable(String val) {
		if (sortables == null) {
			calculateSortables();
		}
		return sortables.contains(val);
	}

	public <S> S unproxy(S proxied) {
		return HibernateUtil.unproxy(proxied);
	}

	public boolean allowDelete(T instance) {
		return !instance.isNew() && getSecurity().hasPermission(instance, Security.ADMIN);
	}

	public boolean allowDeactivate(T instance) {
		return getSecurity().hasPermission(instance, Security.MANAGE);
	}

	public boolean allowActivate(T instance) {
		return getSecurity().hasPermission(instance, Security.MANAGE);
	}

	public boolean allowDeactivate() {
		for (T item : moduleSelection) {
			if (allowDeactivate(item) && Boolean.TRUE.equals(item.getActive())) {
				return true;
			}
		}
		return false;
	}

	public boolean allowActivate() {
		for (T item : moduleSelection) {
			if (allowActivate(item) && !Boolean.TRUE.equals(item.getActive())) {
				return true;
			}
		}
		return false;
	}

	public boolean allowDelete() {
		for (T item : moduleSelection) {
			if (allowDelete(item) && !Boolean.TRUE.equals(item.getActive())) {
				return true;
			}
		}
		return false;
	}

	// -----------------------------------------------------------
	// Module Selection for List-Operations
	// -----------------------------------------------------------
	public List<T> getModuleSelection() {
		return moduleSelection;
	}

	public void setModuleSelection(List<T> moduleSelection) {
		this.moduleSelection = moduleSelection;
	}

	public List<Long> getSelectedIds() {
		if (getModuleSelection() == null || getModuleSelection().isEmpty()) {
			return Arrays.asList(-1l);
		}
		return getModuleSelection().stream().map(s -> s.getId()).collect(Collectors.toList());
	}

	public String getSelectedIdsFilter() {
		return "(" + getSelectedIds().stream().map(id -> id.toString()).collect(Collectors.joining(",")) + ")";
	}

	@Override
	protected boolean isKnownRow(Long id) {
		return moduleSelection != null && moduleSelection.stream().anyMatch(s -> id.equals(s.getId()));
	}

	public Boolean isInModuleSelection(T item) {
		return moduleSelection.contains(item);
	}

	protected String getExportSelectionName() {
		return getEntityClass().getSimpleName().toLowerCase() + "_selection";
	}

	@Transactional
	public void moduleSelectionCommand(String cmd) {

		List<T> processedItems = new ArrayList<>();

		switch (cmd) {
			case "activate":
				for (T item : new ArrayList<>(moduleSelection)) {
					if (!item.getActive() && allowActivate(item)) {
						item.setActive(true);
						activateAndPersist(item);
						processedItems.add(item);
					}
				}
				break;
			case "deactivate":
				for (T item : new ArrayList<>(moduleSelection)) {
					if (item.getActive() && allowDeactivate(item)) {
						item.setActive(false);
						deactivateAndPersist(item);
						processedItems.add(item);
					}
				}
				break;
			case "delete":
				for (T item : new ArrayList<>(moduleSelection)) {
					if (!item.getActive() && allowDelete(item)) {
						delete(item.getId());
						processedItems.add(item);
					}
				}
				for (T item : processedItems) {
					moduleSelection.remove(item);
				}
				getEntityManager().flush();
				setDirty();
				break;

			case "export": {
				if (isExportable()) {
					try {
						String elementName = getExportSelectionName();
						Element element = new Element(elementName);
						prepareExportSelection(element);
						String name = null; // use default name
						if (moduleSelection.size() == 1) {// on single selection use entity name
							name = ((ITransferableEntity) moduleSelection.get(0)).getName();
						}
						exportTransferable(element, name);
					} catch (ExportException e) {
						log.warn("ModuleList.moduleSelectionCommand failed: " + Errors.describe(e), e);
					}
				}
				break;
			}
			case "clear": {
				getModuleSelection().clear();
				break;
			}
			case "excel": {
				getSelectionAsXLSX();
				break;
			}
			case "special": {
				specialSelectionCommand();
				break;
			}
		}
	}

	protected void specialSelectionCommand() {
		// to be implemented by subclasses if needed
	}

	protected Tuple<List<DataRow>, List<HeaderColumn>> moduleSelectionToDataRows() {
		LinkedHashMap<String, HeaderColumn> header = new LinkedHashMap<>();
		int i = 0;
		for (DisplayDescriptor d : getDisplayDescriptors()) {
			if (d.isVisible()) {
				HeaderColumn c = new HeaderColumn();
				c.setId(i++);
				c.setName(d.getDisplayName());
				c.setType(d.isNumeric() ? Number.class : String.class);
				header.put(c.getName(), c);
			}
		}
		List<DataRow> rows = new ArrayList<>();
		for (T entity : moduleSelection) {
			DataRow data = new DataRow();
			data.setHeader(header);
			List<String> row = new ArrayList<>();
			for (DisplayDescriptor d : getDisplayDescriptors()) {
				if (d.isVisible()) {
					Object value = d.eval(entity);
					row.add(value != null ? value.toString() : "");
				}
			}
			data.setData(row.toArray(new String[row.size()]));
			rows.add(data);
		}
		return new Tuple<>(rows, new ArrayList<>(header.values()));
	}

	public void getSelectionAsXLSX() {
		getSecurity().checkRestriction(Security.VIEW);
		try {
			XSSFWorkbook wb = new XSSFWorkbook();
			ExcelHelper excelHelper = new ExcelHelper(wb);
			Tuple<List<DataRow>, List<HeaderColumn>> data = moduleSelectionToDataRows();
			excelHelper.exportPreviewData(getLabel(), data.getFirst(), data.getSecond());
			String resultFileName = getName() + ".xlsx";
			FacesContext context = FacesContext.getCurrentInstance();
			ExternalContext externalContext = context.getExternalContext();
			externalContext.responseReset();
			externalContext.setResponseContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
			externalContext.setResponseHeader("Expires", "0");
			externalContext.setResponseHeader("Cache-Control", "must-revalidate, post-check=0, pre-check=0");
			externalContext.setResponseHeader("Pragma", "public");
			externalContext.setResponseHeader("Content-disposition", Downloads.attachment(resultFileName));
			OutputStream out = externalContext.getResponseOutputStream();
			wb.write(out);
			out.flush();
			out.close();
			context.responseComplete();
		} catch (Exception e) {
			log.error(Errors.describe(e), Errors.internal(e));
			PrimeFaces.current().ajax().update("messages");
		}
	}

	public boolean isExportable() {
		return ITransferableEntity.class.isAssignableFrom(getEntityClass()) && getSecurity().hasManagePermission() && !moduleSelection.isEmpty();
	}

	public boolean isImportable() {
		return ITransferableEntity.class.isAssignableFrom(getEntityClass()) && context != null && getSecurity().hasManagePermission();
	}

	protected void prepareExportSelection(Element selection) throws ExportException {
		for (T item : moduleSelection) {
			if (item instanceof ITransferable) {
				ITransferable itf = (ITransferable) item;
				selection.addContent(itf.toXml());
			}
		}
	}

	// -------------------------------------------------------------------------
	// protected void exportElementZipped(Element element)
	// -------------------------------------------------------------------------
	// Routine to create a zipFile with compressed xml
	// used for import/export
	// -------------------------------------------------------------------------
	protected void exportTransferable(Element element, String name) throws ExportException {
		getSecurity().checkRestriction(Security.MANAGE);
		try {
			if (name == null) {
				name = element.getName();
				if (element.getAttribute("name") != null) {
					name = element.getAttributeValue("name");
				}
			}
			name = name.replace(" ", "");
			FacesContext context = FacesContext.getCurrentInstance();
			ExternalContext externalContext = context.getExternalContext();
			externalContext.responseReset();
			externalContext.setResponseContentType("application/gzip"); // gzip-compressed XML, not a zip archive
			externalContext.setResponseHeader("Expires", "0");
			externalContext.setResponseHeader("Cache-Control", "must-revalidate, post-check=0, pre-check=0");
			externalContext.setResponseHeader("Pragma", "public");
			externalContext.setResponseHeader("Content-disposition", Downloads.attachment(name + ".xml.gz"));
			String elementXML = XMLUtil.jdomToString(element);
			byte[] bytes = XMLUtil.compressBinary(elementXML);
			OutputStream out = externalContext.getResponseOutputStream();
			out.write(bytes);
			out.flush();
			out.close();
			context.responseComplete();
		} catch (Exception e) {
			throw new ExportException(e.getMessage());
		}
	}
	// -------------------------------------------------------------------------

	@Transactional
	public void importTransferable(FileUploadEvent event) {
		getSecurity().checkRestriction(Security.MANAGE);
		if (isImportable()) {
			byte[] data = event.getFile().getContent();
			try {
				String selectionName = getExportSelectionName();
				Element element = XMLUtil.stringTojdom(XMLUtil.decompressUpload(data));
				List<String> names = new ArrayList<>();
				if (selectionName.equals(element.getName())) {
					log.info("importing " + element.getChildren().size() + " Elements");
					names = importAllElements(element);
				} else if (getEntityClass().getSimpleName().toLowerCase().equals(element.getName())) {
					importSingleElement(element);
					names.add(element.getAttributeValue("name"));
				} else {
					log.info("zip file not matching");
					addGlobalError(MessageFormat.format(Messages.message("import.wrongFile"), event.getFile().getFileName()));
					return;
				}
				reportImported(names);
			} catch (Exception e) {
				log.warn("ModuleList.importTransferable failed: " + Errors.describe(e), e);
				addGlobalError(MessageFormat.format(Messages.message("import.failed"), rootMessage(e)));
			}
		}
	}

	/** the short confirmation of a successful import: the names, the first few of a longer list */
	public static void reportImported(List<String> names) {
		if (names.size() == 1) {
			addGlobalInfo(MessageFormat.format(Messages.message("import.done.one"), names.get(0)));
		} else {
			String shown = String.join(", ", names.subList(0, Math.min(names.size(), 5))) + (names.size() > 5 ? ", …" : "");
			addGlobalInfo(MessageFormat.format(Messages.message("import.done.many"), names.size(), shown));
		}
	}

	private static String rootMessage(Throwable e) {
		while (e.getCause() != null && e.getCause() != e) {
			e = e.getCause();
		}
		return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
	}

	/** imports each child of an exported selection; returns their names */
	protected List<String> importAllElements(Element element) throws ImportException {
		List<String> names = new ArrayList<>();
		for (Element child : element.getChildren()) {
			log.info("importing " + child.getName() + ": " + child.getAttributeValue("name"));
			importSingleElement(child);
			names.add(child.getAttributeValue("name"));
		}
		return names;
	}

	/** Whether an import into this list updates the stored entity of the same name; if not, it creates another. */
	protected boolean updatedByImport(T stored) {
		return true;
	}

	protected ITransferableEntity importSingleElement(Element element, Consumer<T> entityInitializer) throws ImportException {
		if (isImportable()) {
			EntityManager manager = getEntityManager();
			ITransferableEntity entity = null;
			try {
				TransferableContext context = getContext();
				String name = element.getAttributeValue("name");
				List<T> components = new ArrayList<>();
				if (context.getDimension() != null) {
					components = manager
							.createQuery("from " + getEntityClass().getSimpleName() + " where dimension.id = :dimensionId and name=:name", getEntityClass())
							.setParameter("dimensionId", context.getDimension().getId()).setParameter("name", name).getResultList();
				} else if (context.getConnection() != null) {
					components = manager
							.createQuery("from " + getEntityClass().getSimpleName() + " where connection.id = :connectionId and name=:name", getEntityClass())
							.setParameter("connectionId", context.getConnection().getId()).setParameter("name", name).getResultList();
				} else if (context.getProject() != null) {
					components = manager
							.createQuery("from " + getEntityClass().getSimpleName() + " where project.id = :projectId and name=:name", getEntityClass())
							.setParameter("projectId", context.getProject().getId()).setParameter("name", name).getResultList();
				} else {
					components = manager.createQuery("from " + getEntityClass().getSimpleName() + " where name=:name", getEntityClass())
							.setParameter("name", name).getResultList();
				}
				components = components.stream().filter(this::updatedByImport).toList();
				if (!components.isEmpty()) {
					entity = (ITransferableEntity) components.get(0);
					UndoRecorder.touch(entity);
				} else {
					entity = (ITransferableEntity) getEntityClass().getDeclaredConstructor().newInstance();
					entity.setName(name);
					manager.persist(entity);
				}
				entity.applyImportContext(context);
				if (entityInitializer != null) {
					entityInitializer.accept((T) entity);
				}
				if (components.isEmpty()) {
					// not in the database before the flush, so recorded as new; a View's own element, which knows its View
					// since the line above, as a change of that View
					UndoRecorder.touch(entity);
				}
				entity.fromXml(element, manager);
				manager.flush();
				if (activateCallback != null) {
					activateCallback.accept((T) entity);
				}
				clearAll();
				return entity;
			} catch (Exception e) {
				throw new ImportException(e);
			}
		}
		return null;
	}

	protected ITransferableEntity importSingleElement(Element element) throws ImportException {
		return importSingleElement(element, null);
	}

	protected abstract void preRemove(T instance, EntityManager enityManager);

	@Override
	@Transactional
	public Boolean delete(Long id) {
		getEntityManager().clear();
		T instance = getEntityManager().find(getEntityClass(), id);
		if (instance == null) { // deleted by someone else meanwhile
			return false;
		}
		getSecurity().checkRestriction(instance, Security.ADMIN);
		UndoRecorder.touch(instance);
		preRemove(instance, getEntityManager());
		Boolean deleted = super.delete(id);
		if (Boolean.TRUE.equals(deleted) && deleteCallback != null) { // not for a refused or failed delete: it closes the editor
			deleteCallback.accept(instance);
		}
		return deleted;
	}

	public TableUtil getMyDisplay() {
		return myDisplay;
	}

	public void setMyDisplay(TableUtil myDisplay) {
		this.myDisplay = myDisplay;
	}

	public Boolean isFilter(String group, String value) {
		for (FilterGroup<?> fg : getAvailableFilterGroups()) {
			if (fg.getName().equals(group)) {
				if (fg instanceof OneMenuFilter) {
					@SuppressWarnings("unchecked")
					OneMenuFilter<T> omf = (OneMenuFilter<T>) fg;
					if (omf.getValue().equals(value)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	// --- Favorit-Routines ----------------------------------------------------
	public void clearFavorits() {
		favorits = null;
		favoriteEntities.clear();
	}

	@Transactional
	public void addToFavorits(Long id) {
		if (id != null && !getFavorits().containsKey(id)) {
			ColibriUser user = getCurrentUser();
			UserFavorit uf = new UserFavorit(user, id);
			uf.setClazz(getEntityClass().getSimpleName());
			getEntityManager().persist(uf);
			getEntityManager().flush();
			addFavorit(uf);
		}
	}

	@Transactional
	public void removeFromFavorits(Long id) {
		if (getFavorits().containsKey(id)) {
			favoriteEntities.remove(find(id));
			UserFavorit uf = getFavorits().remove(id);
			if (uf != null && uf.getId() != null) {
				getEntityManager().createQuery("delete from UserFavorit f where f.id = :id").setParameter("id", uf.getId()).executeUpdate();
			}
			getEntityManager().flush();
		}
	}

	public Boolean isFavorit(Long id) {
		return getFavorits().containsKey(id);
	}

	public T find(Long id) {
		T p = getEntityManager().find(getEntityClass(), id);
		if (isAuthorized(p)) {
			return p;
		} else {
			return null;
		}
	}

	protected T filterFavorite(T entity) {
		return entity;
	}

	protected void addFavorit(UserFavorit uf) {
		T entity = filterFavorite(find(uf.getFavId()));
		boolean hasAccess = true;
		if (entity instanceof IAccessControlled) {
			hasAccess = AccessUtil.hasAccess(getCurrentUser(), (IAccessControlled) entity, getConfig().getScope());
		}
		if (entity != null && Boolean.TRUE.equals(entity.getActive()) && hasAccess) {
			favorits.put(uf.getFavId(), uf);
			entity.initialize(2);
			favoriteEntities.add(entity);
		}
	}

	@Transactional
	public synchronized Map<Long, UserFavorit> getFavorits() {
		if (favorits == null) {
			favorits = new HashMap<Long, UserFavorit>();
			ColibriUser user = getCurrentUser();

			// --- loop over favorits -------------------------
			boolean flush = false;
			List<UserFavorit> ufs = getEntityManager().createQuery("from UserFavorit f where f.user.id = :id and f.clazz = :clazz", UserFavorit.class)
					.setParameter("id", user.getId()).setParameter("clazz", getEntityClass().getSimpleName()).getResultList();
			for (UserFavorit uf : ufs) {

				// --- check, if Favorit-Object does exsist ---
				Object obj = find(uf.getFavId());

				// --- check if access is denied -----------------

				if (obj == null) {
					// --- if not, remove UserFavorit Object from Database -----
					if (uf != null && uf.getId() != null) {
						getEntityManager().createQuery("delete from UserFavorit f where f.id = :id").setParameter("id", uf.getId()).executeUpdate();
					}
					flush = true;
				} else {
					// --- add favorit-Object to the specific List ---
					addFavorit(uf);
				}
			}
			// --- database-refresh if necessary ---
			if (flush) {
				getEntityManager().flush();
			}

		}
		return favorits;
	}

	public void setFavorits(Map<Long, UserFavorit> favorits) {
		this.favorits = favorits;
	}

	public List<T> getFavoriteResults() {
		getFavorits(); // ensure we are initialized
		return favoriteEntities;
	}

	public TransferableContext getContext() {
		return context;
	}

	public void setContext(TransferableContext importContext) {
		this.context = importContext;
	}

	public Consumer<T> getDeleteCallback() {
		return deleteCallback;
	}

	public void setDeleteCallback(Consumer<T> deleteCallback) {
		this.deleteCallback = deleteCallback;
	}

	public String getSearchValue() {
		return searchValue;
	}

	public void setSearchValue(String searchValue) {
		this.searchValue = searchValue;
	}

	public void toggleSelect(ToggleSelectEvent event) {
		log.info("toggleSelect: " + event.getSource() + " - " + event.isSelected());
	}

	public void onRowSelect(SelectEvent<T> event) {
		if (selectCallback != null) {
			selectCallback.accept(event.getObject());
		}
	}

	public void onRowUnselect(UnselectEvent<T> event) {
		if (unselectCallback != null) {
			unselectCallback.accept(event.getObject());
		}
	}

	public Consumer<T> getUnselectCallback() {
		return unselectCallback;
	}

	public void setUnselectCallback(Consumer<T> unselectCallback) {
		this.unselectCallback = unselectCallback;
	}

	public Consumer<T> getSelectCallback() {
		return selectCallback;
	}

	public void setSelectCallback(Consumer<T> selectCallback) {
		this.selectCallback = selectCallback;
	}

	public boolean hasFavoriteFeature() {
		return false;
	}

	public void toggleColumnByName(String colName) {
		displayDescriptors.stream()
				.filter(d -> d.getName().equals(colName))
				.findFirst()
				.ifPresent(d -> d.setVisible(!d.isVisible()));
		myDisplay = new TableUtil(displayDescriptors);
	}

	public void onRowReorder(ReorderEvent event) {
		// to be overridden by subclasses
	}

	public Consumer<T> getActivateCallback() {
		return activateCallback;
	}

	public void setActivateCallback(Consumer<T> activateCallback) {
		this.activateCallback = activateCallback;
	}

	public Consumer<T> getDeactivateCallback() {
		return deactivateCallback;
	}

	public void setDeactivateCallback(Consumer<T> deactivateCallback) {
		this.deactivateCallback = deactivateCallback;
	}
}
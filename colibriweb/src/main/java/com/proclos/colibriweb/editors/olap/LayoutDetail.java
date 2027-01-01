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

import static org.omnifaces.util.Messages.createError;
import static org.omnifaces.util.Messages.createInfo;

import com.proclos.etl.core.util.Errors;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.primefaces.PrimeFaces;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;

import com.proclos.colibriweb.editors.ExcelHelper;
import com.proclos.colibriweb.editors.etl.IUIEntityEditor;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.colibriweb.entity.olap.Layout;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.RowSumMode;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.DynamicForrest;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.EmptyDimensionException;
import com.proclos.colibriweb.olap.ElementSelectionHandler;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.LayoutOpenings;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.SectionExpansion;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.olap.OlapDataUtil;
import com.proclos.colibriweb.olap.OlapUtil;
import com.proclos.colibriweb.olap.PortalCubeGuard;
import com.proclos.colibriweb.olap.PaloLibUtil;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ReadControl;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import jakarta.faces.context.FacesContext;

public abstract class LayoutDetail<T extends Layout> implements IUIEntityEditor<T> {

	private List<DynamicDimension> filters = new ArrayList<>();
	private List<DynamicDimension> columns = new ArrayList<>();
	private List<DynamicDimension> rows = new ArrayList<>();
	private List<DynamicDimension> unused = new ArrayList<>();
	private T view;
	private String autoCalendarValue;

	private String olapDatabaseName;

	private Project currentProject;

	private ICube selectedCube;

	List<String> availableRowAttributes;
	private String selectedRowAttribute;

	List<String> availableColAttributes;
	private String selectedColAttribute;

	private boolean autoCalc = true;

	private IOLAPConnection olapConnection = null;

	private String selectedPanel = null;

	private ColibriUser user;
	/**
	 * The portal group this detail is calculated for, fixed when it is made (security audit F4): its dimensions are built and
	 * its reads run on worker threads and in later requests, and a session may have tabs on different groups.
	 */
	private IPortalRole portalRole;
	private boolean empty = false;
	private Map<String, Boolean> sortMap = new LinkedHashMap<>();
	private Map<Integer, Integer> columnWidthOverridesById = new HashMap<>();

	// --------------------------------------------------
	private List<String> downloads = new ArrayList<>();
	private DynamicElementCache dynCache = null;
	private boolean allowFilePopups = true;

	private List<HeaderColumn> dataHeader = new ArrayList<HeaderColumn>();
	private List<OlapDataRow> data = null;
	private OlapUtil util;
	private Runnable calcCallback = null;
	/** The HTTP session the reads are registered for (OlapReadRegistry), taken on the request thread. */
	private String readSessionId = OlapReadRegistry.currentSessionId();
	/** The browser tab the reads belong to, taken on the request thread: a newer read of the same view cancels only the same tab's. */
	private String readWindowId = OlapReadRegistry.currentWindowId();
	/** The control of the read this detail is a part of (a dashboard computed through an API); null: each read has its own. */
	private ReadControl readControl;
	/** Why the last read was stopped (time limit, cancel), shown in place of the data; null when it wasn't. */
	private String readStoppedMessage;
	/** The last calculation stopped its layout at {@link #getRowLimit()} and left rows out. */
	private boolean rowsLimited;
	/** The next calculation lays out every row: a sort, a search or an export needs them all. */
	private boolean allRows;

	protected static final Logger log = LogManager.getLogger(LayoutDetail.class);

	protected LayoutDetail() {
	}

	/** @param portalRole the portal group this detail is calculated for, null for none (KJUB access rules only) */
	public LayoutDetail(T v, ColibriUser user, IPortalRole portalRole, DynamicElementCache dynCache, ViewLoadResult existingDimensions)
			throws RuntimeException {
		this.user = user;
		this.portalRole = portalRole;
		this.dynCache = dynCache;
		log.info("Starting to load view " + v.getName());
		setView(v);
		if (getView().getConnection() != null) {
			try {
				this.olapConnection = getView().getConnection().getEtlOlapConnection();
			} catch (Exception e) {
				throw new RuntimeException("Connection disfunctional: " + e.getMessage(), e);
			}
		} else {
			throw new RuntimeException("Connection not set.");
		}
		init(v, existingDimensions);
	}

	protected Long getBaseViewId(T view) {
		return view.getId();
	}

	protected void init(T v, ViewLoadResult existingDimensions) {
		try {
			String xml = v.getComponentXML();
			ViewLoadResult result = existingDimensions;
			if (v.getType() != null) { // determine existing cube
				IDatabase database = getDatabase();
				selectedCube = database.getCubeByName(v.getType()); // fix 400 (no need to change cube layout on first load
			}
			if (result == null && xml != null) {// load fresh if possible
				if (selectedCube != null) {
					ViewLoader loader = new ViewLoader(v.getConnection(), selectedCube.getDimensions(), user, portalRole, getBaseViewId(v), true);
					Element ele = XMLUtil.stringTojdom(xml);
					result = loader.load(ele, dynCache);
				} else {
					throw new Exception("Cube not found");
				}
			}
			processDimensions(result);
			connectionSelectionChanged();
			log.info("Loading view finished: " + view.getName());
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	// --- Abgleich mit ViewLoader -------------------------
	private void processDimensions(ViewLoadResult result) throws ComponentRuntimeException {
		sectionOuter.clear(); // a stored layout's sections belong to its own arrangement
		if (result != null) {
			filters.clear();
			unused.clear();
			columns.clear();
			rows.clear();
			for (DynamicDimension dw : result.filterDimensions) {
				addToFilters(dw);
			}
			for (DynamicDimension dw : result.passiveDimensions) {
				addToUnused(dw);
			}
			for (DynamicDimension dw : result.columnDimensions) {
				getColumns().add(dw);
				selectedColAttribute = dw.getSelectionHandler().getAttributeName();
			}
			for (DynamicDimension dw : result.rowDimensions) {
				getRows().add(dw);
				selectedRowAttribute = dw.getSelectionHandler().getAttributeName();
			}
			if (result.sortColumn != null) {
				sortMap.put(result.sortColumn.toString(), Boolean.TRUE.equals(result.reverseOrder)); // convert to grid numbers for UI
			}
		} else {
			createInitialLayout();
		}
	}

	public List<DynamicDimension> getDynamicDimensions() {
		List<DynamicDimension> allWrappers = new ArrayList<>();
		allWrappers.addAll(rows);
		allWrappers.addAll(columns);
		allWrappers.addAll(filters);
		allWrappers.addAll(unused);
		return allWrappers;
	}

	public Optional<DynamicDimension> getDynamicDimensionByName(String name) {
		return getDynamicDimensions().stream().filter(d -> d.getName().equals(name)).findFirst();
	}

	public void addErrorMessage(String message) {
		if (FacesContext.getCurrentInstance() != null) {
			FacesContext.getCurrentInstance().addMessage(null, createError(message));
		} else {
			log.error(message);
		}
	}

	public void addInfoMessage(String message) {
		if (FacesContext.getCurrentInstance() != null) {
			FacesContext.getCurrentInstance().addMessage(null, createInfo(message));
		} else {
			log.info(message);
		}
	}

	public List<String> getDownloads() {
		return downloads;
	}

	public void setDownloads(List<String> downloads) {
		this.downloads = downloads;
	}

	protected ColibriUser getCurrentUser() {
		return user;
	}

	private boolean isCompatibleCubeChange(ICube cube) {
		Set<String> newDimensionNames = new HashSet<>();
		Set<String> oldDimensionNames = new HashSet<>();
		for (IDimension d : cube.getDimensions()) {
			newDimensionNames.add(d.getName());
		}
		List<DynamicDimension> all = new ArrayList<DynamicDimension>();
		all.addAll(rows);
		all.addAll(columns);
		all.addAll(filters);
		all.addAll(unused);
		for (DynamicDimension d : all) {
			oldDimensionNames.add(d.getDimension().getName());
		}
		return newDimensionNames.containsAll(oldDimensionNames);
	}

	private List<DynamicDimension> replaceWrapper(ICube cube, List<DynamicDimension> wrappers, boolean foreground) throws ComponentRuntimeException {
		List<DynamicDimension> result = new ArrayList<>();
		for (DynamicDimension w : wrappers) {
			long wrapperTimestamp = System.currentTimeMillis();
			IDimension d = cube.getDimensionByName(w.getDimension().getName());
			DynamicDimension wrapper = createDimensionWrapper(d, foreground);
			if (w.getSelectionHandler().getAttributeName() != null) {
				try {
					wrapper.getSelectionHandler().setAttribute(d.getAttributeByName(w.getSelectionHandler().getAttributeName()));
				} catch (Exception e) {
					// the attribute is not in the new cube: none
				} // ignore silently
			}
			log.info("Replaced wrapper for dimension " + w.getName() + " in " + (System.currentTimeMillis() - wrapperTimestamp));
			result.add(wrapper);
		}
		return result;
	}

	public String getOlapDatabaseName() {
		return olapDatabaseName;
	}

	public IConnection getOlapConnection() throws ConfigurationException, ComponentRuntimeException {
		return olapConnection.open();
	}

	private IDatabase getDatabase() throws Exception {
		IDatabase database = getOlapConnection().getDatabaseByName(olapConnection.getDatabase());
		if (database != null) {
			return database;
		} else {
			throw new ConfigurationException("Database " + olapConnection.getDatabase() + " not found using connection " + view.getConnection().getName());
		}
	}

	public String getHostname() {
		try {
			if (olapConnection != null) {
				return getOlapConnection().getConnectionConfiguration().getHost();
			}
		} catch (Exception e) {
			// no OLAP connection: no host
		}
		return "not set";
	}

	public Project getCurrentProject() {
		return currentProject;
	}

	public void connectionSelectionChanged() {
		if (view != null) {
			try {
				if (view.getConnection() != null) {
					this.olapConnection = view.getConnection().getEtlOlapConnection();
					// build new restriction lookup
					IDatabase database = getDatabase();
					olapDatabaseName = database.getName();
					List<ICube> allCubes = Arrays.asList(database.getCubes());
					Set<ICube.CubeType> allowedTypes = new HashSet<>();
					// TODO make this configurable
					allowedTypes.add(ICube.CubeType.CUBE_NORMAL);
					List<ICube> availableCubes = new ArrayList<ICube>();
					for (ICube c : allCubes) {
						if (allowedTypes.contains(c.getType())) {
							availableCubes.add(c);
						}
					}
					/*
					 * if (getInstance().getType() == null && availableCubes.size() > 0) { getInstance().setType(availableCubes.get(0).getName()); }
					 */
					Set<String> names = new HashSet<>();
					for (ICube c : availableCubes) {
						names.add(c.getName());
					}
					if (!names.contains(view.getType())) {
						view.setType(null);
					}
					if (!availableCubes.isEmpty() && view.getType() == null) {
						view.setType(availableCubes.get(0).getName());
					}
					if (view.getType() == null) {
						throw new Exception("Cube not found.");
					}
					cubeSelectionChanged();
				}
			} catch (Exception e) {
				this.addErrorMessage("Error setting olap connection: " + Errors.describe(e));
				log.warn("LayoutDetail.connectionSelectionChanged failed: " + Errors.describe(e), e);
			} finally {
			}
		}
	}

	protected void createInitialLayout() throws ComponentRuntimeException {
		filters.clear();
		columns.clear();
		rows.clear();
		unused.clear();
		List<IDimension> dimensions = Arrays.asList(selectedCube.getDimensions());
		for (int i = 0; i < dimensions.size() - 2; i++) {
			DynamicDimension dw = createDimensionWrapper(dimensions.get(i), false);
			addToFilters(dw);
		}
		for (int i = Math.max(0, dimensions.size() - 2); i < dimensions.size() - 1; i++) { // a cube of one dimension has only columns
			rows.add(createDimensionWrapper(dimensions.get(i), true));
		}
		for (int i = dimensions.size() - 1; i < dimensions.size(); i++) {
			columns.add(createDimensionWrapper(dimensions.get(i), true));
		}
		sortMap.clear();
		log.info("Cube change done. New dimensions...");
	}

	public void cubeSelectionChanged() {
		try {
			long timestamp = System.currentTimeMillis();
			IDatabase database = getDatabase();
			if (view.getType() == null && database.getCubes().length > 0) {
				view.setType(database.getCubes()[0].getName());
			}
			if (view.getType() != null) {
				ICube oldCube = selectedCube;
				selectedCube = database.getCubeByName(view.getType());
				if (selectedCube != null) {
					if (oldCube != null && selectedCube.getName().equals(oldCube.getName())
							&& selectedCube.getDatabase().getName().equals(oldCube.getDatabase().getName())) {
						// nothing to be done
						log.debug("No cube change done after " + (System.currentTimeMillis() - timestamp) + " ms.");
					} else if (isCompatibleCubeChange(selectedCube)) {
						rows = replaceWrapper(selectedCube, rows, true);
						columns = replaceWrapper(selectedCube, columns, true);
						filters = replaceWrapper(selectedCube, filters, false);
						unused = replaceWrapper(selectedCube, unused, false);
						for (IDimension d : selectedCube.getDimensions()) { // what only the new cube has
							if (getDynamicDimensionByName(d.getName()).isEmpty()) {
								addToFilters(createDimensionWrapper(d, false));
							}
						}
						log.info("Compatible cube change done after " + (System.currentTimeMillis() - timestamp) + " ms.");
					} else { // new assignment
						createInitialLayout();
						log.info("Initial layout created after " + (System.currentTimeMillis() - timestamp) + " ms.");
					}
				} else {
					throw new ComponentRuntimeException("No cube can be found.");
				}
			}
		} catch (Exception e) {
			filters.clear();
			columns.clear();
			rows.clear();
			unused.clear();
			throw new RuntimeException(e);
		} finally {
			availableColAttributes = null;
			availableRowAttributes = null;
		}

	}

	protected void saveXMLDimension(Element dimension, DynamicDimension dw) {
		DynamicForrest overlayForrest = dw.removeOverlayForrest(); // ensure to remove overlay before saving a dimension, unless we would save overlay values
		try {
			addXMLDimension(dimension, dw);
		} finally {
			if (overlayForrest != null) { // restore overlay forrest
				dw.setDynamicForrest(overlayForrest, true);
			}
		}
	}

	private void addXMLDimension(Element dimension, DynamicDimension dw) {
		Element d = new Element("dimension");
		d.setAttribute("name", dw.getDimension().getName());
		d.setAttribute("database", dw.getDatabase().getName()); // cschw extra info for dashboards
		if (dw.getSelectionHandler().getAttribute() != null) {
			d.setAttribute("attribute", dw.getSelectionHandler().getAttribute().getName());
			if (dw.getSelectionHandler().getAttribute().getId() != null) {
				d.setAttribute("attributeId", String.valueOf(dw.getSelectionHandler().getAttribute().getId()));
			}
		}
		dimension.addContent(d);
		// the entries below a self-opening top-level dynamic element are generated at runtime: not stored (LayoutSlimming)
		Set<String> selfOpening = dw.getSelfOpeningRoots();
		List<ElementWrapper> stored = new ArrayList<>();
		for (ElementWrapper ew : dw.getSelectionHandler().getSelectedElementObjects()) {
			if (selfOpening.isEmpty() || ew.getParentPath().length == 0 || !selfOpening.contains(ew.getPath()[0])) {
				stored.add(ew);
			}
		}
		// one entry marked active (the loader keeps the last one marked): the filter element itself, else the last of its name
		ElementWrapper filterElement = dw.getSelectionHandler().getSelectedFilterElement();
		ElementWrapper active = null;
		for (ElementWrapper ew : stored) {
			if (ew == filterElement) {
				active = ew;
				break;
			}
			if (ew.getElement().getName().equals(dw.getSelectedFilterElementName())) {
				active = ew;
			}
		}
		for (ElementWrapper ew : stored) {
			Element e = new Element("e");
			e.setText(PaloLibUtil.pathArrayToString(ew.getPath()));
			if (ew == active) {
				e.setAttribute("active", "true");
			}
			// layout version 2: no dynId, the tree name with its prefix is the reference
			d.addContent(e);
		}
		Element expansions = new Element("expansions");
		d.addContent(expansions);
		// the loader keys expansions by element name and keeps the last of a name: only that one, and only with paths
		// (LayoutRepair; stage held 2.7 million empty ones)
		Map<String, ElementWrapper> lastOfName = new HashMap<>();
		for (ElementWrapper ew : stored) {
			lastOfName.put(ew.getElement().getName(), ew);
		}
		for (ElementWrapper ew : stored) {
			if (lastOfName.get(ew.getElement().getName()) != ew || ew.getBlockPath().isEmpty()) {
				continue;
			}
			Element expansion = new Element("expansion");
			expansions.addContent(expansion);
			expansion.setAttribute("name", ew.getElement().getName());
			for (List<String> paths : ew.getBlockPath()) {
				Element pes = new Element("paths");
				expansion.addContent(pes);
				for (String p : paths) {
					Element pe = new Element("p");
					pes.addContent(pe);
					pe.setText(p);
				}
			}
		}
		if (dw.getManagedDimension().isMeasuresDimension()) {
			IAttribute measureFormatAttribute = DimensionMetadataUtil.ATT_MEASUREFORMAT;
			for (IElement e : dw.getAllElements()) {
				Object v = null;
				try {
					v = e.getAttributeValue(measureFormatAttribute);
				} catch (JocException notFound) {
				} // not present
				if (v != null) {
					Element a = new Element("a");
					a.setAttribute("name", DimensionMetadataUtil.ATT_MEASUREFORMAT.getName());
					a.setAttribute("element", e.getName());
					a.setAttribute("value", v.toString());
					d.addContent(a);
				}
			}
		}
		// layout version 2: snapshot children that are exactly an element's current children become an open entry
		// (LayoutOpenings; kept as they are unless the result loads to the same entries)
		try {
			LayoutOpenings.compress(d, dw.layoutTree());
		} catch (RuntimeException e) {
			log.warn("Layout save: dimension " + dw.getName() + " stored without open expansions: " + e.getMessage(), e);
		}
	}

	public Element saveAsXML() {
		Element config = new Element("view");
		config.setAttribute("layout", "2"); // resource/doc-internal/plans/view-layout-storage.md §5.2
		Element filters = new Element("filters");
		Element passive = new Element("passive");
		Element columns = new Element("columns");
		Element rows = new Element("rows");
		config.addContent(filters);
		config.addContent(passive);
		config.addContent(columns);
		config.addContent(rows);
		for (DynamicDimension dw : getFilters()) {
			saveXMLDimension(filters, dw);
		}
		for (DynamicDimension dw : getUnused()) {
			saveXMLDimension(passive, dw);
		}
		for (DynamicDimension dw : getColumns()) {
			saveXMLDimension(columns, dw);
		}
		for (DynamicDimension dw : getRows()) {
			saveXMLDimension(rows, dw);
		}
		List<String> sort = new ArrayList<>(sortMap.keySet());

		for (String col : sort) {
			columns.setAttribute("sortColumn", col);
			columns.setAttribute("reverseOrder", String.valueOf(sortMap.get(col)));
		}
		return config;
	}

	/** The layout as it is stored, null (and the reason shown) when it can't be built. */
	public String getXMLString() {
		try {
			return XMLUtil.jdomToString(saveAsXML(), Format.getPrettyFormat().setOmitDeclaration(true));
		} catch (Exception e) {
			log.error("Layout of " + view.getName() + " not built: " + Errors.describe(e), e);
			addErrorMessage("The layout could not be built, the stored one is kept: " + Errors.describe(e));
			return null;
		}
	}

	public void saveToEntity() {
		try {
			String xml = getXMLString();
			if (xml == null) {
				return; // the stored layout, its rows and its columns stay
			}
			view.setComponentXML(xml);

			String str;
			int count;

			// --- Zusammenfassung der Row-Dimensionen erstellen ---//
			str = "";
			count = 0;
			for (DynamicDimension dw : getRows()) {
				str += dw.getName();
				count++;
				if (count < getRows().size()) {
					str += ", ";
				}
			}
			view.setRows(str);

			// --- Zusammenfassung der Column-Dimensionen erstellen ---//
			str = "";
			count = 0;
			for (DynamicDimension dw : getColumns()) {
				str += dw.getName();
				count++;
				if (count < getColumns().size()) {
					str += ", ";
				}
			}
			view.setColumns(str);
		} catch (Exception e) {
			log.warn("View layout not saved to the entity: " + Errors.describe(e), e);
		}
	}

	/** For each dimension on an axis, the dimensions in front of it: what its sections are made of (SectionExpansion). */
	public Map<String, List<String>> axisOuter() {
		return SectionExpansion.outer(getRows().stream().map(DynamicDimension::getName).toList(),
				getColumns().stream().map(DynamicDimension::getName).toList());
	}

	/** For each dimension, the dimensions in front of it its sections were made with (kept while it is a filter). */
	private final Map<String, List<String>> sectionOuter = new HashMap<>();

	/**
	 * After the axes changed: the sections of the dimensions on an axis are carried over to their new dimensions in
	 * front (SectionExpansion.moveSections); before 2026-11-22 opened children vanished when a dimension was moved.
	 */
	public void resetMovedSections(Map<String, List<String>> outerBefore) {
		sectionOuter.putAll(outerBefore); // the dimensions on an axis until now: their sections were made with these
		Map<String, ElementSelectionHandler> onAxis = new LinkedHashMap<>();
		for (List<DynamicDimension> axis : List.of(getRows(), getColumns())) {
			axis.forEach(d -> onAxis.put(d.getName(), d.getSelectionHandler()));
		}
		Map<String, List<String>> now = axisOuter();
		SectionExpansion.moveSections(sectionOuter, now, onAxis);
		sectionOuter.putAll(now);
	}

	// --- related to onTableCommand ---
	public void swapAxes() {
		String str = selectedColAttribute;
		selectedColAttribute = selectedRowAttribute;
		selectedRowAttribute = str;
		availableRowAttributes = null;
		availableColAttributes = null;

		Map<String, List<String>> outerBefore = axisOuter();
		List<DynamicDimension> tmp = new ArrayList<>(rows);
		rows.clear();
		rows.addAll(columns);
		columns.clear();
		columns.addAll(tmp);
		resetMovedSections(outerBefore);
		getSortMap().clear();
		checkAutoCalc();
	}

	private DynamicDimension createDimensionWrapper(IDimension dimension, boolean foreground) throws ComponentRuntimeException {
		ManagedDimension md = view.getConnection().managedDimension(dimension.getName());
		DynamicDimension w = md.getDynamicDimension(user, portalRole, foreground, dynCache, getView().getId());
		w.addRootElements(w.getSelectionHandler());
		return w;
	}

	protected DynamicElementCache getDynCache() {
		return dynCache;
	}

	public T getView() {
		return this.view;
	}

	public void setView(T v) {
		this.view = v;
	}

	public List<DynamicDimension> getFilters() {
		return filters;
	}

	public void setFilters(List<DynamicDimension> filters) {
		this.filters = filters;
	}

	public List<DynamicDimension> getColumns() {
		return columns;
	}

	public void setColumns(List<DynamicDimension> columns) {
		this.columns = columns;
	}

	public List<DynamicDimension> getRows() {
		return rows;
	}

	public void setRows(List<DynamicDimension> rows) {
		this.rows = rows;
	}

	public List<DynamicDimension> getUnused() {
		return unused;
	}

	public void setUnused(List<DynamicDimension> unused) {
		this.unused = unused;
	}

	public Map<String, Boolean> getSortMap() {
		return sortMap;
	}

	public void setSortMap(Map<String, Boolean> sortMap) {
		this.sortMap = sortMap;
	}

	public void checkAutoCalc() {
		if (autoCalc) {
			setData(null); // TODO check if we can reuse util in all cases
		}
	}

	protected void calculateOlapData() {
		if (selectedCube == null && view != null) {
			IDatabase database;
			try {
				database = getDatabase();
				if (database != null) {
					selectedCube = database.getCubeByName(view.getType());
				}
			} catch (Exception e) {
				log.warn("Cube of the View not found: " + Errors.describe(e), e);
			}
		}
		if (selectedCube != null && view != null) {
			// a restricted portal group reads only cubes whose data a dimension restricts to its companies (PortalCubeGuard)
			String refused = PortalCubeGuard.refusal(selectedCube, portalRole);
			if (refused != null) {
				log.warn("View " + view.getName() + " refused for " + (user != null ? user.getUsername() : null) + ": " + refused);
				readStoppedMessage = refused;
				addErrorMessage(refused);
				empty = true;
				setData(new ArrayList<>());
				return;
			}
			long calcStart = System.currentTimeMillis();
			log.debug("Calculating olap data for view: " + view.getName());
			List<DynamicDimension> filterDims = new ArrayList<>();
			filterDims.addAll(getFilters()); // getDimensionWrappers(filterRoot);
			filterDims.addAll(getUnused());
			List<DynamicDimension> rowDims = getRows(); // getDimensionWrappers(rowRoot);
			List<DynamicDimension> columnDims = getColumns(); // getDimensionWrappers(columnRoot);
			if (columnDims.size() > 0 && rowDims.size() > 0) {
				try {
					if (getUtil() == null) {
						OlapUtil util = new OlapUtil(selectedCube, filterDims, columnDims, rowDims, view.getViewFormat(), view.getLocale(), zeroSupMode(view));
						if (portalRole != null) { // randomize data
							util.setRandomize(Boolean.TRUE.equals(portalRole.getDemo()));
						}
						setUtil(util);
					} else {
						getUtil().refresh(filterDims, columnDims, rowDims, view.getViewFormat(), view.getLocale(), zeroSupMode(view));
					}
				} catch (EmptyDimensionException e) {
					log.warn("View " + view.getName() + ": " + Errors.describe(e));
					addErrorMessage(Messages.message("olap.dimension.empty") + ": " + e.getDimensionName());
					empty = true;
					setData(new ArrayList<>());
					return;
				} catch (Exception e) {
					// The legacy Palo connector can leave a cube/its dimensions in a broken,
					// half-populated state while the Palo server itself is restarting (observed as
					// e.g. a null entry in ICube.getDimensions(), NPEing deep inside OlapUtil.refresh)
					// -- not something worth chasing down further given the planned move to the
					// embedded fluxolap connector, but a raw stack trace on the page isn't an
					// acceptable substitute for an error message either.
					log.error("Failed to calculate olap data for view: " + view.getName(), e);
					addErrorMessage(Messages.message("olap.data.unavailable"));
					empty = true;
					setData(new ArrayList<>());
					return;
				}
				List<OlapDataRow> data;
				readStoppedMessage = null;
				rowsLimited = false;
				if (readControl != null) { // part of a registered read: its limit and cancel, and stopping it ends the whole read
					data = readData(readControl);
				} else {
					try (OlapReadRegistry.Read read = OlapReadRegistry.getInstance().start(getReadSource(), user != null ? user.getName() : null, readSessionId,
							view.getProject() != null ? view.getProject().getName() : null, getReadTarget(), selectedCube.getName(),
							OlapReadRegistry.interactiveLimit(), getReadSource() + ":" + view.getId() + (readWindowId != null ? "@" + readWindowId : ""))) {
						try {
							data = readData(read.getControl());
						} catch (OlapReadCancelledException e) {
							read.stopped(e);
							readStoppedMessage = OlapReadRegistry.userMessage(e);
							addErrorMessage(readStoppedMessage);
							empty = true;
							setData(new ArrayList<>());
							return;
						}
					}
				}
				rowsLimited = getUtil().MAXROWS != Integer.MAX_VALUE && getUtil().isRowsOmmitted();
				if (getUtil().getCalculationFailure() != null) {
					// the grid shows what was computed before the failure: the user has to know (the log has the stack)
					addErrorMessage("The View is not completely calculated: " + Errors.describe(getUtil().getCalculationFailure()));
				}
				if (!data.isEmpty()) {
					empty = false;
					setDataHeader(new ArrayList<>(getUtil().getDataHeader().values()));
					getUtil().getPostProcessor().setSortMap(getSortMap()); // pass sort map to postprocessor
					getUtil().getPostProcessor().setMaxRows(view.getMaxRows());
					data = getUtil().getPostProcessor().getData();
					if (isRowsLimited()) {
						addInfoMessage("Only the first " + getUtil().MAXROWS + " rows are shown. Sorting, searching and the Excel export use all rows.");
					} else if (getUtil().isDataOmmitted() && !rowsLimited) {
						addInfoMessage("View too big for display. Some data has been omitted.");
					}
				} else {
					empty = true;
				}
				setData(data);
				sampleWidth(data);
				// one line per View read; the parts (query, matrix, widths) are DEBUG (error-handling-and-messages.md step 8)
				log.info("View " + view.getName() + ": " + (data != null ? data.size() : 0) + " rows in " + (System.currentTimeMillis() - calcStart) + " ms");
				if (calcCallback != null) {
					calcCallback.run();
				}
			} else {
				if (getUtil() != null && getUtil().getPostProcessor() != null) {
					getUtil().getPostProcessor().setEnabled(false);
				}
			}
		}
	}

	/** The View's cells, read under {@code control}. */
	private List<OlapDataRow> readData(ReadControl control) {
		control.check();
		OlapUtil util = getUtil();
		util.setReadControl(control);
		util.MAXROWS = allRows || !getSortMap().isEmpty() ? Integer.MAX_VALUE : getRowLimit();
		try {
			return util.getData();
		} finally {
			util.setReadControl(null);
		}
	}

	protected Integer getMinColSize() {
		return 120;
	}

	protected Integer getMaxColSize() {
		return 300;
	}

	protected Integer getFontSize() {
		return 13;
	}

	/** Planning is on in the View editor: empty columns stay (a plan variant is mostly empty), see {@link ViewPlanning#zeroSupMode}. */
	private boolean planning;

	public void setPlanning(boolean planning) {
		this.planning = planning;
	}

	/** The zero suppression the table is calculated with: the View's, adjusted while planning ({@link ViewPlanning#zeroSupMode}). */
	ZeroSupMode zeroSupMode(T view) {
		return ViewPlanning.zeroSupMode(view.getZeroSupMode(), planning);
	}

	/** Whether the table selects one row at a time (a view in the editor selects several). */
	public boolean isSingleRowSelection() {
		return false;
	}

	/** Whether a click on a row adds or removes it, instead of selecting only it. */
	public boolean isToggleRowSelection() {
		return false;
	}

	/**
	 * A dashboard's selection table (the table whose row selection filters the other widgets): its selection is kept by
	 * element across expanding, collapsing and sorting, and only the toggle icon expands (LazyOlapViewModel). Other
	 * tables (cube views, normal widgets) keep selecting by row and expanding on the whole cell.
	 */
	public boolean isSelectionTable() {
		return false;
	}

	protected void sampleWidth(List<OlapDataRow> data) {
		log.debug("Sampling column width for view: " + view.getName());
		int scaleFactor = (int) ((getFontSize() - 13) * 0.2);
		java.awt.Font font = new java.awt.Font("Roboto", java.awt.Font.PLAIN, getFontSize() + scaleFactor);
		java.awt.font.FontRenderContext frc = new java.awt.font.FontRenderContext(null, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_DEFAULT,
				java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_DEFAULT);
		for (HeaderColumn col : getDataHeader()) {
			col.setWidth(getMinColSize());
		}
		for (OlapDataRow row : data.subList(0, Math.min(data.size(), 100))) {
			row.initFromInfo();
			for (int i = 0; i < row.getData().length; i++) {
				HeaderColumn col = getDataHeader().get(i);
				if (!ColumnRole.ROW.equals(col.getRole())) {
					break;
				}
				String val = row.getData()[i];
				if (!StringUtils.isEmpty(val)) {
					java.awt.font.TextLayout layout = new java.awt.font.TextLayout(val, font, frc);
					int length = (int) layout.getBounds().getWidth();
					if (row.getElementInfo(i) != null) {
						ElementInfo ei = row.getElementInfo(i);
						if (!ei.isLeaf())
							length += getFontSize() + scaleFactor; // add some space for expand icon
						length += Math.max(ei.getLevel() * 8, 4);
						if (ei.getElementWrapper() == null) {
							length += 16; // add some space for sorter icon
						}
					}
					if (length > col.getWidth()) {
						col.setWidth(Math.min(length, getMaxColSize()));
					}
				}
			}
		}
		log.debug("Column widths sampled");
	}

	public ICube getSelectedCube() {
		return selectedCube;
	}

	public synchronized List<OlapDataRow> getOlapData() {
		if (getData() == null) {
			calculateOlapData();
		}
		return getData();
	}

	/**
	 * The rows of the Excel exports (view and dashboard), with the row sum appended when the view has one. The sum row
	 * is labelled "SUM" here, not "Σ" as in the UI: customers' macros match the exported label.
	 */
	public List<OlapDataRow> getOlapDataWithSum() {
		if (rowsLimited) {
			calculateAllRows(); // the export gets every row, not only those shown
		}
		if (getEntity().getAppendRowSum() == RowSumMode.NONE) {
			return getOlapData();
		}
		List<OlapDataRow> dataSum = new ArrayList<>(getOlapData());
		OlapDataRow sumRow = getUtil().getPostProcessor().getSumRow(dataSum);
		if (sumRow != null) {
			sumRow.getData()[0] = "SUM";
			dataSum.add(sumRow);
		}
		return dataSum;
	}

	public void clearOlapData() {
		setUtil(null);
		setData(null);

	}

	public void resetOlapData() {
		if (getUtil() != null) {
			LinkedHashMap<String, HeaderColumn> header = getUtil().getDataHeader();
			setDataHeader(new ArrayList<>(header.values())); // recalc dataheader with potentially changed attributes
			getOlapData().forEach(r -> {
				r.resetInfo();
				r.setHeader(header);
			});
			sampleWidth(getData());
		} else {
			clearOlapData();
		}
	}

	public List<DynamicDimension> getDimensions(DynamicDimension sel) {
		if (getRows().contains(sel)) {
			return getRows();
		}
		if (getColumns().contains(sel)) {
			return getColumns();
		}
		if (getFilters().contains(sel)) {
			return getFilters();
		}
		if (getUnused().contains(sel)) {
			return getUnused();
		}
		return null;
	}

	/**
	 * The children an element opens to, as the grid shows them: up to {@code maxChildNodes}, none for a RESTRICTED dynamic
	 * element (OlapUtil treats it as a leaf).
	 */
	private static List<IElement> childrenToOpen(DynamicDimension dimItem, ElementWrapper element) {
		boolean restricted = element.isArteficial() && dimItem.getDynamicTree(element.getElement().getName()) != null
				&& ElementExpansion.RESTRICTED.equals(dimItem.getDynamicTree(element.getElement().getName()).getExpansion());
		if (restricted || element.getElement().getChildCount() == 0) {
			return List.of();
		}
		IElement[] children = element.getElement().getChildren();
		return Arrays.asList(children).subList(0, Math.min(children.length, dimItem.getMaxChildNodes()));
	}

	/** The clicked element in the dimension's selection: the grid cell's own wrapper, else the first of its path. */
	private static ElementWrapper clicked(DynamicDimension dimItem, ElementInfo info) {
		List<ElementWrapper> selection = dimItem.getSelectionHandler().getExpandedSelection();
		for (ElementWrapper w : selection) {
			if (w == info.getElementWrapper()) {
				return w;
			}
		}
		for (ElementWrapper w : selection) {
			if (w.getStringPath().equals(info.getPath())) {
				return w;
			}
		}
		return null;
	}

	/** A data row's section at grid column {@code col}: the paths of the row dimensions in front (their first columns). */
	private static List<String> rowSection(OlapDataRow row, int col) {
		List<String> section = new ArrayList<>(col);
		for (int i = 0; i < col; i++) {
			ElementInfo pathInfo = row.getElementInfo(i);
			if (pathInfo != null && pathInfo.getColId() == 0) {
				section.add(pathInfo.getPath());
			}
		}
		return section;
	}

	/** A grid column's section at column header row {@code headerRow}: the paths of the column dimensions above. */
	private List<String> columnSection(int headerRow, int col) {
		List<String> section = new ArrayList<>(headerRow);
		for (int i = 0; i < headerRow; i++) {
			section.add(getOlapData().get(i).getElementInfo(col).getPath());
		}
		return section;
	}

	/** The sections the grid shows the element at {@code path} of a row dimension in (its cells at grid column {@code col}). */
	private Set<List<String>> rowSectionsShowing(String path, int col) {
		Set<List<String>> result = new HashSet<>();
		for (int r = getColumns().size(); r < getOlapData().size(); r++) {
			OlapDataRow row = getOlapData().get(r);
			ElementInfo info = row.getElementInfo(col);
			if (info != null && path.equals(info.getPath())) {
				result.add(rowSection(row, col));
			}
		}
		return result;
	}

	/** The sections the grid shows the element at {@code path} of the column dimension at header row {@code headerRow} in. */
	private Set<List<String>> columnSectionsShowing(String path, int headerRow) {
		Set<List<String>> result = new HashSet<>();
		OlapDataRow header = getOlapData().get(headerRow);
		for (int c = 0; header.getData() != null && c < header.getData().length; c++) {
			ElementInfo info = header.getElementInfo(c);
			if (info != null && path.equals(info.getPath())) {
				result.add(columnSection(headerRow, c));
			}
		}
		return result;
	}

	/**
	 * Opens or closes the clicked element in its section only (SectionExpansion). The first dimension of an axis has no
	 * sections: there it opens and closes everywhere.
	 */
	private void toggle(DynamicDimension dimension, ElementInfo info, boolean expanded, List<String> section, Set<List<String>> shownIn) {
		ElementWrapper element = clicked(dimension, info);
		if (element == null) {
			return;
		}
		List<ElementWrapper> selection = dimension.getSelectionHandler().getExpandedSelection();
		List<ElementWrapper> result = expanded ? SectionExpansion.close(selection, element, section, shownIn)
				: SectionExpansion.open(selection, element, childrenToOpen(dimension, element), section);
		selection.clear();
		selection.addAll(result);
	}

	public void checkAction(OlapDataRow row, int colIndex) {
		boolean isAction = row.isAction(colIndex);
		if (isAction) {
			Long rowIndex = row.getId();
			boolean expanded = row.isExpanded(colIndex);
			DynamicDimension dimension = null;
			if (rowIndex < getColumns().size()) { // a column header cell: the column dimension at this header row
				dimension = getColumns().get(rowIndex.intValue());
				int headerRow = rowIndex.intValue();
				ElementInfo info = getOlapData().get(headerRow).getElementInfo(colIndex);
				// sections are made of the column dimensions above (before 2026-11-22 the test was on the grid column, so
				// the first column dimension stored the empty section and a later one none in the first grid column)
				List<String> section = headerRow > 0 ? columnSection(headerRow, colIndex) : null;
				toggle(dimension, info, expanded, section, section != null && expanded ? columnSectionsShowing(info.getPath(), headerRow) : null);
			} else if (colIndex < row.getRawDataOffset()) { // a row header cell
				ElementInfo info = getOlapData().get(rowIndex.intValue()).getElementInfo(colIndex);
				dimension = info.getDimWrapper();
				List<String> section = colIndex > 0 ? rowSection(getOlapData().get(rowIndex.intValue()), colIndex) : null;
				if (section != null && section.isEmpty()) {
					section = null; // the first row dimension, shown in further columns of its own (attributes)
				}
				toggle(dimension, info, expanded, section, section != null && expanded ? rowSectionsShowing(info.getPath(), colIndex) : null);
			}
			// resysnc new selection with expanded selection to ensure that the correct elements are selected after expansion/collapse
			if (dimension != null) {
				dimension.getSelectionHandler().getSelectedElementObjects().clear();
				dimension.getSelectionHandler().getSelectedElementObjects().addAll(dimension.getSelectionHandler().getExpandedSelection());
			}
			calculateOlapData();
		}
	}

	public void checkRows(boolean expand, int pos) {
		DynamicDimension dimension = getRows().get(pos);
		List<ElementWrapper> elements = new ArrayList<>(dimension.getSelectionHandler().getExpandedSelection());
		dimension.getSelectionHandler().getExpandedSelection().clear();
		int minPath = Integer.MAX_VALUE;
		for (int j = 0; j < elements.size(); j++) {
			ElementWrapper e = elements.get(j);
			if (!expand && e.isArteficial() && !e.getElement().isVisible()) {
				continue;
			}
			minPath = Math.min(e.getPath().length, minPath);
		}
		List<ElementWrapper> tops = new ArrayList<>();
		for (ElementWrapper e : elements) {
			if (e.getPath().length == minPath) {
				tops.add(e);
			}
		}
		dimension.getSelectionHandler().getExpandedSelection()
				.addAll(expand ? SectionExpansion.openAll(tops, w -> childrenToOpen(dimension, w)) : tops);
		calculateOlapData();
	}

	public List<HeaderColumn> getDataHeader() {
		return dataHeader;
	}

	protected void setDataHeader(List<HeaderColumn> dataHeader) {
		this.dataHeader = dataHeader;
		applyColumnWidthOverrides();
	}

	private void applyColumnWidthOverrides() {
		for (HeaderColumn column : dataHeader) {
			Integer width = columnWidthOverridesById.get(column.getId());
			if (width == null) {
				width = columnWidthOverridesById.get(column.getId());
			}
			if (width != null) {
				column.setWidth(width);
			}
		}
	}

	public void setColumnWidth(int columnId, Integer width) {
		if (width == null) {
			return;
		}

		Integer normalizedWidth = Math.max(width, 15);
		columnWidthOverridesById.put(columnId, normalizedWidth);
		for (HeaderColumn column : dataHeader) {
			if (column.getId() == columnId) {
				column.setWidth(normalizedWidth);
				columnWidthOverridesById.put(column.getId(), normalizedWidth);
				break;
			}
		}
	}

	private Tuple<XSSFWorkbook, String> createXLSXWorkbook() throws Exception {
		XSSFWorkbook wb = null;
		String resultFileName = view.getName() + ".xlsx";
		if (view.getExportTemplateId() != null) {
			UserFile uf = UserFile.findById(view.getExportTemplateId());
			if (uf != null) {
				InputStream inp = new ByteArrayInputStream(uf.getData());
				if (uf.getFileName().lastIndexOf(".") > -1) { // append suffix from template
					resultFileName = view.getName() + uf.getFileName().substring(uf.getFileName().lastIndexOf("."));
				}
				wb = (XSSFWorkbook) WorkbookFactory.create(inp);
			} else {
				this.addErrorMessage("Export template is no longer available in FileManager.");
				wb = new XSSFWorkbook();
			}
		} else {
			wb = new XSSFWorkbook();
		}
		Locale locale = LocaleUtil.getInstance().getLocale(view.getLanguage());
		ExcelHelper excelHelper = new ExcelHelper(wb);
		excelHelper.setLanguage(locale.getLanguage());
		excelHelper.setCountry(locale.getCountry());
		excelHelper.setPattern(view.getNumberFormat());
		excelHelper.createMetaData(view, getCurrentUser());
		excelHelper.exportOlapData(getOlapDataWithSum());
		excelHelper.createFilterSheet(getFilters());
		if (view.getExportTemplateId() != null) {
			excelHelper.recalculateFormulas();
		}
		return new Tuple<>(wb, resultFileName);
	}

	// --- new Primefaces Download ---
	public StreamedContent getXLSX() {

		try {
			Tuple<XSSFWorkbook, String> toExport = createXLSXWorkbook();
			XSSFWorkbook wb = toExport.getFirst();

			final byte[] bytes;
			try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
				wb.write(out);
				out.flush();
				wb.close();
				out.close();
				bytes = out.toByteArray();
			}

			StreamedContent file = DefaultStreamedContent.builder().name(toExport.getSecond().replaceAll("\\s+", ""))
					.contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").stream(() -> new ByteArrayInputStream(bytes)).build();
			return file;
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			this.addErrorMessage(Errors.describe(e));
			PrimeFaces.current().ajax().update("messages");
		}

		return null;
	}

	public boolean isAutoCalc() {
		return autoCalc;
	}

	public void setAutoCalc(boolean autoCalc) {
		this.autoCalc = autoCalc;
		if (autoCalc) {
			clearOlapData(); // force recalc on next request of data
		}
	}

	public String getSelectedPanel() {
		return selectedPanel;
	}

	public void setSelectedPanel(String selectedPanel) {
		this.selectedPanel = selectedPanel;
	}

	public boolean isEmpty() {
		return empty;
	}

	public void setEmpty(boolean empty) {
		this.empty = empty;
	}

	public String getAutoCalendarValue() {
		return autoCalendarValue;
	}

	public Boolean getAutoCalc() {
		return autoCalc;
	}

	public boolean isAllowFilePopups() {
		return allowFilePopups;
	}

	public void setAllowFilePopups(boolean allowFilePopups) {
		this.allowFilePopups = allowFilePopups;
	}

	public Boolean isExternal(DynamicDimension dw) {
		return dw.isOverlay();
	}

	public void addToFilters(DynamicDimension dimension, int index) {
		if (dimension.isPassiveAsFilter()) {
			getUnused().add(0, dimension);
		} else {
			getFilters().add(index, dimension);
		}
	}

	public void addToUnused(DynamicDimension dimension, int index) {
		if (dimension.isPassiveAsFilter()) {
			getUnused().add(index, dimension);
		} else {
			getFilters().add(0, dimension);
		}
	}

	public void addToUnused(DynamicDimension dimension) {
		addToUnused(dimension, getUnused().size());
	}

	public void addToFilters(DynamicDimension dimension) {
		addToFilters(dimension, getFilters().size());
	}

	public void checkFilterUnused(DynamicDimension dimension) {
		// --- automatic move passive Filters to unused ---
		if (getUnused().contains(dimension)) {
			if (!dimension.isPassiveAsFilter()) {
				getUnused().remove(dimension);
				getFilters().add(dimension);
			}
		} else {
			if (getFilters().contains(dimension)) {
				if (dimension.isPassiveAsFilter()) {
					getFilters().remove(dimension);
					getUnused().add(0, dimension);
				}
			}
		}
	}

	public List<DynamicDimension> getLocalTimeFilters() {
		List<DynamicDimension> result = new ArrayList<>();
		for (DynamicDimension dd : getFilters()) {
			if (!dd.isOverlay() && dd.getManagedDimension().isTimeDimension()) {
				result.add(dd);
			}
		}
		return result;
	}

	protected List<OlapDataRow> getData() {
		return data;
	}

	protected void setData(List<OlapDataRow> data) {
		this.data = data;
	}

	public void refreshData() {
		if (getUtil() != null && getUtil().getPostProcessor() != null) {
			OlapDataUtil post = getUtil().getPostProcessor();
			if (rowsLimited && (post.isFiltering() || !post.getSortMap().isEmpty())) {
				calculateAllRows(); // a sort or a search over the rows the layout left out
				return;
			}
			setData(getUtil().getPostProcessor().getData());
		}
	}

	/**
	 * The rows the layout stops at, for a calculation without a sort ({@code Integer.MAX_VALUE} = all, the default). Rows
	 * after it are not laid out, not filled with values and not formatted: a View of millions of rows shows its first ones
	 * at the cost of those. A sort, a search ({@link #refreshData()}) and the Excel export ({@link #getOlapDataWithSum()})
	 * calculate every row first ({@link #calculateAllRows()}).
	 */
	protected int getRowLimit() {
		return Integer.MAX_VALUE;
	}

	/** The shown rows stop at the row limit (only when the View has no maxRows of its own): the table says so. */
	public boolean isRowsLimited() {
		return rowsLimited && (view == null || view.getMaxRows() == null || view.getMaxRows() <= 0);
	}

	/** The last calculation stopped at the row limit and left rows out (also where it is the View's own maxRows). */
	public boolean isRowsCut() {
		return rowsLimited;
	}

	/**
	 * The data rows the View's own row limit (maxRows) left out of the rows shown, in their order; empty without a cut
	 * or a calculation. For the dashboard widgets that need all rows (Chart: the "Rest", the bottom rows).
	 */
	public List<OlapDataRow> getCutRows() {
		if (getUtil() == null || getUtil().getPostProcessor() == null || !getUtil().getPostProcessor().isEnabled()) {
			return Collections.emptyList();
		}
		return getUtil().getPostProcessor().getCutRows();
	}

	/** The rows the last calculation stopped at. */
	public int getShownRowLimit() {
		return getUtil() != null ? getUtil().MAXROWS : 0;
	}

	/** Calculates again with every row, keeping the search and the rows opened while searching. */
	protected void calculateAllRows() {
		log.debug("View " + (view != null ? view.getName() : "") + ": calculating all rows (the shown ones stopped at the row limit)");
		OlapDataUtil old = getUtil().getPostProcessor();
		String filter = old != null ? old.getFilter() : null;
		List<OlapDataUtil.OpenedNode> openedNodes = old != null ? new ArrayList<>(old.getOpenedNodes()) : List.of();
		allRows = true;
		try {
			calculateOlapData();
		} finally {
			allRows = false;
		}
		OlapDataUtil post = getUtil() != null ? getUtil().getPostProcessor() : null;
		if (post != null && filter != null) {
			post.setFilter(filter);
			post.setOpenedNodes(openedNodes);
			setData(post.getData());
		}
	}

	public OlapUtil getUtil() {
		return util;
	}

	protected void setUtil(OlapUtil util) {
		this.util = util;
	}

	public ColibriUser getUser() {
		return user;
	}

	/** The portal group this detail is calculated for (null: none, the KJUB access rules only). */
	public IPortalRole getPortalRole() {
		return portalRole;
	}

	/** Where this detail's reads come from, for the registry and the explorer. */
	protected OlapReadRegistry.Source getReadSource() {
		return OlapReadRegistry.Source.VIEW;
	}

	/** The name the explorer shows for this detail's reads. */
	protected String getReadTarget() {
		return view.getName();
	}

	/** Sets the session the reads belong to, for details created and calculated off the request thread (dashboard widgets). */
	public void setReadWindowId(String readWindowId) {
		if (readWindowId != null) {
			this.readWindowId = readWindowId;
		}
	}

	public void setReadSessionId(String readSessionId) {
		if (readSessionId != null) {
			this.readSessionId = readSessionId;
		}
	}

	/**
	 * Makes this detail's reads part of a read registered by the caller ({@code ApiReads}): they share its time limit and
	 * cancel, are not registered themselves, and a stopped one throws {@link OlapReadCancelledException}.
	 */
	public void setReadControl(ReadControl readControl) {
		this.readControl = readControl;
	}

	/** Why the last read was stopped (time limit, cancel), for display in place of the data; null when it wasn't. */
	public String getReadStoppedMessage() {
		return readStoppedMessage;
	}

	public Runnable getCalcCallback() {
		return calcCallback;
	}

	public void setCalcCallback(Runnable calcCallback) {
		this.calcCallback = calcCallback;
	}

	public boolean isSortable() {
		return true;
	}

	public boolean isSearchable() {
		return true;
	}

	public boolean isDrillable() {
		return true;
	}

	public abstract boolean isEmbedded();

	public boolean isLeaf(ElementInfo info) {
		return info.isLeaf();
	}

}

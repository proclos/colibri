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

package com.proclos.colibriweb.entity.olap;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Hibernate;
import org.jdom2.Element;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.DynamicElementCache.DynamicsData;
import com.proclos.colibriweb.olap.DynamicElementCalculator;
import com.proclos.colibriweb.olap.DynamicForrest;
import com.proclos.colibriweb.olap.ElementSelectionHandler;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.etl.components.calendar.CalendarModel;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.tree.Consolidation;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManagers;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.DimensionMetadataUtil.DimensionTypes;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "manageddimension_connection_id_idx", columnList = "connection_id") }) // foreign keys: deletes and lookups without a full scan
public class ManagedDimension extends BaseEntity implements ICopyable<ManagedDimension>, Comparable<ManagedDimension>, ITransferableEntity, IAccessControlled {

	/**
	 * 
	 */
	private static final long serialVersionUID = -4883461023091973677L;
	private static final Logger log = LogManager.getLogger(ManagedDimension.class);

	@ManyToOne(fetch = FetchType.LAZY)
	private Connection connection;
	private String friendlyName;
	private String name;
	private Integer sortOrder;
	@Column(length = 32768)
	private String description;
	private boolean immutable = false;
	@OneToMany(mappedBy = "dimension", fetch = FetchType.LAZY, cascade = CascadeType.REFRESH)
	@OrderBy("name")
	private List<ManagedAttribute> syntheticAttributes = new ArrayList<>();
	@OneToMany(mappedBy = "dimension", fetch = FetchType.LAZY, cascade = CascadeType.REFRESH)
	@OrderBy("name")
	private List<DimensionAccess> dimensionAccess = new ArrayList<>();
	@OneToMany(mappedBy = "dimension", fetch = FetchType.LAZY, cascade = CascadeType.REFRESH)
	@OrderBy("name")
	private List<DynamicElement> dynamicElements = new ArrayList<>();
	@Transient
	private DimensionMetadataUtil.DimensionTypes dimType = null;
	@Transient
	private CalendarExtractConfigurator timeConfigurator;
	@Transient
	private CalendarModel calendar;

	public List<ManagedAttribute> getSyntheticAttributes() {
		return syntheticAttributes;
	}

	public void setSyntheticAttributes(List<ManagedAttribute> syntheticAttributes) {
		this.syntheticAttributes = syntheticAttributes;
	}

	public List<DimensionAccess> getDimensionAccess() {
		return dimensionAccess;
	}

	public void setDimensionAccess(List<DimensionAccess> dimensionAccess) {
		this.dimensionAccess = dimensionAccess;
	}

	public Project getProject() {
		return getConnection() != null ? getConnection().getProject() : null;
	}

	public Connection getConnection() {
		return connection;
	}

	public void setConnection(Connection connection) {
		this.connection = connection;
	}

	public List<DynamicElement> getDynamicElements() {
		return dynamicElements;
	}

	public List<DynamicElement> getGlobalDynamicElements() {
		List<DynamicElement> result = new ArrayList<>();
		for (DynamicElement e : getDynamicElements()) {
			if (e.getView() == null) {
				result.add(e);
			}
		}
		return result;
	}

	public List<DynamicElement> getLocalDynamicElements(Long viewId) {
		List<DynamicElement> result = new ArrayList<>();
		for (DynamicElement e : getDynamicElements()) {
			if (e.getView() != null && e.getView().getId().equals(viewId)) {
				result.add(e);
			}
		}
		return result;
	}

	public Optional<DynamicElement> getDynamicElementById(Long id) {
		return getDynamicElements().stream().filter(d -> id.equals(d.getId())).findAny();
	}

	public void setDynamicElements(List<DynamicElement> dynamicElements) {
		this.dynamicElements = dynamicElements;
	}

	private Object getMetaDataObject(IDatabase database, IDimension dimension, String key) throws ComponentRuntimeException {
		DimensionMetadataUtil util = new DimensionMetadataUtil(database, dimension.getName());
		Map<String, Object> metaValues = util.getDimensionMetaValues();
		return metaValues.get(key);
	}

	private String getRestrictionAttribute(IDatabase database, IPortalRole role) throws ComponentRuntimeException {
		IDimension dimension = database.getDimensionByName(getName());
		Object t = getMetaDataObject(database, dimension, DimensionMetadataUtil.MetaKeys.MASTER.toString());
		if (t != null && StringUtils.countMatches(t.toString(), ":") == 1) {
			String[] parts = t.toString().split(":");
			if (Boolean.TRUE.equals(role.getUnrestricted())) {
				return parts[0];
			} else {
				return parts[1];
			}
		} else {
			if (Boolean.TRUE.equals(role.getUnrestricted())) {
				return "Mandant";
			} else {
				return "CompanyId";
			}
		}
	}

	private DimensionMetadataUtil.DimensionTypes getDimensionType(IDatabase database, IDimension dimension) throws ComponentRuntimeException {
		DimensionMetadataUtil.DimensionTypes dimType;
		Object t = getMetaDataObject(database, dimension, DimensionMetadataUtil.MetaKeys.TYPE.toString());
		if (t != null && !t.toString().isEmpty()) {
			dimType = DimensionMetadataUtil.DimensionTypes.valueOf(t.toString());
		} else {
			dimType = DimensionMetadataUtil.DimensionTypes.NORMAL;
		}
		return dimType;
	}

	private ITreeManager asTreeManager(IDimension dimension, AtomicLong idGenerator) {
		ITreeManager manager = new TreeManager(dimension.getName(), idGenerator);
		manager.addAttributes(dimension.getAttributes(), false);
		addInternalAttributes(dimension);
		return manager;
	}

	private List<IConsolidation> getAncestors(IDimension dimension, IElement element) {
		List<IConsolidation> result = new ArrayList<>();
		if (element.getParentCount() > 0) {
			for (IElement p : element.getParents()) {
				IElement e = dimension.getElementByName(p.getName());
				if (e != null) {
					result.addAll(getAncestors(dimension, e));
					result.add(new Consolidation(e, element, element.getWeight(e)));
				}
			}
		}
		return result;
	}

	private List<IElement> getLeaves(IDimension dimension, IElement element) {
		List<IElement> result = new ArrayList<>();
		if (element != null) {
			if (element.getChildCount() > 0) {
				for (IElement c : element.getChildren()) {
					result.addAll(getLeaves(dimension, c));
				}
			} else {
				result.add(element);
			}
		}
		return result;
	}

	public String getDynCacheKey() {
		return getConnection().getId() + ":" + getName();
	}

	private void addInternalAttributes(IDimension dimension) {
		if (isMeasuresDimension() && dimension.getAttributeByName(DimensionMetadataUtil.ATT_MEASUREFORMAT.getKey()) == null) {
			dimension.addAttribute(DimensionMetadataUtil.ATT_MEASUREFORMAT.getName(), ElementType.ELEMENT_STRING);
		}
		if (isTimeDimension() && dimension.getAttributeByName(DimensionMetadataUtil.ATT_TIMEINFO.getKey()) == null) {
			dimension.addAttribute(DimensionMetadataUtil.ATT_TIMEINFO.getName(), ElementType.ELEMENT_STRING);
		}
	}

	public IDimension getOlapDimension() throws ComponentRuntimeException {
		IDatabase database = getConnection().getDatabase();
		return database.getDimensionByName(this.getName());
	}

	/** Whether an access rule of one of the user's groups limits what the user sees of this dimension. */
	public boolean isRestrictedFor(ColibriUser user) {
		return getDimensionAccess().stream().anyMatch(da -> restricts(da, user));
	}

	/**
	 * A rule counts by the user's own groups (an API or MCP call's from its token), not the group's stored members: a user whose
	 * groups are not stored would otherwise get no restriction at all. A rule without conditions counts too: it allows nothing.
	 */
	private static boolean restricts(DimensionAccess da, ColibriUser user) {
		return da.getGroup() != null && user.isMemberOf(da.getGroup());
	}

	/** The dimension as the user may see it: the OLAP dimension itself, or the elements their access rules leave. */
	public IDimension visibleTo(ColibriUser user, IDimension dimension) throws ComponentRuntimeException {
		return isRestrictedFor(user) ? getRestrictedDimension(dimension, user, new AtomicLong(0L)) : dimension;
	}

	public IDimension getRestrictedDimension(ColibriUser user, AtomicLong idGenerator) throws ComponentRuntimeException {
		return getRestrictedDimension(getOlapDimension(), user, idGenerator);
	}

	public IDimension getRestrictedDimension(IDimension dimension, ColibriUser user, AtomicLong idGenerator) throws ComponentRuntimeException {
		List<ITreeManager> restrictedBranches = new ArrayList<>();
		for (DimensionAccess da : getDimensionAccess()) {
			if (restricts(da, user)) {
				try {
					restrictedBranches.add(da.getTree(dimension));
				} catch (ConfigurationException e) {
					throw new ComponentRuntimeException(e);
				}
			}
		}
		if (!restrictedBranches.isEmpty()) {
			ITreeManager overlay = asTreeManager(dimension, idGenerator);
			for (ITreeManager t : restrictedBranches) {
				for (IElement r : t.getRootElements()) {
					overlay.addSubtree(r, null);
				}
			}
			return overlay;
		} else {
			if (isMeasuresDimension() || isTimeDimension()) { // do an overlay for attributes
				ITreeManager overlay = TreeManagers.copyOf(dimension, dimension.getElementsSet(), idGenerator);
				addInternalAttributes(overlay);
				return overlay;
			}
		}
		return dimension;
	}

	private Collection<? extends IElement> getElementsByAttribute(IDimension manager, String attributeName, String value) {
		IAttribute attribute = manager.getAttributeByName(attributeName);
		if (attribute != null) {
			Set<IElement> set = new LinkedHashSet<>();
			for (IElement element : manager.getElementsByAttribute(manager.getAttributeByName(attributeName), value)) {
				set.addAll(manager.getDescendants(element, true));
			}
			return set;
		} else { // fallback to elementId if attribute does not exist
			IElement element = manager.getElementByName(value);
			if (element != null) {
				return manager.getDescendants(element, true);
			} else {
				return new ArrayList<>();
			}
		}
	}

	private void checkRestrictionEmpty(DimensionTypes dimType, ITreeManager overlay) {
		if (overlay.getElements().length == 0) {
			log.warn(dimType.name() + " restriction results in empty dimension: " + overlay.getName());
		}
	}

	private ITreeManager createCompanyRestricted(DimensionTypes dimTye, IDimension dimension, IDatabase database, IPortalRole role, AtomicLong idGenerator)
			throws ComponentRuntimeException {
		ITreeManager overlay = asTreeManager(dimension, idGenerator);
		for (String id : role.getUniqueExternalIds()) {
			Collection<? extends IElement> elements = getElementsByAttribute(dimension, getRestrictionAttribute(database, role), id);
			overlay.addElements(elements.toArray(new IElement[elements.size()]), true);
		}
		checkRestrictionEmpty(dimTye, overlay);
		return overlay;
	}

	private ITreeManager createCompanyDepRestricted(DimensionTypes dimTye, IDimension dimension, IDatabase database, IPortalRole role, AtomicLong idGenerator)
			throws ComponentRuntimeException {
		ITreeManager overlay = TreeManagers.copyOf(dimension, dimension.getElementsSet(), idGenerator); // add all by default and retain only matching to preserve order
		addInternalAttributes(overlay);
		overlay.setAutoCommit(false);
		Set<IElement> elements = new HashSet<>();
		for (String id : role.getUniqueExternalIds()) {
			Collection<? extends IElement> elementsPerAttValue = getElementsByAttribute(overlay, getRestrictionAttribute(database, role), id);
			for (IElement e : elementsPerAttValue) {
				elements.add(e);
				List<IConsolidation> ancestors = getAncestors(dimension, e); // consolidate up to root
				for (IConsolidation consolidation : ancestors) {
					if (consolidation.getParent() != null) {
						elements.add(consolidation.getParent());
					}
				}
			}
		}
		overlay.retainElements(elements.toArray(new IElement[elements.size()]));
		checkRestrictionEmpty(dimTye, overlay);
		return overlay;
	}

	private ITreeManager createTenantRestricted(DimensionTypes dimTye, IDimension dimension, IDatabase database, IPortalRole role, AtomicLong idGenerator)
			throws ComponentRuntimeException {
		ITreeManager overlay = asTreeManager(dimension, idGenerator);
		if (role.getVoucherTenant() != null) {
			IElement prodEl = dimension.getElementByName(role.getVoucherTenant());
			overlay.addSubtree(prodEl, new IConsolidation[0]);
		}
		checkRestrictionEmpty(dimTye, overlay);
		return overlay;
	}

	/**
	 * The dimension as {@code user} may see it, restricted for {@code role}: the portal group the calculation runs for (the
	 * browser tab's in the portal; security audit F4). Null for no portal group (KJUB, ETL, the client API): the KJUB access rules
	 * only. The dynamic elements in {@code cache} must have been calculated for the same role.
	 */
	public DynamicDimension getDynamicDimension(ColibriUser user, IPortalRole role, boolean foreground, DynamicElementCache cache, Long viewId)
			throws ComponentRuntimeException {
		long timestamp = System.currentTimeMillis();
		IDatabase database = getConnection().getDatabase();
		IDimension dimension = database.getDimensionByName(getName());
		// global dynamic elements
		if (cache == null) { // use local cache
			log.warn("No dynamic element cache provided. Performance loss expected.");
			cache = new DynamicElementCache();
		}
		cache.checkValid(database.getLastModified());
		String key = getDynCacheKey();
		AtomicLong idGenerator = new AtomicLong(0);
		boolean fixedMode = false;
		DimensionTypes dimType = getDimensionType(database, dimension);
		if (role != null && dimType != null && role.isRestricted()) {
			// a restricted group of a type without rules (anything but VA and VVK) must never get the raw dimension
			String typeRefused = com.proclos.colibriweb.olap.PortalCubeGuard.typeRefusal(role);
			if (typeRefused != null) {
				throw new ComponentRuntimeException(typeRefused);
			}
			if (StakeholderType.VA.equals(role.getType())) {
				switch (dimType) {
				case CUSTOMER: {
					dimension = createCompanyRestricted(dimType, dimension, database, role, idGenerator);
					fixedMode = true;
					break;
				}
				case BILLING: // fallthrough
				case CUSTOMERDEP: {
					dimension = createCompanyDepRestricted(dimType, dimension, database, role, idGenerator);
					fixedMode = true;
					break;
				}
				case TENANT: {
					if (!"*".equals(role.getVoucherTenant())) {
						dimension = createTenantRestricted(dimType, dimension, database, role, idGenerator);
						fixedMode = true;
						break;
					} // ELSE FALLTHROUGH to default!
				}
				default: {
					dimension = getRestrictedDimension(dimension, user, idGenerator);
					break;
				}
				}
			}
			if (StakeholderType.VVK.equals(role.getType())) {
				switch (dimType) {
				case SALES: {
					dimension = createCompanyRestricted(dimType, dimension, database, role, idGenerator);
					fixedMode = true;
					break;
				}
				case BILLING: {
					dimension = createCompanyDepRestricted(dimType, dimension, database, role, idGenerator);
					fixedMode = true;
					break;
				}
				default: {
					dimension = getRestrictedDimension(dimension, user, idGenerator);
					break;
				}
				}
			}
		} else {
			dimension = getRestrictedDimension(dimension, user, idGenerator);
		}

		DynamicsData data = cache.get(key, this, dimension);

		DynamicForrest dynamicForrest = new DynamicForrest(dimension, idGenerator, new ElementSelectionHandler());
		DynamicDimension w = new DynamicDimension(this, dimension);
		w.setDynamicForrest(dynamicForrest, false);

		boolean createCopy = isMeasuresDimension();
		for (IDynamicAccess mde : data.dynamics.keySet()) {
			dynamicForrest.addTreeManager(mde.getTreeName(), data.dynamics.get(mde), false, createCopy, mde.getId());
		}
		// local dynamic elements - only for view calculation - no reuse
		DynamicElementCalculator calculator = new DynamicElementCalculator();
		List<DynamicElement> localDynElements = getLocalDynamicElements(viewId);
		if (!localDynElements.isEmpty()) {
			Map<IDynamicAccess, CompletableFuture<ITreeManager>> dynamics = calculator.calculateDynamicElements(localDynElements, dimension, idGenerator);
			for (IDynamicAccess da : dynamics.keySet()) {
				dynamicForrest.addTreeManager(da.getTreeName(), dynamics.get(da), false, false, da.getId());
			}
		}

		for (ManagedAttribute ma : getSyntheticAttributes()) {
			if (Boolean.TRUE.equals(ma.getActive())) {
				SyntheticAttribute att = new SyntheticAttribute(ma.getId(), ma.getName(), ma.getValueList(), w.getDimension(),
						Boolean.TRUE.equals(ma.getMultiColumn()), ma.getDelimiter());
				if (att != null) {
					w.addSyntheticAttribute(att);
				}
			}
		}

		if (fixedMode) {
			if (!foreground && (DimensionTypes.CUSTOMER.equals(dimType) || DimensionTypes.SALES.equals(dimType))) { // fixed override as filter. Add systhetic all element
				for (IElement root : w.getDimension().getRootElements()) {
					ElementWrapper rootWrapper = new ElementWrapper();
					rootWrapper.setElement(root);
					w.getSelectionHandler().getSelectedElementObjects().add(rootWrapper);
				}
				if (!role.isTenantRestriction() || w.getDimension().getElementByName(role.getTenant()) == null) {
					Set<IElement> nodes = new LinkedHashSet<>();
					boolean multiComsolidated = w.getDimension().hasElementsWithMultipleParents();
					for (IElement root : w.getDimension().getRootElements()) {
						if (multiComsolidated) { // get all leaves to avoid multiple consolidation problems
							nodes.addAll(getLeaves(w.getDimension(), root));
						} else { // use existing consolidations
							nodes.add(root);
						}
					}
					IElement element = w.getDynamicForrest().addSyntheticElement("All Available",
							nodes.stream().map(e -> new NamedValue<Double>(e.getName(), 1.0)).collect(Collectors.toList()), true, false, ElementOperation.SUM,
							null);
					ITreeManager manager = w.getDynamicForrest().getTreeManager(element.getName());
					manager.setExpansion(ElementExpansion.FORCED);
					ElementWrapper wrapper = new ElementWrapper();
					wrapper.setElement(element);
					w.getSelectionHandler().getSelectedElementObjects().clear();
					w.getSelectionHandler().getSelectedElementObjects().add(0, wrapper);
					w.getSelectionHandler().setSelectedFilterElement(wrapper);
				} else {
					int index = w.getSelectionHandler().getElementIndex(w.getDimension().getElementByName(role.getTenant()));
					w.getSelectionHandler().setSelectedFilterElement(w.getSelectionHandler().getSelectedElementObject(index));
				}
				log.debug("Dimension '{}' selected elements ({}): {}", getName(), w.getSelectionHandler().getSelectedElementObjects().size(),
						w.getSelectionHandler().getSelectedElementObjects().stream().map(ew -> ew.getElement() != null ? ew.getElement().getName() : "null")
								.collect(Collectors.joining(", ")));
				w.getSelectionHandler().setExpandedSelection(null);
			}
		}
		log.debug("Calculated managed dimension " + getName() + " in " + (System.currentTimeMillis() - timestamp) + " ms");
		return w;
	}

	public IOLAPConnection getEtlConnection() throws ComponentRuntimeException {
		return getConnection().getEtlOlapConnection();
	}

	public com.proclos.joc.IConnection getOLAPConnection() throws ConfigurationException, ComponentRuntimeException {
		return getEtlConnection().open();
	}

	@UIDisplay(pos = 2, link = true, styleClass = "link", area = "left", width = "150px", searchable = true, display = "Name")
	public String getFriendlyName() {
		return friendlyName;
	}

	public void setFriendlyName(String friendlyName) {
		this.friendlyName = friendlyName;
	}

	public List<String> getAttributes() {
		List<String> ret = new ArrayList<>();
		IDatabase database;
		try {
			database = getConnection().getDatabase();
			if (database != null) {
				if (database.getDimensionByName(getName()) != null) {
					for (IAttribute att : database.getDimensionByName(getName()).getAttributes()) {
						ret.add(att.getName());
					}
				}
			}
			// TODO also add here Synthetic Attribute names once we have them as entities.
		} catch (Exception e) {
			log.warn("Attributes of the dimension not listed: " + Errors.describe(e), e);
		}
		return ret;
	}

	@Override
	public ManagedDimension copyOf() {
		return copyOf(new ManagedDimension());
	}

	@Override
	public <S extends ManagedDimension> S shallowCopyOf(S copy) {
		copy.setActive(this.getActive());
		copy.setConnection(this.getConnection());
		copy.setDescription(this.getDescription());
		copy.setFriendlyName(this.getFriendlyName());
		copy.setName(this.getName());
		copy.setSortOrder(this.getSortOrder());
		if (copy.isNew()) {
			copy.getDimensionAccess().clear();
			copy.getDimensionAccess().addAll(getDimensionAccess());
			copy.getDynamicElements().clear();
			copy.getDynamicElements().addAll(getDynamicElements());
			copy.getSyntheticAttributes().clear();
			copy.getSyntheticAttributes().addAll(getSyntheticAttributes());
		}
		return copy;
	}

	@Override
	public <S extends ManagedDimension> S copyOf(S copy) {
		copy = shallowCopyOf(copy);
		copy.getDimensionAccess().clear();
		for (DimensionAccess a : getDimensionAccess()) {
			DimensionAccess ca = a.copyOf();
			ca.setDimension(copy);
			copy.getDimensionAccess().add(ca);
		}
		copy.getDynamicElements().clear();
		for (DynamicElement e : getGlobalDynamicElements()) { // only copy global elements. local elements are handled by view
			DynamicElement ce = e.copyOf();
			ce.setDimension(copy);
			copy.getDynamicElements().add(ce);
		}
		copy.getSyntheticAttributes().clear();
		for (ManagedAttribute a : getSyntheticAttributes()) {
			ManagedAttribute ca = a.copyOf();
			ca.setDimension(copy);
			copy.getSyntheticAttributes().add(ca);
		}
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		Element element = new Element("dimension");
		element.setAttribute("name", getName());
		if (getFriendlyName() != null) {
			element.setAttribute("friendlyName", getFriendlyName());
		}
		if (getLabel() != null) {
			element.setAttribute("label", getLabel());
		}
		Element description = new Element("description");
		element.addContent(description);
		description.addContent(XMLUtil.cdata(getDescription()));
		Element accessRules = new Element("accessRules");
		element.addContent(accessRules);
		for (DimensionAccess a : getDimensionAccess()) {
			accessRules.addContent(a.toXml());
		}
		Element dynamicElements = new Element("dynamicElements");
		element.addContent(dynamicElements);
		for (DynamicElement e : getDynamicElements()) {
			dynamicElements.addContent(e.toXml());
		}
		Element syntheticAttributes = new Element("syntheticAttributes");
		element.addContent(syntheticAttributes);
		for (ManagedAttribute ma : getSyntheticAttributes()) {
			syntheticAttributes.addContent(ma.toXml());
		}
		return element;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		setName(element.getAttributeValue("name"));
		setFriendlyName(element.getAttributeValue("friendlyName"));
		setDescription(element.getChildText("description"));
		Element accessRules = element.getChild("accessRules");
		if (accessRules != null) {
			List<DimensionAccess> goneRules = new ArrayList<>(getDimensionAccess());
			for (Element a : accessRules.getChildren()) {
				DimensionAccess dimAccess = provide(getDimensionAccess(), a.getAttributeValue("name"), new DimensionAccess(), manager);
				dimAccess.setDimension(this);
				dimAccess.fromXml(a, manager);
				goneRules.remove(dimAccess);
			}
			// rules the file lacks are deleted (no orphan removal on the list; before 2026-10-21 they stayed), before the
			// dynamic elements below, which their element entries may name
			getDimensionAccess().removeAll(goneRules);
			for (DimensionAccess gone : goneRules) {
				manager.remove(gone);
			}
		}
		Element dynamicElements = element.getChild("dynamicElements");
		if (dynamicElements != null) {
			List<DynamicElement> globalElements = new ArrayList<>(getGlobalDynamicElements());
			for (Element a : dynamicElements.getChildren()) {
				Element view = a.getChild("view");
				if (view == null) { // import only global elements here.
					DynamicElement dynElement = provide(globalElements, a.getAttributeValue("name"), new DynamicElement(), manager);
					dynElement.setDimension(this);
					dynElement.fromXml(a, manager);
					getDynamicElements().add(dynElement);
					globalElements.remove(dynElement); // remove from list to keep track of elements that are not present any more
				}
			}
			// remove elements not present any more: the list has no orphan removal, so they are deleted as well (before
			// 2026-10-20 they stayed in the database and came back with the next load)
			getDynamicElements().removeAll(globalElements);
			for (DynamicElement gone : globalElements) {
				manager.remove(gone);
			}
		}
		Element syntheticAttributes = element.getChild("syntheticAttributes");
		if (syntheticAttributes != null) {
			List<ManagedAttribute> attributes = new ArrayList<>(getSyntheticAttributes());
			List<ManagedAttribute> goneAttributes = new ArrayList<>(getSyntheticAttributes());
			getSyntheticAttributes().clear();
			for (Element a : syntheticAttributes.getChildren()) {
				ManagedAttribute ma = provide(attributes, a.getAttributeValue("name"), new ManagedAttribute(), manager);
				ma.setDimension(this);
				ma.fromXml(a, manager);
				getSyntheticAttributes().add(ma);
				goneAttributes.remove(ma);
			}
			// attributes the file lacks are deleted (no orphan removal on the list; before 2026-10-21 they stayed)
			for (ManagedAttribute gone : goneAttributes) {
				manager.remove(gone);
			}
		}
	}

	/**
	 * A dimension the imported project file doesn't list (it only exists in this installation's OLAP database): its
	 * project content goes, so that a restore leaves what the file describes. The dimension itself stays, it mirrors
	 * the OLAP database. View-local elements belong to their views and are handled there.
	 */
	public void removeImportedContent(EntityManager manager) {
		for (DimensionAccess rule : new ArrayList<>(getDimensionAccess())) { // first: their element entries may name the elements
			getDimensionAccess().remove(rule);
			manager.remove(rule);
		}
		for (DynamicElement global : getGlobalDynamicElements()) {
			getDynamicElements().remove(global);
			manager.remove(global);
		}
		for (ManagedAttribute attribute : new ArrayList<>(getSyntheticAttributes())) {
			getSyntheticAttributes().remove(attribute);
			manager.remove(attribute);
		}
	}

	@Override
	@UIDisplay(pos = 3, link = true, styleClass = "link", area = "left", width = "200px", searchable = true, display = "Tech. Name")
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	public String getLabel() {
		return getFriendlyName();
	}

	@UIDisplay(pos = 9, area = "right", width = "70%", searchable = true, display = "Description", visible = true)
	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public Integer getSortOrder() {
		return sortOrder;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	public boolean isImmutable() {
		return immutable;
	}

	public void setImmutable(boolean immutable) {
		this.immutable = immutable;
	}

	@Override
	public int compareTo(ManagedDimension comp) {
		return getFriendlyName().compareToIgnoreCase(comp.getFriendlyName());
	}

	public ITreeManager checkMissingDynamics(IDatabase database) {
		IDimension dimension = database.getDimensionByName(getName());
		ITreeManager manager = new TreeManager(dimension);
		DynamicElementCalculator calculator = new DynamicElementCalculator();
		Map<IDynamicAccess, CompletableFuture<ITreeManager>> dynamics = calculator.calculateDynamicElements(getDynamicElements(), dimension, new AtomicLong(0));
		for (Future<ITreeManager> f : dynamics.values()) {
			try {
				ITreeManager d = f.get();
				manager.removeElements(d.getElements());
			} catch (ExecutionException ee) {
				log.error("Failed to calculate Dynamic Element: ", ee);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
			}
		}
		return manager;
	}

	public DimensionMetadataUtil.DimensionTypes getDimensionType() {
		if (dimType == null) {
			try {
				dimType = new DimensionMetadataUtil(getConnection().getDatabase(), getName()).getDimensionType();
			} catch (Exception e) {
				log.warn("Dimension type not read: " + Errors.describe(e), e);
			}
		}
		return dimType;
	}

	public boolean isTimeDimension() {
		return DimensionMetadataUtil.DimensionTypes.TIME.equals(getDimensionType());
	}

	/** A plan dimension: an actual element and writable plan variants (OLAP planning, {@code PlanDimension}). */
	public boolean isPlanDimension() {
		return DimensionMetadataUtil.DimensionTypes.PLAN.equals(getDimensionType());
	}

	public boolean isMeasuresDimension() {
		return DimensionMetadataUtil.DimensionTypes.MEASURE.equals(getDimensionType());
	}

	public boolean isCustomerDimension() {
		return DimensionMetadataUtil.DimensionTypes.CUSTOMER.equals(getDimensionType());
	}

	public boolean isCustomerDepDimension() {
		return DimensionMetadataUtil.DimensionTypes.CUSTOMERDEP.equals(getDimensionType());
	}

	public boolean isTenantDimension() {
		return DimensionMetadataUtil.DimensionTypes.TENANT.equals(getDimensionType());
	}

	public boolean isNormalDimension() {
		return DimensionMetadataUtil.DimensionTypes.NORMAL.equals(getDimensionType());
	}

	public CalendarExtractConfigurator getTimeConfigurator() {
		if (timeConfigurator == null && isTimeDimension()) {
			try {
				CalendarExtractConfigurator c = new CalendarExtractConfigurator();
				DimensionMetadataUtil util = new DimensionMetadataUtil(getConnection().getDatabase(), getName());
				Map<String, Object> metaValues = util.getDimensionMetaValues();
				Object t = metaValues.get(DimensionMetadataUtil.MetaKeys.INFO.toString());
				if (t != null && !t.toString().isEmpty()) {
					c.setXML(XMLUtil.stringTojdom(t.toString()), new ArrayList<>());
					c.configure();
					timeConfigurator = c;
				}
			} catch (Exception e) {
				log.warn("Time configuration of the dimension not read: " + Errors.describe(e), e);
			}
		}
		return timeConfigurator;
	}

	/**
	 * The rules of this time dimension's calendar ({@link CalendarModel}), from the configuration its load stored; null for
	 * a dimension that is no time dimension or has none.
	 */
	public CalendarModel getCalendar() {
		if (calendar == null && getTimeConfigurator() != null) {
			try {
				calendar = CalendarModel.of(getTimeConfigurator());
			} catch (Exception e) {
				log.warn("Time configuration of the dimension " + getName() + " not read: " + Errors.describe(e), e);
			}
		}
		return calendar;
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2: {
			Hibernate.initialize(getProject());
			if (getConnection() != null) {
				Hibernate.initialize(getConnection());
				Hibernate.initialize(getConnection().getProject());
				Hibernate.initialize(getConnection().getComponentXML());
			}
			for (DynamicElement de : getDynamicElements()) {
				Hibernate.initialize(de);
			}
			for (DimensionAccess da : getDimensionAccess()) {
				Hibernate.initialize(da);
				if (da.getGroup() != null) {
					for (ColibriUser u : da.getGroup().getUsers()) {
						Hibernate.initialize(u);
					}
				}
			}
			for (ManagedAttribute ma : getSyntheticAttributes()) {
				Hibernate.initialize(ma);
			}
		}
		case 1:
		case 0:
		default:
			break;
		}
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		return getConnection().getAllowedUsers();
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return getConnection() != null && getConnection().isAllowed(user);
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		if (context != null && context.getConnection() != null) {
			this.setConnection(context.getConnection());
		}
	}

	@UIDisplay(pos = 5, area = "center", width = "25px", searchable = false, display = "#SA", visible = true, style = "text-align:right;")
	public Integer getSACount() {
		return getSyntheticAttributes().size();
	}

	@UIDisplay(pos = 6, area = "center", width = "25px", searchable = false, display = "#DA", visible = true, style = "text-align:right;")
	public Integer getDAcount() {
		return getDimensionAccess().size();
	}

	@UIDisplay(pos = 7, area = "center", width = "25px", searchable = false, display = "#DE", visible = true, style = "text-align:right;")
	public Integer getDECount() {
		return Long.valueOf(getDynamicElements().stream().filter(de -> de.getView() == null).count()).intValue();
	}

	@UIDisplay(pos = 1, area = "left", width = "10px", searchable = false, display = "-", visible = true, type = "icon")
	public String getIcon() {
		if (isTimeDimension()) {
			return "calendar_month";
		}
		if (isMeasuresDimension()) {
			return "functions";
		}
		if (isCustomerDimension()) {
			return "group";
		}
		if (isTenantDimension()) {
			return "diversity_3";
		}
		if (isCustomerDepDimension()) {
			return "sell";
		}
		if (isPlanDimension()) {
			return "edit_note";
		}
		return null;
	}

	public String getDisplayType() {
		if (isTimeDimension()) {
			return "Time";
		}
		if (isMeasuresDimension()) {
			return "Measures";
		}
		if (isCustomerDimension()) {
			return "Customer";
		}
		if (isTenantDimension()) {
			return "Tenent";
		}
		if (isCustomerDepDimension()) {
			return "Product";
		}
		if (isPlanDimension()) {
			return "Plan";
		}
		return "Normal";
	}

}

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

import jakarta.persistence.Column;
import com.proclos.colibriweb.tags.ITaggable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Hibernate;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.DynamicElementChanges;
import com.proclos.colibriweb.olap.DynamicForrest;
import com.proclos.colibriweb.olap.ElementSelectionHandler;
import com.proclos.colibriweb.olap.Formula;
import com.proclos.colibriweb.olap.OlapTimeUtil;
import com.proclos.colibriweb.olap.RankingDefinition;
import com.proclos.colibriweb.olap.RankingTrees;
import com.proclos.colibriweb.olap.TimeCompareElement;
import com.proclos.colibriweb.util.UIMessageBuffer;
import com.proclos.colibriweb.util.calendar.CalendarEdit;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PostLoad;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "dynamicelement_view_id_idx", columnList = "view_id"), @Index(name = "dynamicelement_dimension_id_idx", columnList = "dimension_id") }) // foreign keys: deletes and lookups without a full scan
@EntityListeners(DynamicElementChanges.class) // cross-session cache invalidation
@Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
public class DynamicElement extends DimensionMeta implements ICopyable<DynamicElement>, IDynamicAccess, Comparable<DynamicElement>, ITransferableEntity, ITaggable {

	/**
	 * 
	 */
	private static final long serialVersionUID = 709323764992064295L;

	private static final Logger log = LogManager.getLogger(DynamicElement.class);

	private String name;
	/** The tag ({@link ITaggable}, one at most), in the column of the former, never used label. */
	@Column(name = "label")
	private String tags;
	private String description;
	@OneToMany(fetch = FetchType.EAGER, cascade = CascadeType.ALL, mappedBy = "element", orphanRemoval = true)
	// rules without a sort order (imported before 2026-11-05) in their import order, not the database's
	@OrderBy("sortOrder asc, id asc")
	@Fetch(FetchMode.SUBSELECT)
	private List<ElementAccess> elementFilters = new ArrayList<>();
	private Boolean visible = true;
	private Integer levelOpen = 0;
	private String orderProperty;
	private Boolean orderMode;
	@Enumerated(EnumType.STRING)
	private ElementExpansion expansion = ElementExpansion.FLEXIBLE;
	@Enumerated(EnumType.STRING)
	private IElement.ElementOperation operation;
	@Transient
	private List<IElement.ElementOperation> operationValues;
	@ManyToOne(fetch = FetchType.LAZY)
	private View view;
	@Transient
	private String prefix;
	private Boolean showSingleRoot = false;
	private Boolean calcConsolidates = false;
	@Transient
	private UIMessageBuffer messageBuffer = new UIMessageBuffer();
	@Transient
	private String origName;

	@Override
	@UIDisplay(pos = 1, area = "left", display = "Dynamic Element", searchable = true, visible = true, width = "40%")
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	@Override
	@UIDisplay(pos = 99, display = "Description", width = "50%", visible = false, area = "right")
	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	@Override
	public List<ElementAccess> getElementFilters() {
		return elementFilters;
	}

	public void setElementFilters(List<ElementAccess> elementFilters) {
		this.elementFilters = elementFilters;
	}

	@Override
	public DynamicElement copyOf() {
		return copyOf(new DynamicElement());
	}

	@Override
	public <S extends DynamicElement> S copyOf(S copy) {
		copy.setType(this.getType());
		copy.setScript(this.getScript());
		copy.setActive(this.getActive());
		copy.setDescription(this.getDescription());
		copy.setTags(this.getTags());
		copy.setVisible(this.getVisible());
		copy.setDimension(this.getDimension());
		copy.setName(this.getName());
		copy.setVisible(this.getVisible());
		copy.setOperation(this.getOperation());
		copy.setCalcConsolidates(this.getCalcConsolidates());
		copy.setOrderMode(this.getOrderMode());
		copy.setOrderProperty(this.getOrderProperty());
		copy.setLevelOpen(this.getLevelOpen());
		copy.getElementFilters().clear();
		for (ElementAccess a : getElementFilters()) {
			ElementAccess ca = a.copyOf();
			ca.setElement(copy);
			copy.getElementFilters().add(ca);
		}
		copy.setView(getView());
		copy.setExpansion(this.getExpansion());
		copy.setShowSingleRoot(this.getShowSingleRoot());
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		Element dynamicElement = new Element("dynamicElement");
		setXMLAttribute(dynamicElement, "name", getName());
		setXMLAttribute(dynamicElement, "visible", String.valueOf(getVisible()));
		setXMLAttribute(dynamicElement, "open", getExpansion().toString());
		setXMLAttribute(dynamicElement, "operation", getOperation().toString());
		setXMLAttribute(dynamicElement, "calcConsolidates", String.valueOf(Boolean.TRUE.equals(getCalcConsolidates())));
		setXMLAttribute(dynamicElement, "levelOpen", String.valueOf(getLevelOpen()));
		setXMLAttribute(dynamicElement, "orderProperty", getOrderProperty());
		setXMLAttribute(dynamicElement, "orderMode", String.valueOf(Boolean.TRUE.equals(getOrderMode())));
		setXMLAttribute(dynamicElement, "type", getType().toString());
		if (Boolean.FALSE.equals(getActive())) {
			setXMLAttribute(dynamicElement, "active", "false"); // only a switched off one is marked
		}
		if (Boolean.TRUE.equals(getShowSingleRoot())) {
			setXMLAttribute(dynamicElement, "showSingleRoot", "true");
		}
		setXMLAttribute(dynamicElement, "dimension", getDimension().getName());
		if (getView() != null) {
			// also for a view without a name (older dashboards' filter views): without the entry the import took the
			// element for a global one and created it once more per restore
			createXMLElement("view", getView().getName() != null ? getView().getName() : "", dynamicElement);
		}
		createXMLElement("description", getDescription(), dynamicElement);
		if (getTags() != null) {
			dynamicElement.setAttribute("tags", getTags());
		}
		createXMLElement("script", getScript(), dynamicElement);
		Element filters = new Element("filters");
		dynamicElement.addContent(filters);
		for (ElementAccess ea : getElementFilters()) {
			filters.addContent(ea.toXml());
		}
		return dynamicElement;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		setType(DynamicType.valueOf(element.getAttributeValue("type", DynamicType.FILTER.toString())));
		setName(element.getAttributeValue("name"));
		setScript(element.getChildText("script"));
		setDescription(element.getChildText("description"));
		setTags(element.getAttributeValue("tags"));
		setVisible(Boolean.valueOf(element.getAttributeValue("visible", "true")));
		String expansion = element.getAttributeValue("open", ElementExpansion.FLEXIBLE.toString());
		// backwards compatibility
		if (expansion.equalsIgnoreCase("true")) {
			expansion = ElementExpansion.FORCED.toString();
		}
		if (expansion.equalsIgnoreCase("false")) {
			expansion = ElementExpansion.FLEXIBLE.toString();
		}
		setExpansion(ElementExpansion.valueOf(expansion));
		setOperation(IElement.ElementOperation.valueOf(element.getAttributeValue("operation", IElement.ElementOperation.SUM.toString())));
		setCalcConsolidates(Boolean.valueOf(element.getAttributeValue("calcConsolidates")));
		setActive(!"false".equals(element.getAttributeValue("active")));
		setShowSingleRoot(Boolean.valueOf(element.getAttributeValue("showSingleRoot")));
		setLevelOpen(Integer.parseInt(element.getAttributeValue("levelOpen", "0")));
		setOrderProperty(element.getAttributeValue("orderProperty"));
		setOrderMode(Boolean.valueOf(element.getAttributeValue("orderMode", "false")));
		Element filters = element.getChild("filters");
		getElementFilters().stream().forEach(f -> manager.remove(f));
		getElementFilters().clear(); // we have no name on filters, so we have to remove and recreate them
		if (filters != null) {
			int position = 0;
			for (Element f : filters.getChildren()) {
				ElementAccess ea = new ElementAccess();
				manager.persist(ea);
				ea.setElement(this);
				getElementFilters().add(ea);
				ea.fromXml(f, manager);
				ea.setSortOrder(position++); // the rules apply in order (a deny before an accept removes nothing): keep the file's
			}
		}
	}

	@Override
	@UIDisplay(pos = 81, area = "center", width = "30px", searchable = false, display = "V", type = "checkbox")
	public Boolean getVisible() {
		return !Boolean.FALSE.equals(visible);
	}

	@Override
	public void setVisible(Boolean visible) {
		this.visible = visible;
	}

	public void toggleVisible() {
		visible = !visible;
	}

	@Override
	public boolean hasVisibility() {
		return true;
	}

	public boolean isScriptType() {
		if (DynamicType.EXPLICIT.equals(getType()) && (IElement.ElementOperation.SCRIPT.equals(getOperation()))) {
			return true;
		}
		return false;
	}

	/** What is wrong with the formula of an element with the operation SCRIPT; null when nothing is, or for another element. */
	public String formulaProblem() {
		return isScriptType() ? Formula.problem(getScript(), getElementFilters().stream().map(ElementAccess::getValue).filter(Objects::nonNull).toList()) : null;
	}

	@Override
	@UIDisplay(pos = 82, area = "center", width = "30px", searchable = true, display = "O")
	public Integer getLevelOpen() {
		return levelOpen != null ? levelOpen : 0;
	}

	public void setLevelOpen(Integer levelOpen) {
		this.levelOpen = levelOpen;
	}

	@Override
	public String getOrderProperty() {
		return orderProperty;
	}

	public void setOrderProperty(String orderProperty) {
		this.orderProperty = orderProperty;
	}

	@Override
	public Boolean getOrderMode() {
		return orderMode;
	}

	public void setOrderMode(Boolean orderMode) {
		this.orderMode = orderMode;
	}

	@Override
	public ITreeManager getTree(IDimension dimension, AtomicLong idGenerator) {
		log.debug("Starting calculation of element " + getName() + " of dimension " + dimension.getName());
		long timestamp = System.currentTimeMillis();
		ITreeManager manager = null;
		switch (getType()) {
			case TIME: {
				// dimension type may have been changed
				if (DimensionMetadataUtil.DimensionTypes.TIME.equals(getDimension().getDimensionType()) && getElementFilters().size() == 0
						&& !StringUtils.isAllBlank(getScript())) {
					try {
						DynamicForrest synUtil = new DynamicForrest(dimension, idGenerator, new ElementSelectionHandler());
						synUtil.setPrefix(getPrefix());
						OlapTimeUtil timeUtil = new OlapTimeUtil(this.getDimension(), synUtil, null, getOperation());
						timeUtil.setMessageBuffer(getMessageBuffer());
						timeUtil.setExtName(getName()); // names the element in a warning about its stored span
						CalendarEdit ce = CalendarEdit.fromScript(timeUtil, getScript());
						ce.applyChanges();
						timeUtil.setExtName(getTreeName());
						ITreeElement element = timeUtil.createTimeElement();
						if (element != null) {
							element.setOperation(getOperation());
							element.setVisible(getVisible());
							manager = synUtil.getTreeManager(getTreeName());
							manager.setCompleteDimension(manager.getDimensionInfo().getNumberOfElements() == dimension.getDimensionInfo().getNumberOfElements());
						}
					} catch (Exception e1) {
						throw new RuntimeException(e1);
					}
				}
				if (manager == null) {
					manager = new TreeManager(getName(), idGenerator);
					manager.setType(DimensionType.DIMENSION_DYNAMIC);
				}
				break;
			}
			case COMPOSITION: // fallthrough
			case ALL_THE_REST: // fallthrough
			case EXPLICIT: {
				DynamicForrest synUtil = new DynamicForrest(dimension, idGenerator, new ElementSelectionHandler());
				synUtil.setPrefix(getPrefix());
				List<INamedValue<Double>> children = new ArrayList<>();
				for (ElementAccess ea : getElementFilters()) {
					children.add(new NamedValue<Double>(ea.getValue(), ea.getWeight() != null ? ea.getWeight() : 1.0));
				}
				ITreeElement synElement = synUtil.addSyntheticElement(getTreeName(), children, getVisible(), false, getOperation(), getScript());
				synElement.setOperation(getOperation());
				synElement.setVisible(getVisible());
				manager = synUtil.getTreeManager(synElement.getName());
				manager.setCompleteDimension(manager.getDimensionInfo().getNumberOfElements() == dimension.getDimensionInfo().getNumberOfElements());
				break;
			}
			case RANKING: {
				// only the definition: the members come per calculation from the data (RankingResolver)
				manager = RankingTrees.definition(getTreeName(), RankingDefinition.parse(getScript()), getScript(), dimension, idGenerator);
				ITreeElement root = manager.getElement(getTreeName());
				root.setVisible(getVisible());
				manager.setOpenLevelsCount(getLevelOpen() != null ? getLevelOpen() : Integer.MAX_VALUE);
				manager.setExpansion(getExpansion());
				manager.setId(getId());
				return manager; // its own type (DIMENSION_DYNAMIC_CONSOLIDATES) and order: not sorted, no calcConsolidates
			}
			case TIMECOMPARE: // fallthrough
			default: {
				manager = super.getTree(dimension, idGenerator);
				manager.setCompleteDimension(manager.getDimensionInfo().getNumberOfElements() == dimension.getDimensionInfo().getNumberOfElements());
				manager.rename(getTreeName());
				ITreeElement[] roots = manager.getRootElements();
				String dynElementName = getTreeName();
				Map<IElement, Double> weights = new HashMap<>();
				if (!Boolean.TRUE.equals(getShowSingleRoot())) {
					if (roots.length == 1 && roots[0].getChildCount() > 0) { // single root element with children -> rename
						ITreeElement dynElement = manager.getRootElements()[0];
						manager.setSubstitutedRoot(dynElement);
						for (IElement c : dynElement.getChildren()) {
							weights.put(c, c.getWeight(dynElement));
						}
						manager.removeElements(new IElement[] { dynElement });
						roots = manager.getRootElements();
					}
				}
				// multiple root elements or root element with no child -> create new root node
				ITreeElement dynElement = manager.addBaseElement(dynElementName,
						DynamicType.TIMECOMPARE.equals(getType()) ? ElementType.ELEMENT_DYNAMIC_TIME_COMPARISON : ElementType.ELEMENT_DYNAMIC);
				manager.setAutoCommit(false);
				for (ITreeElement e : roots) {
					manager.addConsolidation(dynElement, e, weights.get(e) != null ? weights.get(e) : 1.0);
				}
				manager.commitConsolidations();
				manager.setAutoCommit(true);
				dynElement.setOperation(getOperation());
				dynElement.setVisible(getVisible());
				dynElement.setScript(getScript());
				if (TimeCompareElement.isPrognosis(getScript())) {
					manager = new TreeManager(manager);
					dynElement = TimeCompareElement.transformPrognosis(manager, dimension);
				}
				break;
			}
		}
		if (!Boolean.TRUE.equals(getCalcConsolidates())) {
			manager.setType(DimensionType.DIMENSION_DYNAMIC);
		} else {
			manager.setType(DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES);
			for (ITreeElement e : manager.getElements()) { // set dynamic element type info on consolidates
				if (e.getChildCount() > 0) {
					e.setValue(ElementType.ELEMENT_DYNAMIC);
					e.setOperation(getOperation());
				}
			}
		}
		sort(manager);
		manager.setOpenLevelsCount(getLevelOpen() != null ? getLevelOpen() : Integer.MAX_VALUE);
		manager.setExpansion(getExpansion());
		manager.setId(getId());
		long duration = System.currentTimeMillis() - timestamp;
		if (duration > 1000) {
			log.warn("Calculation of element " + getName() + " of dimension " + dimension.getName() + " took " + duration + " ms");
		} else {
			log.debug("Calculation of element " + getName() + " of dimension " + dimension.getName() + " took " + duration + " ms");
		}
		return manager;
	}

	@Override
	public int compareTo(DynamicElement comp) {
		return getName().compareToIgnoreCase(comp.getName());
	}

	@Override
	@UIDisplay(pos = 83, area = "center", width = "50px", searchable = true, display = "Op")
	public IElement.ElementOperation getOperation() {
		return operation == null ? IElement.ElementOperation.SUM : operation;
	}

	public void setOperation(IElement.ElementOperation operation) {
		this.operation = operation;
	}

	@Override
	public Boolean getCalcConsolidates() {
		return calcConsolidates;
	}

	@Override
	public void setCalcConsolidates(Boolean calcConsolidates) {
		this.calcConsolidates = calcConsolidates;
	}

	public List<IElement.ElementOperation> getAvailableOperations() {
		{ // anew each time: the list depends on the type, which the panel changes (it was kept from the first type)
			operationValues = new ArrayList<>(Arrays.asList(IElement.ElementOperation.values()));

			// --- feature #830 ---------------------------------
			if (!DynamicType.EXPLICIT.equals(getType())) {
				operationValues.remove(ElementOperation.SCRIPT);
			}
			if (DynamicType.RANKING.equals(getType())) {
				operationValues.retainAll(List.of(ElementOperation.SUM)); // its root and classes sum their members
			}
			// --------------------------------------------------

			operationValues.remove(ElementOperation.LEAVES);
		}
		return operationValues;
	}

	public View getView() {
		return view;
	}

	public void setView(View view) {
		this.view = view;
	}

	// --- feature #830 ---------------------------------
	@Override
	public void setType(DynamicType type) {
		super.setType(type);
		operationValues = null;
		setOperation(null);
	}
	// --------------------------------------------------

	public String getPrefix() {
		if (prefix == null) {
			if (getView() != null) {
				return DimensionMetadataUtil.SYNPREFIX;
			}
			return DimensionMetadataUtil.DYNPREFIX;
		}
		return prefix;
	}

	public void setPrefix(String prefix) {
		this.prefix = prefix;
	}

	@Override
	public String getTreeName() {
		if (getName() != null) {
			return getPrefix() + getName().trim();
		} else {
			return getPrefix() + "!Unnamed!";
		}
	}

	public String getOldTreeName() {
		if (origName != null) {
			return getPrefix() + origName.trim();
		} else {
			return getPrefix() + "!Unnamed!";
		}
	}

	public Boolean getShowSingleRoot() {
		return showSingleRoot;
	}

	public void setShowSingleRoot(Boolean showSingleRoot) {
		this.showSingleRoot = showSingleRoot;
	}

	@Override
	public boolean isLocal() {
		return getView() != null;
	}

	@Override
	@UIDisplay(pos = 84, area = "center", width = "70px", searchable = true, display = "Exp")
	public ElementExpansion getExpansion() {
		return expansion;
	}

	@Override
	public void setExpansion(ElementExpansion expansion) {
		this.expansion = expansion;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		if (getView() == null) {
			return super.getAllowedUsers();
		} else {
			Set<ColibriUser> withViewPermissions = new HashSet<ColibriUser>();
			withViewPermissions.addAll(super.getAllowedUsers());
			withViewPermissions.addAll(getView().getAllowedUsers());
			return withViewPermissions;
		}
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return super.isAllowed(user) || (getView() != null && getView().isAllowed(user));
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		if (context != null && context.getDimension() != null) {
			this.setDimension(context.getDimension());
		}
	}

	@Override
	public String getLabel() {
		return getName();
	}

	@Override
	@UIDisplay(pos = 9, display = "Tag", type = "tags", searchable = true, area = "right", width = "15%")
	public String getTags() {
		return tags;
	}

	@Override
	public void setTags(String tags) {
		this.tags = tags;
	}

	@Override
	public boolean isSingleTag() {
		return true;
	}

	@Override
	public ColibriGroup getGroup() {
		return null;
	}

	public UIMessageBuffer getMessageBuffer() {
		return messageBuffer;
	}

	@Override
	protected void initializeEntity(int level) {
		switch (level) {
			case 2: {
				getDimension().initialize(level);
				Hibernate.initialize(getView());
			}
			case 1:
			case 0:
			default:
				break;
		}
	}

	@PostLoad
	public void postLoad() {
		setOrigName(getName());
	}

	public String getOrigName() {
		return origName;
	}

	public void setOrigName(String origName) {
		this.origName = origName;
	}

}

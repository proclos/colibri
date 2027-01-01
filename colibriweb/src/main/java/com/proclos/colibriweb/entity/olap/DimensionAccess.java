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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.hibernate.Hibernate;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.etl.core.node.tree.TreeManagers;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement.ElementOperation;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Transient;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "dimensionaccess_dimension_id_idx", columnList = "dimension_id") }) // foreign keys: deletes and lookups without a full scan
@Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
public class DimensionAccess extends DimensionMeta implements ICopyable<DimensionAccess>, IDynamicAccess, Comparable<DimensionAccess>, ITransferableEntity {

	/**
	 * 
	 */
	private static final long serialVersionUID = -5039671929102350092L;

	private String name;
	private String label;
	private String description;
	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriGroup group;
	@OneToMany(fetch = FetchType.EAGER, cascade = CascadeType.ALL, mappedBy = "dimension", orphanRemoval = true)
	// rules without a sort order (imported before 2026-11-05) in their import order, not the database's
	@OrderBy("sortOrder asc, id asc")
	@Fetch(FetchMode.SUBSELECT)
	private List<ElementAccess> elementFilters = new ArrayList<>();

	@Override
	public ColibriGroup getGroup() {
		return group;
	}

	@UIDisplay(pos = 80, display = "Group", area = "right", width = "100px", searchable = false)
	public String getGroupName() {
		return group != null ? group.getName() : null;
	}

	public void setGroup(ColibriGroup group) {
		this.group = group;
	}

	@Override
	public List<ElementAccess> getElementFilters() {
		return elementFilters;
	}

	public void setElementFilters(List<ElementAccess> elementFilters) {
		this.elementFilters = elementFilters;
	}

	/**
	 * The elements the rule allows. A rule without a working condition (no rows, all switched off or without a value) allows
	 * none: an unfinished rule must not open the dimension to its group. (A dynamic element without conditions has all elements.)
	 */
	@Override
	public ITreeManager getTree(IDimension dimension, AtomicLong idGenerator) {
		return hasEffectiveFilter() ? super.getTree(dimension, idGenerator) : TreeManagers.copyOf(dimension, Set.of(), idGenerator);
	}

	@Override
	@UIDisplay(pos = 1, area = "left", width = "40%", searchable = true, display = "Dynamic Access")
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	@Override
	@UIDisplay(pos = 99, area = "right", width = "40%", searchable = true)
	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	@Override
	public DimensionAccess copyOf() {
		return copyOf(new DimensionAccess());
	}

	@Override
	public <S extends DimensionAccess> S copyOf(S copy) {
		copy.setType(this.getType());
		copy.setScript(this.getScript());
		copy.setActive(this.getActive());
		copy.setDescription(this.getDescription());
		copy.setDimension(this.getDimension());
		copy.setGroup(this.getGroup());
		copy.setName(this.getName());
		copy.getElementFilters().clear();
		for (ElementAccess e : getElementFilters()) {
			ElementAccess ce = e.copyOf();
			ce.setDimension(copy); // pointing at the original, the copy restricted nothing after the next load
			copy.getElementFilters().add(ce);
		}
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		Element accessRule = new Element("accessRule");
		accessRule.setAttribute("name", getName());
		if (getGroup() != null) {
			accessRule.setAttribute("group", getGroup().getName());
		}
		Element description = new Element("description");
		accessRule.addContent(description);
		description.addContent(XMLUtil.cdata(getDescription()));
		Element filters = new Element("filters");
		accessRule.addContent(filters);
		for (ElementAccess ea : getElementFilters()) {
			filters.addContent(ea.toXml());
		}
		return accessRule;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		setName(element.getAttributeValue("name"));
		setDescription(element.getChildText("description"));
		Element filters = element.getChild("filters");
		getElementFilters().clear(); // we have no name on element filters. so we have to remove and recreate them
		if (filters != null) {
			int position = 0;
			for (Element f : filters.getChildren()) {
				ElementAccess ea = new ElementAccess();
				manager.persist(ea);
				ea.setDimension(this);
				getElementFilters().add(ea);
				ea.fromXml(f, manager);
				ea.setSortOrder(position++); // the rules apply in order (a deny before an accept removes nothing): keep the file's
			}
		}
		String group = element.getAttributeValue("group");
		if (group != null) {
			TypedQuery<ColibriGroup> groupQuery = manager.createQuery("from ColibriGroup", ColibriGroup.class);
			groupQuery.setFlushMode(FlushModeType.COMMIT);
			ColibriGroup g = find(groupQuery.getResultList(), group);
			if (g == null) { // create group on the fly
				g = new ColibriGroup();
				g.setName(element.getAttributeValue("group"));
				manager.persist(g);
				manager.flush();
			}
			g.setActive(true);
			setGroup(g);
		}
	}

	@Override
	public boolean hasVisibility() {
		return false;
	}

	@Override
	@Transient
	public int compareTo(DimensionAccess comp) {
		return getName().compareToIgnoreCase(comp.getName());
	}

	@Override
	@Transient
	public String getTreeName() {
		return getName();
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		if (context != null && context.getDimension() != null) {
			this.setDimension(context.getDimension());
		}
	}

	@Override
	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	@Override
	public Boolean getVisible() {
		return true;
	}

	@Override
	public void setVisible(Boolean visible) {
	}

	@Override
	public ElementOperation getOperation() {
		return ElementOperation.SUM;
	}

	@Override
	public String getOrderProperty() {
		return null;
	}

	@Override
	public Boolean getOrderMode() {
		return null;
	}

	@Override
	public Integer getLevelOpen() {
		return 0;
	}

	@Override
	public boolean isLocal() {
		return false;
	}

	@Override
	public ElementExpansion getExpansion() {
		return ElementExpansion.RESTRICTED;
	}

	@Override
	public void setExpansion(ElementExpansion expansion) {
	}

	@Override
	public Boolean getCalcConsolidates() {
		return false;
	}

	@Override
	public void setCalcConsolidates(Boolean calcConsolidates) {
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
			case 2: {
				Hibernate.initialize(getGroup());
			}
			case 1:
			case 0:
			default:

				break;
		}
	}

}

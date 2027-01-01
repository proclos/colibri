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
import java.util.Objects;

import org.hibernate.annotations.Formula;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.modules.HibernateUtil;

import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Transient;

@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "dType", discriminatorType = DiscriminatorType.INTEGER)
@DiscriminatorValue(ComponentTypes.VIEW_Value)
public class View extends Layout implements ICopyable<View> {

	/**
	 * 
	 */
	private static final long serialVersionUID = 73605234846584769L;
	@Transient
	private List<DynamicElement> dynamicElements;

	@ManyToOne(fetch = FetchType.LAZY)
	private Connection connection;
	@Formula("(select c.name from Component c where c.id = connection_id)")
	private String connectionName;

	public View() {
		setdType(ComponentTypes.VIEW);
	}

	@Override
	public Connection getConnection() {
		return connection;
	}

	@Override
	public void setConnection(Connection connection) {
		this.connection = connection;
	}

	@UIDisplay(pos = 95, display = "Connection", visible = true, width = "150px", area = "right")
	public String getConnectionName() {
		return connectionName != null ? connectionName : (getConnection() != null ? getConnection().getName() : null);
	}

	public void setConnectionName(String connectionName) {
		this.connectionName = connectionName;
	}

	/**
	 * 
	 */

	@Override
	public View copyOf() {
		return copyOf(new View());
	}

	@Override
	public <S extends View> S shallowCopyOf(S copy) {
		copy = copyOf(copy);
		if (copy.isNew()) {
			copy.getDynamicElements().clear();
			copy.getDynamicElements().addAll(getDynamicElements());
		}
		return copy;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		super.fromXml(element, manager);
		Element dynamicElements = element.getChild("dynamicElements");
		if (dynamicElements == null) {
			dynamicElements = new Element("dynamicElements"); // the export leaves the section out when there are none
		}
		if (getConnection().getId() != null) {
			List<DynamicElement> existingElements = new ArrayList<>(getDynamicElements());
			// an element is matched by name within its dimension, and once: a View may have elements of the same name in
			// two dimensions, and matching by name alone moved one of them into the other's dimension
			List<DynamicElement> unmatched = new ArrayList<>(existingElements);
			this.dynamicElements = new ArrayList<>(); // now locally managed
			for (Element a : dynamicElements.getChildren()) {
				String dimension = a.getAttributeValue("dimension");
				ManagedDimension d = find(getConnection().getDimensions(), dimension);
				if (d != null) {
					List<DynamicElement> candidates = new ArrayList<>(unmatched.stream().filter(e -> d.equals(e.getDimension())).toList());
					DynamicElement dynElement = provide(candidates, a.getAttributeValue("name"), new DynamicElement(), manager);
					unmatched.remove(dynElement);
					dynElement.setDimension(d);
					dynElement.fromXml(a, manager);
					dynElement.setView(this);
					getDynamicElements().add(dynElement);
					if (dynElement.getModificationDate() == null) {// newly created
						d.getDynamicElements().add(dynElement);
					}
				}
			}
			// calculate removal
			existingElements.removeAll(getDynamicElements());
			for (DynamicElement de : existingElements) {
				de.getDimension().getDynamicElements().remove(de);
				// the dimension's list has no orphan removal: without this the element stayed, linked to the view
				manager.remove(de);
			}
		}
	}

	@Override
	public Element toXml() throws ExportException {
		Element result = super.toXml();
		result.removeChildren("dynamicElements"); // of an import, see Layout.toXml
		if (!getDynamicElements().isEmpty()) {
			Element dynamicElements = new Element("dynamicElements");
			result.addContent(dynamicElements);
			for (DynamicElement d : getDynamicElements()) {
				Element dynElement = d.toXml();
				dynamicElements.addContent(dynElement);
			}
		}
		return result;
	}

	@Override
	public <S extends View> S copyOf(S copy) {
		copy = super.copyOf(copy);
		copy.getDynamicElements().clear();
		for (DynamicElement de : getDynamicElements()) {
			DynamicElement cde = de.copyOf();
			cde.setView(copy);
			copy.getDynamicElements().add(cde);
		}
		return copy;
	}

	public List<DynamicElement> getDynamicElements() {
		if (dynamicElements == null) {
			dynamicElements = new ArrayList<>();
			for (ManagedDimension d : getConnection().getDimensions()) {
				for (DynamicElement e : d.getDynamicElements()) {
					if (e.getView() != null && Objects.equals(this.getId(), e.getView().getId())) {
						dynamicElements.add(e);
					}
				}
			}
		}
		return dynamicElements;
	}

	public View preparePersist(EntityManager manager, boolean includeDynamics) {
		setProject(HibernateUtil.getManagedReference(manager, getProject()));
		setConnection(HibernateUtil.getManagedReference(manager, getConnection()));
		View view = HibernateUtil.checkMerge(manager, this);
		if (includeDynamics) {
			for (DynamicElement de : getDynamicElements()) {
				de.setView(view);
				de.setDimension(HibernateUtil.getManagedReference(manager, de.getDimension()));
				HibernateUtil.checkMerge(manager, de);
			}
		}
		return view;
	}

}

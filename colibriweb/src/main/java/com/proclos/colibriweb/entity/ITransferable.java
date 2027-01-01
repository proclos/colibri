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

package com.proclos.colibriweb.entity;

import java.time.Instant;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

import com.proclos.colibriweb.ISelectionItem;
import com.proclos.colibriweb.modules.HibernateUtil;

import jakarta.persistence.EntityManager;

public interface ITransferable {

	public Element toXml() throws ExportException;

	public void fromXml(Element element, EntityManager manager) throws ImportException;

	public default <T extends ISelectionItem> T find(List<T> items, String name) {
		for (T item : items) {
			if (name != null && item != null && item.getName() != null && name.trim().equals(item.getName().trim())) {
				return item;
			}
		}
		return null;
	}

	public default <T extends ISelectionItem> T provide(List<T> list, String name, T newObject, EntityManager manager) {
		T existing = find(list, name);
		if (existing == null) {
			existing = newObject;
			existing.setName(name); // to satisfy potential non null constraint
			manager.persist(existing);
			list.add(existing);
			existing.setModificationDate((java.time.Instant) null); // we are already persisted but we want to be recognizable as newly created object
		} else {
			existing = HibernateUtil.checkMerge(manager, existing); // ensure it is in persistence context
			existing.setModificationDate(Instant.now());
		}
		existing.setActive(true);
		return existing;
	}

	public default Element createXMLElement(String name, String value, Element parent) {
		if (value == null) {
			return null;
		}
		Element element = new Element(name);
		element.addContent(XMLUtil.cdata(value));
		if (parent != null) {
			parent.addContent(element);
		}
		return element;
	}

	public default void setXMLAttribute(Element element, String attribute, String value) {
		if (element != null && attribute != null && value != null && !value.equals("null")) {
			element.setAttribute(attribute, value);
		}
	}

}

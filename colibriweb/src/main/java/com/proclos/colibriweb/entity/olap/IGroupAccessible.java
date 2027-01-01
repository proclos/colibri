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

import org.jdom2.Element;

import com.proclos.colibriweb.entity.user.ColibriGroup;

import jakarta.persistence.EntityManager;

public interface IGroupAccessible {

	public List<ColibriGroup> getViewerGroups();

	public default void fromAccessXML(Element access, EntityManager manager) {
		if (access != null) {
			List<String> before = getViewerGroups().stream().map(ColibriGroup::getName).toList();
			List<String> missing = new ArrayList<>();
			getViewerGroups().clear();
			for (Element g : access.getChildren()) {
				String groupName = g.getAttributeValue("name");
				try {
					ColibriGroup group = (ColibriGroup) manager.createQuery("from ColibriGroup g where g.name = :name and g.active = true")
							.setParameter("name", groupName).getSingleResult();
					getViewerGroups().add(group);
				} catch (Exception e) {
					missing.add(groupName);
				}
			}
			AccessChanges.record(getAccessLabel(), before, getViewerGroups().stream().map(ColibriGroup::getName).toList(), missing);
		}
	}

	/** How an access change of this object is reported ({@link AccessChanges}), e.g. "dashboard Umsatz". */
	public default String getAccessLabel() {
		return getClass().getSimpleName().toLowerCase();
	}

	public default Element toAccessXML() {
		Element access = new Element("access");
		for (ColibriGroup g : getViewerGroups()) {
			Element group = new Element("group");
			group.setAttribute("name", g.getName());
			access.addContent(group);
		}
		return access;
	}

	public default String getGroupResolver() {
		return null;
	}

	public default void setDynamicGroups(List<ColibriGroup> groups) {
	}

	public default List<ColibriGroup> getDynamicGroups() {
		return new ArrayList<>();
	}

}

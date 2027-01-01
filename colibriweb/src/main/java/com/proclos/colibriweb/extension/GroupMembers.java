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

package com.proclos.colibriweb.extension;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.user.ColibriGroup;

import jakarta.persistence.EntityManager;

/**
 * The members of a group that restrict its data: the parties (companies) whose external ids a portal role's dimension
 * restrictions match ({@link com.proclos.colibriweb.entity.user.IPortalRole#getUniqueExternalIds()}). Core knows groups,
 * not what their members are: an installation with the scope {@code pad} provides the members (a bean of this type);
 * without it, {@link NoGroupMembers} answers: no members.
 * <p>
 * Methods that take an {@code EntityManager} accept null where the caller has none (an entity's own
 * {@code toXml()}): the implementation then uses the request's.
 */
public interface GroupMembers {

	/** The members' external ids as a group's data restrictions read them, loaded now. */
	record Ids(List<String> externalIds, List<String> uniqueExternalIds) {

		public static final Ids NONE = new Ids(List.of(), List.of());

		public boolean isEmpty() {
			return externalIds.isEmpty();
		}
	}

	Ids read(ColibriGroup group, EntityManager entityManager);

	/** The members' ids of many groups at once, by group id: for a list of groups, which would run a query per group otherwise. Groups without members may be left out. */
	Map<Long, Ids> read(Collection<ColibriGroup> groups, EntityManager entityManager);

	/** Adds the members to the group's XML element (a group backup). */
	void writeXml(ColibriGroup group, Element groupElement, EntityManager entityManager) throws ExportException;

	/** Replaces the group's members by those of its XML element; a group without members in it loses its members. */
	void readXml(ColibriGroup group, Element groupElement, EntityManager entityManager) throws ImportException;
}

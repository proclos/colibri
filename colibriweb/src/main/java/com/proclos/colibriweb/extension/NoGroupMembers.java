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
import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.user.ColibriGroup;

import io.quarkus.arc.DefaultBean;
import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;

/** {@link GroupMembers} where no scope provides members: groups have none; members in a group's XML are ignored. */
@DefaultBean
@Unremovable // looked up through Extensions, which ArC can't see
@ApplicationScoped
public class NoGroupMembers implements GroupMembers {

	@Override
	public Ids read(ColibriGroup group, EntityManager entityManager) {
		return Ids.NONE;
	}

	@Override
	public Map<Long, Ids> read(Collection<ColibriGroup> groups, EntityManager entityManager) {
		return Map.of();
	}

	@Override
	public void writeXml(ColibriGroup group, Element groupElement, EntityManager entityManager) {
	}

	@Override
	public void readXml(ColibriGroup group, Element groupElement, EntityManager entityManager) {
	}
}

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

package com.proclos.colibriweb.modules.etl;

import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

@Dependent
public class ComponentFinder {

	@Inject
	protected EntityManager entityManager;

	private Component executeQueryComponent(String name, Long projectId, List<Integer> dTypeList, boolean raiseNotFound) throws NoResultException {
		String queryString = "from Component component where component.dType in (:dTypeList) and component.name=:name and component.project.id=:projectId";
		TypedQuery<Component> query = entityManager.createQuery(queryString, Component.class);
		query.setParameter("dTypeList", dTypeList);
		query.setParameter("name", name);
		query.setParameter("projectId", projectId);
		List<Component> components = query.getResultList();
		if (components.size() == 0 && raiseNotFound) {
			throw new NoResultException("No Component found");
		}
		return components.size() > 0 ? components.get(0) : null;
	}

	@Transactional
	public Component findComponent(int dType, String name, Long projectId) {
		return findComponent(dType, name, projectId, true);
	}

	@Transactional
	public Component findComponent(int dType, String name, Long projectId, boolean raiseNotFound) {
		if (name == null || name.isEmpty())
			return null;
		List<Integer> dTypeList = new ArrayList<Integer>();
		dTypeList.add(dType);
		Component component = executeQueryComponent(name, projectId, dTypeList, raiseNotFound);
		if (component != null) {
			component.initialize(2);
		}
		return component;
	}

}

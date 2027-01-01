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
package com.proclos.colibriweb.olap.plan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.client.ClientOlapService;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Planning within the planner's dimension access (2026-12-13): a cell is written only when every element of it is in the
 * planner's tree of its dimension (the tree with their access rules applied, {@link ClientOlapService#tree}), and a total
 * only when all of its parts are, since a write spreads onto all of them; a copy of a version only by a planner without
 * restrictions on the cube. Used by a View's planning and by the planning API.
 */
@ApplicationScoped
public class PlanAccess {

	@Inject
	ClientOlapService olap;

	/** Why {@code user} may not write {@code path} for their dimension access; null when they may. */
	public String refusal(ColibriUser user, Connection connection, ICube cube, IElement[] path) {
		IDimension[] dims = cube.getDimensions();
		for (int d = 0; d < path.length; d++) {
			String problem = outsideAccess(path[d], dims[d].getName(), visible(user, connection, dims[d]));
			if (problem != null) {
				return problem;
			}
		}
		return null;
	}

	/** Why {@code user} may not copy a version of {@code cube} (a restricted dimension); null when they may. */
	public String copyRefusal(ColibriUser user, Connection connection, ICube cube) {
		for (IDimension d : cube.getDimensions()) {
			Set<String> visible = visible(user, connection, d);
			for (IElement e : d.getElements()) {
				if (!visible.contains(e.getName())) {
					return "Your access to " + d.getName() + " is restricted: a copy changes the whole version, write cells instead";
				}
			}
		}
		return null;
	}

	private Set<String> visible(ColibriUser user, Connection connection, IDimension dimension) {
		Set<String> names = new HashSet<>();
		for (ClientOlapService.ElementItem e : olap.tree(user, connection, dimension.getName()).index().items()) {
			names.add(e.name());
		}
		return names;
	}

	/**
	 * Why writing {@code element} would reach beyond the {@code visible} element names (the planner's tree of the
	 * dimension): the element itself or a part of it is hidden; null when it is all visible.
	 */
	public static String outsideAccess(IElement element, String dimension, Set<String> visible) {
		if (!visible.contains(element.getName())) {
			return "Element '" + element.getName() + "' of " + dimension + " is outside your access";
		}
		List<IElement> todo = new ArrayList<>(List.of(element.getChildren()));
		Set<String> seen = new HashSet<>();
		while (!todo.isEmpty()) {
			IElement e = todo.remove(todo.size() - 1);
			if (!seen.add(e.getName())) {
				continue;
			}
			if (!visible.contains(e.getName())) {
				return "'" + element.getName() + "' of " + dimension + " adds up elements outside your access (" + e.getName()
						+ "): write the parts you may see";
			}
			todo.addAll(List.of(e.getChildren()));
		}
		return null;
	}
}

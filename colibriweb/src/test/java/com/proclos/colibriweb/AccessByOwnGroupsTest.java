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

package com.proclos.colibriweb;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;

/**
 * Access to projects, Views, dashboards and what hangs on them is decided by the user's own groups (a web login's
 * synced ones, an API or MCP call's from its token, never stored), not by the groups' stored member lists (plan
 * ai-mcp-integration §5). Until 2026-11-30 an API call wrote its token's groups into the database, and the checks read
 * the stored members.
 */
class AccessByOwnGroupsTest {

	private static long ids = 1;

	private static ColibriGroup group(String name) {
		ColibriGroup g = new ColibriGroup();
		g.setId(ids++);
		g.setName(name);
		g.setActive(true);
		return g;
	}

	/** A user as an API call sees it: groups from the token, nothing stored. */
	private static ColibriUser user(String name, ColibriGroup... groups) {
		ColibriUser u = new ColibriUser();
		u.setId(ids++);
		u.setUsername(name);
		u.getGroups().addAll(List.of(groups));
		return u;
	}

	private static Project project(ColibriUser creator, ColibriGroup... viewers) {
		Project p = new Project();
		p.setId(ids++);
		p.setCreator(creator);
		p.setViewerGroups(new ArrayList<>(List.of(viewers)));
		return p;
	}

	@Test
	void aProjectIsOpenToItsViewerGroupsAndItsCreator() {
		ColibriGroup sales = group("Sales"), other = group("Other");
		ColibriUser creator = user("creator"), seller = user("seller", sales), outsider = user("outsider", other);
		Project p = project(creator, sales);
		assertTrue(p.isAllowed(seller));
		assertTrue(p.isAllowed(creator));
		assertFalse(p.isAllowed(outsider));
	}

	@Test
	void storedMembersWithoutTheGroupAreNotEnough() {
		// the group's stored member list names the user (an earlier web login), the request's user is not in the group
		ColibriGroup sales = group("Sales");
		ColibriUser apiCaller = user("seller");
		sales.getUsers().add(apiCaller);
		assertFalse(project(user("creator"), sales).isAllowed(apiCaller));
		// and the other way round: in the group by its token, not stored as a member
		ColibriUser tokenMember = user("seller2", sales);
		assertTrue(project(user("creator"), sales).isAllowed(tokenMember));
	}

	@Test
	void viewsDashboardsAndElementsAddTheirOwnGroupsToTheProject() {
		ColibriGroup projectGroup = group("Project"), viewGroup = group("View"), dashboardGroup = group("Dashboard"), dynamicGroup = group("Dynamic");
		Project p = project(user("creator"), projectGroup);

		View view = new View();
		view.setId(ids++);
		view.setProject(p);
		view.setViewerGroups(new ArrayList<>(List.of(viewGroup)));
		assertTrue(view.isAllowed(user("a", viewGroup)));
		assertTrue(view.isAllowed(user("b", projectGroup)));
		assertFalse(view.isAllowed(user("c", dashboardGroup)));

		Dashboard dashboard = new Dashboard();
		dashboard.setId(ids++);
		dashboard.setProject(p);
		dashboard.setViewerGroups(new ArrayList<>(List.of(dashboardGroup)));
		dashboard.setDynamicGroups(new ArrayList<>(List.of(dynamicGroup)));
		assertTrue(dashboard.isAllowed(user("d", dashboardGroup)));
		assertTrue(dashboard.isAllowed(user("e", dynamicGroup)));
		assertTrue(dashboard.isAllowed(user("f", projectGroup)));
		assertFalse(dashboard.isAllowed(user("g", viewGroup)));

		DashboardView widget = new DashboardView();
		widget.setId(ids++);
		widget.setProject(p);
		widget.setDashboard(dashboard);
		assertTrue(widget.isAllowed(user("h", dashboardGroup)));

		Connection connection = new Connection();
		connection.setId(ids++);
		connection.setProject(p);
		assertTrue(connection.isAllowed(user("i", projectGroup)));
		assertFalse(connection.isAllowed(user("j", viewGroup)));

		DynamicElement local = new DynamicElement();
		local.setId(ids++);
		local.setView(view);
		assertTrue(local.isAllowed(user("k", viewGroup)));
		assertFalse(local.isAllowed(user("l", dashboardGroup)));
	}

	@Test
	void membershipIsByGroupId() {
		ColibriGroup sales = group("Sales");
		ColibriGroup sameRowLoadedAgain = new ColibriGroup();
		sameRowLoadedAgain.setId(sales.getId());
		assertTrue(user("m", sales).isMemberOf(sameRowLoadedAgain));
		assertFalse(user("n").isMemberOf(sales));
		assertFalse(user("o", sales).isMemberOf(null));
	}
}

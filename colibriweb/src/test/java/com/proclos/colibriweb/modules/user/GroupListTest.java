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

package com.proclos.colibriweb.modules.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;

class GroupListTest {

	/** Without a group the list was not restricted at all and showed every group. */
	@Test
	void aUserWithoutGroupsSeesNone() {
		ColibriUser user = new ColibriUser();
		assertEquals(List.of(-1L), GroupModule.GroupList.visibleGroupIds(user));
		ColibriGroup group = new ColibriGroup();
		group.setId(7L);
		user.getGroups().add(group);
		assertEquals(List.of(7L, -1L), GroupModule.GroupList.visibleGroupIds(user));
	}

	@Test
	void aGroupOfOthersOpensForTheAdministratorOnly() {
		ColibriUser user = new ColibriUser();
		ColibriGroup group = new ColibriGroup();
		group.setId(7L);
		user.getGroups().add(group);
		assertTrue(GroupModule.GroupEditor.mayOpen(user, "viewadmin", 7L));
		assertFalse(GroupModule.GroupEditor.mayOpen(user, "viewadmin", 8L));
		assertFalse(GroupModule.GroupEditor.mayOpen(new ColibriUser(), "viewadmin", 7L));
		ColibriRole role = new ColibriRole();
		role.setName("viewadmin");
		user.getRoles().add(role);
		assertTrue(GroupModule.GroupEditor.mayOpen(user, "viewadmin", 8L));
	}
}

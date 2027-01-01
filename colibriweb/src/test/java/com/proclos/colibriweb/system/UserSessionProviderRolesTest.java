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

package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;

import io.quarkus.security.runtime.QuarkusSecurityIdentity;

/** A deactivated user has no roles, not even the installation's admin user, until a web login with a role of an enabled scope. */
class UserSessionProviderRolesTest {

	private static UserSessionProvider provider() throws ReflectiveOperationException {
		UserSessionProvider provider = new UserSessionProvider();
		Field f = UserSessionProvider.class.getDeclaredField("scopeProvider");
		f.setAccessible(true);
		f.set(provider, new ScopeProvider() {
			@Override
			public List<ColibriScope> getAvailableScopes() {
				ColibriScope etl = new ColibriScope();
				etl.setName("etl");
				etl.setAdminRole("etladmin");
				etl.setUserRole("etluser");
				return List.of(etl);
			}
		});
		return provider;
	}

	@Test
	void aDeactivatedUserHasNoRoles() throws Exception {
		var identity = QuarkusSecurityIdentity.builder().setAnonymous(true).addRole("etladmin").build();
		ColibriUser user = new ColibriUser();
		user.setUsername("anna");
		assertEquals(Set.of("etladmin", "etluser"), provider().rolesOf(user, identity));
		user.setActive(false);
		assertEquals(Set.of(), provider().rolesOf(user, identity));
		user.setAdminUser(true);
		assertEquals(Set.of(), provider().rolesOf(user, identity));
	}

	@Test
	void onlyALoginWithARoleOfAnEnabledScopeReactivates() throws Exception {
		ColibriUser user = new ColibriUser();
		user.setUsername("anna");
		user.setActive(false);
		user.setAdminUser(true);
		provider().reactivate(user, QuarkusSecurityIdentity.builder().setAnonymous(true).addRole("offline_access").build());
		assertEquals(false, user.getActive());
		provider().reactivate(user, QuarkusSecurityIdentity.builder().setAnonymous(true).addRole("etluser").build());
		assertEquals(true, user.getActive());
	}

	@Test
	void theAdminFlagGivesNoRoles() throws Exception {
		ColibriUser user = new ColibriUser();
		user.setUsername("admin");
		user.setAdminUser(true);
		assertEquals(Set.of("etluser"), provider().rolesOf(user, QuarkusSecurityIdentity.builder().setAnonymous(true).addRole("etluser").build()));
	}
}

package com.proclos.colibriweb.entity.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The role column of the user list must not reorder the mapped roles list: sorting it in place made Hibernate rewrite
 * the roles and the user on every request that showed the list, and two such requests at once failed (stale state).
 */
class ColibriUserRolesStringTest {

	private static ColibriRole role(String name) {
		ColibriRole role = new ColibriRole();
		role.setName(name);
		return role;
	}

	@Test
	void rolesStringIsSortedButTheMappedListKeepsItsOrder() {
		ColibriUser user = new ColibriUser();
		List<ColibriRole> roles = new ArrayList<>(List.of(role("viewadmin"), role("etladmin"), role("olapadmin")));
		user.setRoles(roles);

		assertEquals("etladmin, olapadmin, viewadmin", user.getRolesString());
		assertEquals(List.of("viewadmin", "etladmin", "olapadmin"), user.getRoles().stream().map(ColibriRole::getName).toList());
	}
}

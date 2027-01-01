package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;


import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.RolePermission;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.rest.client.ClientOlapService.Child;
import com.proclos.colibriweb.rest.client.ClientOlapService.ElementItem;
import com.proclos.colibriweb.rest.olap.ElementRanking;

/** The pure parts of the KJUB MCP tools: numbers, guides, the KJUB permission. */
class KjubMcpToolsTest {

	@Test
	void kjubPermissionComesFromTheRoles() {
		ColibriUser user = new ColibriUser();
		ColibriRole role = new ColibriRole();
		role.setName("viewer");
		RolePermission p = new RolePermission();
		p.setTarget("kjub");
		p.setAction("view");
		role.getPermissions().add(p);
		ColibriScope kjub = scope("kjub", "viewadmin");
		ColibriScope etl = scope("etl", "etladmin");
		assertFalse(ApiSupport.hasPermission(user, kjub, "view"));
		user.getRoles().add(role);
		assertTrue(ApiSupport.hasPermission(user, kjub, "view"));
		assertFalse(ApiSupport.hasPermission(user, etl, "view"));
		assertTrue(ApiSupport.hasPermission(user, scope("kjub", "viewer"), "manage")); // the admin role needs no permission rows
	}

	private static ColibriScope scope(String name, String adminRole) {
		ColibriScope scope = new ColibriScope();
		scope.setName(name);
		scope.setAdminRole(adminRole);
		return scope;
	}

	@Test
	void numbersArePlainWithAtMostTwoPlaces() {
		assertEquals("17453837.14", KjubMcpTools.number(1.7453837137316305E7));
		assertEquals("21262", KjubMcpTools.number(21262.0));
		assertEquals("-421294.75", KjubMcpTools.number(-421294.7500000001));
		assertEquals("0.5", KjubMcpTools.number(0.5));
		assertEquals("n/a", KjubMcpTools.number("n/a"));
	}

	@Test
	void guidesAreInTheProfileWhenShortElseNamed() {
		com.proclos.colibriweb.entity.etl.Project own = project("Tenant", "Codes: A is a cancellation.");
		com.proclos.colibriweb.entity.etl.Project builder = project("Builder", "Revenue: use the total T.");
		com.proclos.colibriweb.entity.etl.Connection c = new com.proclos.colibriweb.entity.etl.Connection();
		c.setProject(own);
		assertEquals("", KjubMcpTools.guideSection(List.of(), c));
		String both = KjubMcpTools.guideSection(List.of(own, builder), c);
		assertTrue(both.contains("## Guide of the project Tenant, written by its designers"));
		assertTrue(both.contains("Codes: A is a cancellation."));
		assertTrue(both.contains("## Guide of the project Builder (for the same database)"));
		assertTrue(both.indexOf("Tenant") < both.indexOf("Builder"));
		String longGuide = KjubMcpTools.guideSection(List.of(project("Builder", "x".repeat(KjubMcpTools.GUIDE_IN_PROFILE + 1))), c);
		assertTrue(longGuide.contains("read it with read_guide"));
		assertFalse(longGuide.contains("xxxx"));
	}

	private static com.proclos.colibriweb.entity.etl.Project project(String name, String guide) {
		com.proclos.colibriweb.entity.etl.Project p = new com.proclos.colibriweb.entity.etl.Project();
		p.setId((long) name.hashCode()); // BaseEntity: projects without ids are all equal
		p.setName(name);
		p.setGuide(guide);
		return p;
	}

	/**
	 * All (1) → West (2) → Germany (4) → Shop A (6), Shop B (7); All → North (3) → Sweden (5) → Pedal Co (8); All → Direct (9, a
	 * base element directly under All); *Top (10, dynamic) lists Shop A; Shop B also sits under Sweden (a second parent).
	 */
	private static java.util.Map<Long, ElementItem> customers() {
		java.util.Map<Long, ElementItem> byId = new java.util.HashMap<>();
		java.util.function.BiConsumer<Long, Object[]> add = (id, a) -> byId.put(id,
				new ElementItem(id, (String) a[0], "ELEMENT_NUMERIC", 0, 0, List.of(),
						java.util.Arrays.stream((long[]) a[1]).mapToObj(c -> new Child(c, 1)).toList()));
		add.accept(1L, new Object[] { "All", new long[] { 2, 3, 9 } });
		add.accept(2L, new Object[] { "West", new long[] { 4 } });
		add.accept(3L, new Object[] { "North", new long[] { 5 } });
		add.accept(4L, new Object[] { "Germany", new long[] { 6, 7, 10 } });
		add.accept(5L, new Object[] { "Sweden", new long[] { 8, 7 } });
		add.accept(6L, new Object[] { "Shop A", new long[] {} });
		add.accept(7L, new Object[] { "Shop B", new long[] {} });
		add.accept(8L, new Object[] { "Pedal Co", new long[] {} });
		add.accept(9L, new Object[] { "Direct", new long[] {} });
		add.accept(10L, new Object[] { "*Top", new long[] { 6 } });
		return byId;
	}

	@Test
	void depthOneGivesTheChildren() {
		var byId = customers();
		assertEquals(java.util.Map.of("West", "All", "North", "All", "Direct", "All"), ElementRanking.descendants(byId.get(1L), byId, 1));
		assertEquals(List.of("West", "North", "Direct"), List.copyOf(ElementRanking.descendants(byId.get(1L), byId, 1).keySet()));
	}

	@Test
	void deeperLevelsSkipTheLevelsBetween() {
		var byId = customers();
		// countries, and Direct: its branch ends one level earlier
		assertEquals(List.of("Germany", "Sweden", "Direct"), List.copyOf(ElementRanking.descendants(byId.get(1L), byId, 2).keySet()));
		// customers with the country above them; Shop B counted once (first path), the dynamic *Top left out
		var customers = ElementRanking.descendants(byId.get(1L), byId, 3);
		assertEquals(List.of("Shop A", "Shop B", "Pedal Co", "Direct"), List.copyOf(customers.keySet()));
		assertEquals("Germany", customers.get("Shop B"));
		assertEquals("Sweden", customers.get("Pedal Co"));
		assertEquals("All", customers.get("Direct"));
	}

	@Test
	void depthZeroGivesAllBaseElements() {
		var byId = customers();
		assertEquals(List.of("Shop A", "Shop B", "Pedal Co", "Direct"), List.copyOf(ElementRanking.descendants(byId.get(1L), byId, 0).keySet()));
		assertEquals(List.of("Pedal Co", "Shop B"), List.copyOf(ElementRanking.descendants(byId.get(3L), byId, 0).keySet()));
		assertTrue(ElementRanking.descendants(byId.get(8L), byId, 0).isEmpty());
	}
}

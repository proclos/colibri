package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Dashboard group resolvers: a resolver must not match every group by accident (an empty alternative, {@code x*}). */
class PortalGroupResolverTest {

	private static final List<String> GROUPS = List.of("AcmeMarketingAgencyHolding@AB", "NorthEvents@CD", "HOLDING", "ArtHouseCity@ABMU",
			"StarStarEvents&Promotion@AB", "Heron@AB", "CD@Tenant");

	@Test
	void resolversThatMatchEveryGroupByAccidentAreRefused() {
		// the trailing '|' of "* Year comparison" offered it to every group
		assertTrue(PortalGroupResolver.problem("^StarStar|NorthEvents@CD$|").contains("matches every group"));
		assertNotNull(PortalGroupResolver.problem("|Heron@AB"));
		assertNotNull(PortalGroupResolver.problem("Heron@AB||CD@Tenant"));
		assertNotNull(PortalGroupResolver.problem("x*"));
		assertNotNull(PortalGroupResolver.problem(".*"));
		assertTrue(PortalGroupResolver.problem("Heron(@AB").contains("not a valid regular expression"));
	}

	@Test
	void ordinaryResolversPass() {
		assertNull(PortalGroupResolver.problem(null));
		assertNull(PortalGroupResolver.problem(" "));
		assertNull(PortalGroupResolver.problem("."));
		assertNull(PortalGroupResolver.problem("^HOLDING$"));
		assertNull(PortalGroupResolver.problem("@AB$|@CD$|CD@Tenant$"));
		assertNull(PortalGroupResolver.problem("^StarStar|NorthEvents@CD$"));
	}

	@Test
	void matchesAsThePortalDoes() {
		// a substring, ignoring case: "HOLDING" also offered "* Sales trend" to AcmeMarketingAgencyHolding@AB
		assertEquals(List.of("AcmeMarketingAgencyHolding@AB", "HOLDING"), PortalGroupResolver.matches("HOLDING", GROUPS));
		assertEquals(List.of("HOLDING"), PortalGroupResolver.matches("^HOLDING$", GROUPS));
		assertEquals(GROUPS, PortalGroupResolver.matches(".", GROUPS));
		assertEquals(List.of(), PortalGroupResolver.matches("Art House City", GROUPS)); // "* Art house": the group has no spaces
		assertEquals(List.of("NorthEvents@CD", "StarStarEvents&Promotion@AB"), PortalGroupResolver.matches("^StarStar|NorthEvents@CD$", GROUPS));
		assertEquals(List.of(), PortalGroupResolver.matches("Heron(@AB", GROUPS));
		assertEquals(List.of(), PortalGroupResolver.matches("", GROUPS));
	}
}

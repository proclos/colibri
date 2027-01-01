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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The definitions as PostgreSQL 18 prints them on a demo installation (2026-12-03), and checks that must stay. */
class EnumCheckConstraintsTest {

	@Test
	void hibernatesEnumChecks() {
		assertTrue(EnumCheckConstraints.isEnumCheck("CHECK (((type)::text = ANY ((ARRAY['FILTER'::character varying, 'EXPLICIT'::character varying, "
				+ "'TIME'::character varying, 'TIMECOMPARE'::character varying, 'COMPOSITION'::character varying, 'ALL_THE_REST'::character varying])::text[])))"));
		assertTrue(EnumCheckConstraints.isEnumCheck("CHECK (((viewtype)::text = ANY ((ARRAY['NORMAL'::character varying, 'FILTER'::character varying])::text[])))"));
		assertTrue(EnumCheckConstraints.isEnumCheck("CHECK ((dtype = ANY (ARRAY[604060893, 111, 101, 4, 3, 2, 5, 1])))"));
		assertTrue(EnumCheckConstraints.isEnumCheck("CHECK (((chartviewtype >= 0) AND (chartviewtype <= 2)))"));
		assertTrue(EnumCheckConstraints.isEnumCheck("CHECK (((calcmode >= 0) AND (calcmode <= 1)))"));
	}

	@Test
	void otherChecksStay() {
		assertFalse(EnumCheckConstraints.isEnumCheck("CHECK ((amount >= (0)::numeric))"));
		assertFalse(EnumCheckConstraints.isEnumCheck("CHECK (((a >= 0) AND (b <= 2)))"), "two columns");
		assertFalse(EnumCheckConstraints.isEnumCheck("CHECK (((x >= 1) AND (x <= 2)))"), "not from 0");
		assertFalse(EnumCheckConstraints.isEnumCheck("CHECK ((start_date <= end_date))"));
		assertFalse(EnumCheckConstraints.isEnumCheck("CHECK (((type)::text = ANY ((ARRAY['A'::character varying])::text[])) AND (x > 0))"));
		assertFalse(EnumCheckConstraints.isEnumCheck(null));
	}
}

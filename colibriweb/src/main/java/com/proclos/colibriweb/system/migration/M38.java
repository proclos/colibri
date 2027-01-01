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

package com.proclos.colibriweb.system.migration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.system.IMigration;

import jakarta.persistence.EntityManager;

/**
 * Gives the rules of dynamic elements and dimension access definitions (ElementAccess) without a sort order one.
 * <p>
 * The rules apply in order: a deny before an accept removes nothing. Imports (project restore, migration between
 * installations) created them in the file's order but left {@code sortOrder} empty, so the database returned them in an
 * order of its own; on one installation 196 dynamic elements with deny or keep-only rules were affected, e.g. an
 * "all without zero" element (deny [0,0] came first, the zeros stayed). Since 2026-11-05 the import sets the order and the lists are
 * ordered by sort order, then id.
 * <p>
 * Per list (dynamic element, or dimension access), rules without a sort order get the positions after the list's largest
 * one, by id: the order those lists have had since then (PostgreSQL puts the nulls last), and for imported lists, all
 * without a sort order, their import order.
 */
public class M38 implements IMigration {

    private static final Logger log = LogManager.getLogger(M38.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            int updated = manager.createNativeQuery("""
                    update elementaccess ea set sortorder = r.position
                    from (
                        select id,
                               coalesce(max(sortorder) over (partition by element_id, dimension_id), -1)
                                   + row_number() over (partition by element_id, dimension_id, sortorder is null order by id) as position
                        from elementaccess
                        where element_id is not null or dimension_id is not null
                    ) r
                    where ea.id = r.id and ea.sortorder is null
                    """).executeUpdate();
            log.info("M38: sort order set for " + updated + " rules of dynamic elements and dimension access definitions");
            return true;
        } catch (Exception e) {
            log.error("M38 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

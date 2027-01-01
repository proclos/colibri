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

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.system.IMigration;

import jakarta.persistence.EntityManager;

/**
 * Project types removed (2026-10): a project has no type any more, and a global variable no scope; every active
 * global variable goes to every execution. This clears what is stored and drops it: the column
 * {@code globalvariable.scope_id}, the column {@code project.type_id} and the table {@code projecttype}.
 * <p>
 * Where the same variable name is active in several scopes, only one value can stay in effect: the one without
 * scope if there is one, otherwise the one with the lowest id. The others are deactivated, not deleted, and
 * named in the log.
 * <p>
 * Idempotent: without the scope column (a converted or a new database) it only repeats the drops, which then find
 * nothing.
 */
public class M31 implements IMigration {

    private static final Logger log = LogManager.getLogger(M31.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            if (hasColumn(manager, "globalvariable", "scope_id")) {
                @SuppressWarnings("unchecked")
                List<Object[]> losers = manager.createNativeQuery("select g.id, g.name from globalvariable g where g.active and exists ("
                        + "select 1 from globalvariable w where w.active and w.name = g.name and w.id <> g.id and ("
                        + "(w.scope_id is null and g.scope_id is not null) or ((w.scope_id is null) = (g.scope_id is null) and w.id < g.id))) order by g.name, g.id")
                        .getResultList();
                for (Object[] row : losers) {
                    manager.createNativeQuery("update globalvariable set active = false where id = :id").setParameter("id", ((Number) row[0]).longValue())
                            .executeUpdate();
                    log.warn("M31: global variable \"" + row[1] + "\" (id " + row[0] + ") deactivated: the name was active in several scopes, another value stays in effect");
                }
                manager.createNativeQuery("alter table globalvariable drop column scope_id").executeUpdate();
            }
            manager.createNativeQuery("alter table project drop column if exists type_id").executeUpdate();
            manager.createNativeQuery("drop table if exists projecttype").executeUpdate();
            log.info("M31: project types and the scope of global variables removed");
            return true;
        } catch (Exception e) {
            log.error("M31 failed: " + e.getMessage(), e);
            return false;
        }
    }

    private static boolean hasColumn(EntityManager manager, String table, String column) {
        return !manager.createNativeQuery("select 1 from information_schema.columns where table_name = :t and column_name = :c").setParameter("t", table)
                .setParameter("c", column).getResultList().isEmpty();
    }
}

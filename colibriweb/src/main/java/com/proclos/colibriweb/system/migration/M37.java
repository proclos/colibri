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

import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.RolePermission;
import com.proclos.colibriweb.system.IMigration;
import com.proclos.colibriweb.system.Security;

import jakarta.persistence.EntityManager;

/**
 * The KJUB role {@code planner} (OLAP planning): view, edit and plan in the KJUB scope. A user gets it like the other roles,
 * as a Keycloak role of the same name; colibri only takes roles it knows. Nothing to do when it exists.
 */
public class M37 implements IMigration {

    private static final Logger log = LogManager.getLogger(M37.class);

    static final String ROLE = "planner";
    static final String SCOPE = "kjub";

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            if (!manager.createQuery("from ColibriRole where name = :name", ColibriRole.class).setParameter("name", ROLE).getResultList().isEmpty()) {
                log.info("M37: role " + ROLE + " exists");
                return true;
            }
            // roles come with fixed ids from user backups and restores, past the sequences: move them beyond the largest id
            // (plus Hibernate's pool of 50), or the new rows collide (seen on dev: colibrirole_seq at 1, roles up to 19562317)
            for (String[] t : new String[][] { { "colibrirole_seq", "colibrirole" }, { "rolepermission_seq", "rolepermission" } }) {
                manager.createNativeQuery("select setval('" + t[0] + "', greatest((select coalesce(max(id), 0) from " + t[1] + ") + 100, (select last_value from "
                        + t[0] + ")))").getSingleResult();
            }
            ColibriRole role = new ColibriRole();
            role.setName(ROLE);
            role.setLabel("Planner");
            role.setScope(SCOPE);
            for (String action : new String[] { Security.VIEW, Security.EDIT, Security.PLAN }) {
                new RolePermission(role, action).setTarget(SCOPE);
            }
            manager.persist(role);
            log.info("M37: role " + ROLE + " created (view, edit, plan in " + SCOPE + ")");
            return true;
        } catch (Exception e) {
            log.error("M37 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

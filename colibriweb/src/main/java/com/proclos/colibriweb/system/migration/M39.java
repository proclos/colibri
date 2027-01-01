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
 * The KJUB role {@code viewadmin} gets the permission {@code plan} (OLAP planning) besides {@code planner} (M37), decided
 * 2026-11-17. Nothing to do when the role is missing or already has it.
 */
public class M39 implements IMigration {

    private static final Logger log = LogManager.getLogger(M39.class);

    static final String ROLE = "viewadmin";

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            ColibriRole role = manager.createQuery("from ColibriRole where name = :name", ColibriRole.class).setParameter("name", ROLE).getResultList()
                    .stream().findFirst().orElse(null);
            if (role == null) {
                log.info("M39: no role " + ROLE);
                return true;
            }
            if (role.getPermissions().stream().anyMatch(p -> Security.PLAN.equals(p.getAction()))) {
                log.info("M39: role " + ROLE + " already has " + Security.PLAN);
                return true;
            }
            // permissions come with fixed ids from user backups and restores, past the sequence (see M37)
            manager.createNativeQuery("select setval('rolepermission_seq', greatest((select coalesce(max(id), 0) from rolepermission) + 100, "
                    + "(select last_value from rolepermission_seq)))").getSingleResult();
            manager.persist(new RolePermission(role, Security.PLAN));
            log.info("M39: role " + ROLE + " gets " + Security.PLAN + " in " + role.getScope());
            return true;
        } catch (Exception e) {
            log.error("M39 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

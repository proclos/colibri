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
 * Drops the check constraint Hibernate's schema update put on {@code planwrite.kind} when it created the table: it lists the
 * kinds of that day, the schema update never changes it, so every new {@code PlanWrite.Kind} needed a migration (2026-11-17:
 * {@code RELEASE}, a lock released by hand or as an orphan). The column stays {@code varchar(8)}; Java's enum is the check.
 */
public class M40 implements IMigration {

    private static final Logger log = LogManager.getLogger(M40.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            manager.createNativeQuery("alter table if exists planwrite drop constraint if exists planwrite_kind_check").executeUpdate();
            log.info("M40: check constraint of planwrite.kind dropped (if it was there)");
            return true;
        } catch (Exception e) {
            log.error("M40 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

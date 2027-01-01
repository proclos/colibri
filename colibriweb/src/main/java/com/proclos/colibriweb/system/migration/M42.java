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
 * Widens {@code planwrite.mode} from {@code varchar(16)} to 200: a copy's mode ("change by % 5.0 %") and a write like a
 * reference ("LIKE Actual 2025→2026, …") are longer, and their audit rows were not written (found 2026-12-13 on the demo
 * instance). Hibernate's schema update never changes the length of an existing column.
 */
public class M42 implements IMigration {

    private static final Logger log = LogManager.getLogger(M42.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            manager.createNativeQuery("alter table if exists planwrite alter column mode type varchar(200)").executeUpdate();
            log.info("M42: planwrite.mode widened to 200 characters (if the table was there)");
            return true;
        } catch (Exception e) {
            log.error("M42 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

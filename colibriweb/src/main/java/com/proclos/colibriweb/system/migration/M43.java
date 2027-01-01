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
 * Drops the table {@code library} of the custom libraries (uploaded jars), removed 2026-12-29: neither scripts nor the
 * component registry could see their classes. Only if it is empty; otherwise it stays, with a warning, so that nobody's
 * file is lost. A database created without the table has nothing to drop.
 */
public class M43 implements IMigration {

    private static final Logger log = LogManager.getLogger(M43.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            if (manager.createNativeQuery("select cast(to_regclass('library') as text)").getSingleResult() == null) {
                return true;
            }
            long rows = ((Number) manager.createNativeQuery("select count(*) from library").getSingleResult()).longValue();
            if (rows > 0) {
                log.warn("M43: the table library holds " + rows + " custom libraries, which colibri no longer uses; the table stays");
                return true;
            }
            manager.createNativeQuery("drop table library").executeUpdate();
            log.info("M43: empty table library dropped (custom libraries no longer exist)");
            return true;
        } catch (Exception e) {
            log.error("M43 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

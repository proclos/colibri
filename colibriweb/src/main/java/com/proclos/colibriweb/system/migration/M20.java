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

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.colibriweb.system.IMigration;

import jakarta.persistence.EntityManager;

public class M20 implements IMigration {

	private static final Logger log = LogManager.getLogger(M20.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            if (!hasColumn(manager, "xml_native")) {
                log.warn("M20 aborted: column componenthistory.xml_native does not exist. Run M19 first.");
                return false;
            }

            if (hasCompressedColumn(manager)) {
                Number pending = (Number) manager.createNativeQuery(
                        "select count(*) from componenthistory where xml_native is null and (compressedxml is not null)")
                        .getSingleResult();
                if (pending != null && pending.longValue() > 0L) {
                    log.warn("M20 aborted: " + pending.longValue()
                            + " history rows still not migrated to xml_native. Run M19 successfully first.");
                    return false;
                }
            }

            manager.createNativeQuery("alter table componenthistory alter column xml_native set compression lz4").executeUpdate();
            manager.createNativeQuery("alter table componenthistory drop column if exists compressedxml").executeUpdate();
            log.info("M20 cleanup done. legacy compressed history columns dropped.");
            return true;
        } catch (Exception e) {
            log.error("Migration M20 failed: " + Errors.describe(e), e);
            return false;
        }
    }

    private boolean hasCompressedColumn(EntityManager manager) {
        return hasColumn(manager, "compressedxml") || hasColumn(manager, "compressed_xml");
    }

    private boolean hasColumn(EntityManager manager, String columnName) {
        Number count = (Number) manager
                .createNativeQuery(
                        "select count(*) from information_schema.columns where table_schema = current_schema() and table_name = 'componenthistory' and column_name = :column")
                .setParameter("column", columnName).getSingleResult();
        return count != null && count.intValue() > 0;
    }
}

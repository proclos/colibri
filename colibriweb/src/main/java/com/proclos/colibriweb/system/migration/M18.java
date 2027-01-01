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

import java.util.List;

import com.proclos.colibriweb.system.IMigration;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

public class M18 implements IMigration {

	private static final Logger log = LogManager.getLogger(M18.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            if (!hasColumn(manager, "xml_native")) {
                return true;
            }

            if (hasColumn(manager, "xml")) {
                @SuppressWarnings("unchecked")
                List<Object[]> rows = manager
                        .createNativeQuery("select id, xml, isCompressed from component where xml_native is null and xml is not null")
                        .getResultList();

                int migrated = 0;
                int failed = 0;
                for (Object[] row : rows) {
                    try {
                        Long id = ((Number) row[0]).longValue();
                        String storedXml = row[1] != null ? row[1].toString() : null;
                        boolean compressed = toBoolean(row[2]);
                        if (storedXml == null) {
                            continue;
                        }
                        String plainXml = compressed ? XMLUtil.decompress(storedXml) : storedXml;
                        Query update = manager.createNativeQuery(
                                "update component set xml_native = cast(:xml as xml), isCompressed = false where id = :id");
                        update.setParameter("xml", plainXml);
                        update.setParameter("id", id);
                        update.executeUpdate();
                        migrated++;
                    } catch (Exception ex) {
                        failed++;
                        log.error("Migration M18 failed: " + Errors.describe(ex), ex);
                    }
                }

                if (failed > 0) {
                    log.warn("M18 aborted due to conversion errors. migrated=" + migrated + ", failed=" + failed);
                    return false;
                }
            }

            manager.createNativeQuery("alter table component alter column xml_native set compression lz4").executeUpdate();
            manager.createNativeQuery("alter table component drop column if exists xml").executeUpdate();
            log.info("M18 cleanup done. legacy xml column dropped.");
            return true;
        } catch (Exception e) {
            log.error("Migration M18 failed: " + Errors.describe(e), e);
            return false;
        }
    }

    private boolean hasColumn(EntityManager manager, String columnName) {
        Number count = (Number) manager
                .createNativeQuery(
                        "select count(*) from information_schema.columns where table_schema = current_schema() and table_name = 'component' and column_name = :column")
                .setParameter("column", columnName).getSingleResult();
        return count != null && count.intValue() > 0;
    }

    private boolean toBoolean(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue();
        }
        String raw = value.toString();
        return "1".equals(raw) || "t".equalsIgnoreCase(raw) || "true".equalsIgnoreCase(raw)
                || "y".equalsIgnoreCase(raw) || "yes".equalsIgnoreCase(raw);
    }
}

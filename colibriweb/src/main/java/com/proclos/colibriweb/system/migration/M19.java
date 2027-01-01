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

public class M19 implements IMigration {

	private static final Logger log = LogManager.getLogger(M19.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            manager.createNativeQuery("alter table componenthistory add column if not exists xml_native xml").executeUpdate();
            manager.createNativeQuery("alter table componenthistory alter column xml_native set compression lz4").executeUpdate();

            String compressedColumn = resolveCompressedColumn(manager);
            if (compressedColumn == null) {
                log.info("M19: no legacy compressed XML column found on componenthistory.");
                return true;
            }

            @SuppressWarnings("unchecked")
            List<Object[]> rows = manager.createNativeQuery("select id, " + compressedColumn
                    + " from componenthistory where xml_native is null and " + compressedColumn + " is not null").getResultList();

            int migrated = 0;
            int failed = 0;
            for (Object[] row : rows) {
                try {
                    Long id = ((Number) row[0]).longValue();
                    byte[] compressedXml = (byte[]) row[1];
                    if (compressedXml == null) {
                        continue;
                    }
                    String plainXml = XMLUtil.decompressBinary(compressedXml);
                    Query update = manager.createNativeQuery(
                            "update componenthistory set xml_native = cast(:xml as xml) where id = :id");
                    update.setParameter("xml", plainXml);
                    update.setParameter("id", id);
                    update.executeUpdate();
                    migrated++;
                } catch (Exception ex) {
                    failed++;
                    log.error("Migration M19 failed: " + Errors.describe(ex), ex);
                }
            }

            log.info("M19 migration done. migrated=" + migrated + ", failed=" + failed);
            return failed == 0;
        } catch (Exception e) {
            log.error("Migration M19 failed: " + Errors.describe(e), e);
            return false;
        }
    }

    private String resolveCompressedColumn(EntityManager manager) {
        if (hasColumn(manager, "compressedxml")) {
            return "compressedxml";
        }
        if (hasColumn(manager, "compressed_xml")) {
            return "compressed_xml";
        }
        return null;
    }

    private boolean hasColumn(EntityManager manager, String columnName) {
        Number count = (Number) manager
                .createNativeQuery(
                        "select count(*) from information_schema.columns where table_schema = current_schema() and table_name = 'componenthistory' and column_name = :column")
                .setParameter("column", columnName).getSingleResult();
        return count != null && count.intValue() > 0;
    }
}

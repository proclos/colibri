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
 * Removes what no entity maps any more (2026-10-21): the schema strategy "update" adds columns and tables but never
 * drops them, so dev and stage had collected tables, columns and sequences of earlier models. Found by comparing the
 * model Hibernate builds from the entities with both databases; no current code uses any of them (the old migrations
 * M04, M17, M18 name two of the columns, for databases from before them). Everything with "if exists": the
 * installations differ in which of them they have.
 */
public class M32 implements IMigration {

    private static final Logger log = LogManager.getLogger(M32.class);

    private static final String[][] COLUMNS = {
            { "chartviewsetting", "chartxml", "colsizeinfo", "exportable", "kpicomparison", "paginator", "style", "dashboard_id", "connection_id" },
            { "colibrigroup", "creatorname", "isproducer", "modificatorname" },
            { "colibrirole", "creatorname", "modificatorname" },
            { "colibriuser", "completename", "external", "password", "signature", "startpageimage", "stylesheet" },
            { "component", "charttype", "filteredaggregates", "handle", "iscompressed", "measurecondition", "swapaxes" },
            { "dashboard", "chartquantity", "type" },
            { "library", "filename" },
            { "managedattribute", "tags" },
            { "manageddimension", "label" },
            { "project", "publicationstate" },
            { "storeinfo", "context", "fulltextindexed", "solrquery" },
            { "variable", "commment" } };

    private static final List<String> TABLES = List.of("component_variable", "lostpassword", "notification", "pendingregistry", "permission", "userbackup");

    private static final List<String> SEQUENCES = List.of("hibernate_sequence", "execution_seq", "producer_seq", "produceremail_seq", "producerfile_seq",
            "produceruser_seq", "projecttype_seq");

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            if (hasColumn(manager, "manageddimension", "label")) {
                // the old label held notes that the display name (friendlyname) didn't take over ("ok!", "do not touch!"): kept in the log
                @SuppressWarnings("unchecked")
                List<Object[]> notes = manager.createNativeQuery("select d.id, d.name, d.label, d.friendlyname from manageddimension d "
                        + "where d.label is not null and d.label <> coalesce(d.friendlyname, '') order by d.id").getResultList();
                for (Object[] row : notes) {
                    log.warn("M32: dimension " + row[1] + " (id " + row[0] + ", display name \"" + row[3] + "\"): old label \"" + row[2] + "\" dropped");
                }
            }
            int columns = 0;
            for (String[] table : COLUMNS) {
                for (int i = 1; i < table.length; i++) {
                    if (hasColumn(manager, table[0], table[i])) {
                        manager.createNativeQuery("alter table " + table[0] + " drop column " + table[i]).executeUpdate();
                        columns++;
                    }
                }
            }
            for (String table : TABLES) {
                manager.createNativeQuery("drop table if exists " + table).executeUpdate();
            }
            for (String sequence : SEQUENCES) {
                manager.createNativeQuery("drop sequence if exists " + sequence).executeUpdate();
            }
            log.info("M32: " + columns + " unmapped columns, the tables " + TABLES + " and the sequences " + SEQUENCES + " removed (where present)");
            return true;
        } catch (Exception e) {
            log.error("M32 failed: " + e.getMessage(), e);
            return false;
        }
    }

    private static boolean hasColumn(EntityManager manager, String table, String column) {
        return !manager.createNativeQuery("select 1 from information_schema.columns where table_name = :t and column_name = :c").setParameter("t", table)
                .setParameter("c", column).getResultList().isEmpty();
    }
}

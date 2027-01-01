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

/**
 * Database side of the 2026-09-24 cleanups (commit 82a586221). The code changes can't do this
 * themselves: the schema strategy is {@code update}, which never drops columns or touches data.
 * <ul>
 * <li>Drops {@code selectedfilter} from {@code dynamicelement} and {@code dimensionaccess}.
 * {@code DimensionMeta.selectedFilter} is editor UI state; it was mapped by accident as a
 * Java-serialized bytea column and is {@code @Transient} now (all null on the dev database).</li>
 * <li>Syncs the legacy {@code zerosuppression} flag with {@code zerosupmode}, which supersedes it
 * and which {@code Layout.setZeroSupMode} now keeps it in line with (82 views/dashboard charts
 * contradicted or lacked it on the dev database). Rows without a mode keep their flag: it is
 * their fallback.</li>
 * </ul>
 * Idempotent: safe to run again.
 */
public class M28 implements IMigration {

	private static final Logger log = LogManager.getLogger(M28.class);
    @Override
    public boolean migrate(EntityManager manager) {
        try {
            manager.createNativeQuery("alter table dynamicelement drop column if exists selectedfilter").executeUpdate();
            manager.createNativeQuery("alter table dimensionaccess drop column if exists selectedfilter").executeUpdate();
            manager.createNativeQuery("update component set zerosuppression = (zerosupmode <> 'NONE') "
                    + "where zerosupmode is not null and zerosuppression is distinct from (zerosupmode <> 'NONE')").executeUpdate();
            return true;
        } catch (Exception e) {
            log.error("Migration M28 failed: " + Errors.describe(e), e);
            return false;
        }
    }

}

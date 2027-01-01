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
 * A datastore exists once per key, ignoring case (2026-10): the store manager looks keys up case-insensitively, while
 * older stores have upper case keys and newer ones their locator's case. A unique index on {@code upper(storeinfo.key)}
 * prevents two entries for one store. Entries that would collide are not merged here (which one names the right table
 * is a decision per store): the migration lists them and fails, so it runs again at the next start once they are
 * cleaned up. Idempotent: a second run finds the index.
 */
public class M36 implements IMigration {

    private static final Logger log = LogManager.getLogger(M36.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            @SuppressWarnings("unchecked")
            List<String> keys = manager.createNativeQuery("select string_agg(id || ' ' || key, ', ' order by id) from storeinfo where key is not null "
                    + "group by upper(key) having count(*) > 1").getResultList();
            if (!keys.isEmpty()) {
                log.error("M36: datastore entries with the same key in different case, to be cleaned up first: " + String.join("; ", keys));
                return false;
            }
            manager.createNativeQuery("create unique index if not exists storeinfo_key_upper_key on storeinfo (upper(key))").executeUpdate();
            log.info("M36: unique index on upper(storeinfo.key) in place");
            return true;
        } catch (Exception e) {
            log.error("M36 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

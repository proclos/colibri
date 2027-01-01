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
 * A job without a value in {@code component.isservice} (old imports) is not a service: the column is set to false
 * where it is empty (2026-10). The scheduler takes jobs with {@code isService = false} only, so such a job with a
 * schedule was shown as scheduled but never started. Since the two jobs concerned on stage are manual now, setting the
 * value starts no job; a scheduled, non-manual job with an empty value would run from the next start on.
 * <p>
 * Idempotent: a second run finds nothing to set.
 */
public class M33 implements IMigration {

    private static final Logger log = LogManager.getLogger(M33.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            int scheduled = ((Number) manager.createNativeQuery("select count(*) from component where dtype = 5 and isservice is null "
                    + "and interval_id is not null and coalesce(ismanual, false) = false").getSingleResult()).intValue();
            int changed = manager.createNativeQuery("update component set isservice = false where dtype = 5 and isservice is null").executeUpdate();
            log.info("M33: isservice set to false for " + changed + " job(s); " + scheduled + " of them scheduled and not manual, so they run from now on");
            return true;
        } catch (Exception e) {
            log.error("M33 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

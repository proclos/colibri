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

import com.proclos.colibriweb.olap.LayoutRepair;
import com.proclos.colibriweb.olap.StoredLayoutRepair;
import com.proclos.colibriweb.system.IMigration;

import jakarta.persistence.EntityManager;

/**
 * Repairs the stored layouts of all views and dashboard views in their present format ({@link LayoutRepair};
 * resource/doc-internal/plans/view-layout-storage.md, phase 1): stale dynIds rewritten by name or dropped, the
 * expansions the loader ignores removed (stage: 2.7 million empty ones), one active entry per dimension. What a View
 * shows stays the same. Logged per view, committed per view; idempotent, so an interrupted run continues.
 */
public class M41 implements IMigration {

    private static final Logger log = LogManager.getLogger(M41.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            StoredLayoutRepair.run(manager, null, "M41", true);
            return true;
        } catch (Exception e) {
            log.error("M41 failed: " + e.getMessage(), e);
            return false;
        }
    }
}

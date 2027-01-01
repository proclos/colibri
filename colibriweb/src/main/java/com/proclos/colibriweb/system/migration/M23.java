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

public class M23 implements IMigration {

	private static final Logger log = LogManager.getLogger(M23.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            // Drop old column if it exists
            manager.createNativeQuery("alter table chartviewsetting drop column if exists datalevel").executeUpdate();
            // Add new columns with default value 0
            manager.createNativeQuery("alter table chartviewsetting add column if not exists columnlevel integer default 0").executeUpdate();
            manager.createNativeQuery("alter table chartviewsetting add column if not exists rowlevel integer default 0").executeUpdate();
            return true;
        } catch (Exception e) {
            log.error("Migration M23 failed: " + Errors.describe(e), e);
            return false;
        }
    }

}

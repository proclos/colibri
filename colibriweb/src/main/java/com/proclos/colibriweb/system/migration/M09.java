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

import jakarta.persistence.EntityManager;

import com.proclos.colibriweb.system.IMigration;

public class M09 implements IMigration {

	private static final Logger log = LogManager.getLogger(M09.class);

	@Override
	public boolean migrate(EntityManager manager) {
		try {
			manager.createNativeQuery("drop table if exists tag_component").executeUpdate();
			manager.createNativeQuery("drop table if exists tag").executeUpdate();
			return true;
		}
		catch (Exception e) {
			log.error("Migration M09 failed: " + Errors.describe(e), e);
			return false;
		}
	}

}

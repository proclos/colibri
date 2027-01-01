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

import jakarta.persistence.EntityManager;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.UserFavorit;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.system.IMigration;

public class M00 implements IMigration {

	private static final Logger log = LogManager.getLogger(M00.class);

	@Override
	public boolean migrate(EntityManager manager) {
		try { // model updates
			manager.createNativeQuery("update producercompany set externalId = concat(companyNumber,'-',system) where externalId is null").executeUpdate();
			manager.createNativeQuery("alter table variable alter column value type text").executeUpdate();
			// favoriten
			List<UserFavorit> ufs = manager.createQuery("from UserFavorit f where f.clazz is null", UserFavorit.class).getResultList();
			for (UserFavorit u : ufs) {
				if (manager.find(Project.class, u.getFavId()) != null) {
					u.setClazz(Project.class.getSimpleName());
				} else if (manager.find(View.class, u.getFavId()) != null) {
					u.setClazz(View.class.getSimpleName());
				} else {
					u.setClazz("DashBoard");
				}
			}
			return true;
		} catch (Exception e) {
			log.error("Migration M00 failed: " + Errors.describe(e), e);
			return false;
		}
	}

}

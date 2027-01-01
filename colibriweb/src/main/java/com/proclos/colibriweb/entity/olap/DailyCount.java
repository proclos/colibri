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

package com.proclos.colibriweb.entity.olap;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.hibernate.Session;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.modules.EntityCriteria;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaQuery;

@Entity
public class DailyCount extends BaseEntity {

	private static final Logger log = LogManager.getLogger(DailyCount.class);

	private static final long serialVersionUID = -2435427154296488303L;

	private Long objId;
	private Integer number = 0;

	public DailyCount() {
	}

	public DailyCount(Long objId) {
		this.objId = objId;
	}

	public Long getObjId() {
		return objId;
	}

	public void setObjId(Long objId) {
		this.objId = objId;
	}

	public Integer getNumber() {
		return number;
	}

	public void setNumber(Integer number) {
		this.number = number;
	}

	public static Integer getNextNumber(EntityManager manager, Long objId) {
		Integer ret = 0;

		try {
			Session session = manager.unwrap(Session.class);
			CriteriaQuery<DailyCount> hqlCriteria = session.getCriteriaBuilder().createQuery("from DailyCount", DailyCount.class);
			EntityCriteria<DailyCount> criteria = new EntityCriteria<>(manager, hqlCriteria);
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("active"), true));
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("ibjId"), objId));
			TypedQuery<DailyCount> query = session.createQuery(criteria.applyCriteria());
			query.setFlushMode(FlushModeType.COMMIT);
			DailyCount result = query.getSingleResult();
			if (result == null) {
				result = new DailyCount(objId);
				manager.persist(result);
			}

			LocalDate today = LocalDate.now();
			LocalDate lastMod = result.getModificationDate() != null ? result.getModificationDate().atZone(ZoneId.systemDefault()).toLocalDate() : null;
			if (lastMod == null || !today.equals(lastMod)) {
				result.setModificationDate(Instant.now());
				result.setNumber(0);
			}
			ret = result.getNumber() + 1;
			result.setNumber(ret);

		} catch (Exception e) {
			log.warn("DailyCount.getNextNumber failed: " + Errors.describe(e), e);
			return null;
		}

		return ret;
	}

}

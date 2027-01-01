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

import org.hibernate.Session;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.modules.EntityCriteria;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaQuery;

@Entity
public class ObjectCount extends BaseEntity {

	private static final Logger log = LogManager.getLogger(ObjectCount.class);

	private static final long serialVersionUID = 6866626892011967185L;
	private Long objId;
	private String partId;
	private Integer number = 0;
	
	public ObjectCount() {}
	public ObjectCount(Long objId,String partId) {
		this.objId = objId;
		this.partId = partId;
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
	
	public static Integer getNextNumber(EntityManager manager,Long objId,String partId) {
		Integer ret = 0;
		
		try {
			Session session = manager.unwrap(Session.class);
			CriteriaQuery<ObjectCount> hqlCriteria = session.getCriteriaBuilder().createQuery("from ObjectCount", ObjectCount.class);
			EntityCriteria<ObjectCount> criteria = new EntityCriteria<>(manager, hqlCriteria);			
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("active"), true));
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("ibjId"),objId));
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("partId"),partId));
			TypedQuery<ObjectCount> query = session.createQuery(criteria.applyCriteria());
			query.setFlushMode(FlushModeType.COMMIT);
			ObjectCount result = query.getSingleResult();
			if (result == null) {
				result = new ObjectCount(objId,partId);
				result.setNumber(1);
				manager.persist(result);
				manager.flush(); //necessary to ensure this is written to disk immediately 
				return 1;
			} 
			ret = result.getNumber() + 1;
			result.setNumber(ret);
			manager.flush(); //necessary to ensure this is written to disk immediately 
			 
		} catch (Exception e) {
			log.warn("ObjectCount.getNextNumber failed: " + Errors.describe(e), e);
			return null;
		}
		
		return ret;
	}
	public String getPartId() {
		return partId;
	}
	public void setPartId(String partId) {
		this.partId = partId;
	}
	
}

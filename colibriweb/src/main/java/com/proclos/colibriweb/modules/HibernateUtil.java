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

package com.proclos.colibriweb.modules;

import java.util.List;

import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.proxy.HibernateProxy;

import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.undo.UndoRecorder;

import jakarta.persistence.EntityManager;

public class HibernateUtil {

	public static Session getSession(EntityManager entityManager) {
		return (Session) entityManager.getDelegate();
	}

	public static <S extends IBaseEntity> S checkManaged(EntityManager manager, S entity) {
		UndoRecorder.touch(entity);
		S result = getManagedReference(manager, entity);
		return checkMerge(manager, result);
	}

	public static <S extends IBaseEntity> S checkMerge(EntityManager manager, S entity) {
		if (entity != null) {
			if (entity.isNew()) { // temp id
				entity.setId(null);
				manager.persist(entity);
				UndoRecorder.created(entity);
			} else {
				UndoRecorder.touch(entity);
			}
			if (!manager.contains(entity)) {
				entity = manager.merge(entity);
			}
		}
		return entity;
	}

	public static <S extends IBaseEntity> S checkMerge(EntityManager manager, S entity, List<S> list) {
		if (entity != null) {
			if (entity.isNew()) { // temp id
				entity.setId(null);
				manager.persist(entity);
				UndoRecorder.created(entity);
			} else {
				UndoRecorder.touch(entity);
			}
			if (!manager.contains(entity)) {
				int index = list != null ? list.indexOf(entity) : -1;
				entity = manager.merge(entity);
				if (list != null && index >= 0) {
					list.set(index, entity);
				}
			}
		}
		return entity;
	}

	public static <S extends IBaseEntity> List<S> checkMerge(EntityManager manager, List<S> entities) {
		List<S> list = new java.util.ArrayList<>(entities);
		entities.forEach(e -> checkMerge(manager, e, list));
		return list;
	}

	public static <S extends IBaseEntity> S getManagedReference(EntityManager manager, S entity) {
		if (entity == null || entity.isNew() || manager.contains(entity)) {
			return entity;
		}
		Class<? extends S> entityClass = (Class<? extends S>) Hibernate.getClass(entity);
		return entityClass.cast(manager.find(entityClass, entity.getId()));
	}

	public static <S extends IBaseEntity> List<S> getManagedReference(EntityManager manager, List<S> entities) {
		if (entities == null) {
			return null;
		}
		List<S> list = new java.util.ArrayList<>(entities.size());
		for (S entity : entities) {
			list.add(getManagedReference(manager, entity));
		}
		return list;
	}

	@SuppressWarnings("unchecked")
	public static <S> S unproxy(S proxied) {
		S entity = proxied;
		if (entity instanceof HibernateProxy) {
			Hibernate.initialize(entity);
			entity = (S) ((HibernateProxy) entity).getHibernateLazyInitializer().getImplementation();
		}
		return entity;
	}

}

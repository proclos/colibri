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

package com.proclos.colibriweb.util;

import com.proclos.etl.core.util.Errors;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.IBaseEntity;

public class EntityUtil {

	private static final EntityUtil instance = new EntityUtil();
	private static final Logger log = LogManager.getLogger(EntityUtil.class);

	public static EntityUtil getInstance() {
		return instance;
	}

	public List<Field> getAllFields(Class<?> clazz) {
		List<Field> result = new ArrayList<Field>();
		for (Field f : clazz.getDeclaredFields()) {
			result.add(f);
		}
		Class<?> c = clazz;
		while (c != null && !c.equals(BaseEntity.class)) {
			c = c.getSuperclass();
			if (c != null) {
				for (Field f : c.getDeclaredFields()) {
					result.add(f);
				}
			}
		}
		return result;
	}
	
	public <T extends BaseEntity> Collection<?> getCollection(T entity, String fieldName) {
		Field field = getField(entity.getClass(), fieldName);
		try {
			String getMethodName = "get" + field.getName().substring(0, 1).toUpperCase() + field.getName().substring(1);
			Method getMethod = entity.getClass().getMethod(getMethodName);
			Object fieldObject = getMethod.invoke(entity);
			if (fieldObject instanceof Collection) {
				Collection<?> collection = (Collection<?>) fieldObject;
				return collection;
			}
			return null;
		}
		catch (Exception e) {
			log.error("Collection get error on entity of class " + entity.getClass().getCanonicalName() + " on Field " + field.getName() + ": " + Errors.describe(e), Errors.internal(e));
		}
		return null;
	}

	public Field getField(Class<?> clazz, String fieldName) {
		if (fieldName.contains(".")) {
			String pathElement = fieldName.substring(0, fieldName.indexOf("."));
			String path = fieldName.substring(fieldName.indexOf(".") + 1);
			Field f = getField(clazz, pathElement);
			if (f != null) {
				if (f.getGenericType() instanceof ParameterizedType) {
					ParameterizedType t = (ParameterizedType) f.getGenericType();
					return getField((Class<?>) t.getActualTypeArguments()[0], path);
				} else {
					return getField(f.getType(), path);
				}
			}
			else {
				log.error("Class " + clazz.getCanonicalName() + " does not have field " + pathElement);
				return null;
			}
		}
		return searchField(clazz, fieldName);
	}

	public Field searchField(Class<?> clazz, String name) {
		Field f = null;
		Class<?> c = clazz;
		while (f == null && c != null) {
			try {
				f = c.getDeclaredField(name);
			}
			catch (Exception e) {
				// not declared here: the superclass is searched
			}
			;
			c = c.getSuperclass();
		}
		return f;
	}
	
	public <T extends IBaseEntity> Object invokeGetter(T entity, Field field) throws Exception {
		String getMethodName = "get" + field.getName().substring(0, 1).toUpperCase() + field.getName().substring(1);
		Method getMethod = entity.getClass().getMethod(getMethodName);
		Object fieldObject = getMethod.invoke(entity);
		return fieldObject;
	}
	
	public <T extends IBaseEntity> void invokeSetter(T entity, Field field, Object value) throws Exception {
		Class<?> fieldClazz = field.getType();
		String setMethodName = "set" + field.getName().substring(0, 1).toUpperCase() + field.getName().substring(1);
		Method setMethod = entity.getClass().getMethod(setMethodName, new Class<?>[] { fieldClazz });
		setMethod.invoke(entity, value);
	}

	public <T extends IBaseEntity> void setField(T entity, String fieldName, Object value, Set<String> filter) {
		for (Field field : getAllFields(entity.getClass())) {
			try {
				Class<?> fieldClazz = field.getType();
				if (field.getName().equals(fieldName)) {
					invokeSetter(entity, field, value);
				}
				else if ((BaseEntity.class.isAssignableFrom(fieldClazz) || Collection.class.isAssignableFrom(fieldClazz)) && filter.contains(field.getName())) {
					Object fieldObject = invokeGetter(entity, field);
					if (fieldObject instanceof Collection) {
						Collection<?> collection = (Collection<?>) fieldObject;
						for (Object o : collection) {
							if (o instanceof BaseEntity) {
								setField((BaseEntity) o, fieldName, value, filter);
							}
						}
					}
					else {
						setField((BaseEntity) fieldObject, fieldName, value, filter);
					}
				}
			}
			catch (Exception e) {
				log.error("Field set error on entity of class " + entity.getClass().getCanonicalName() + " on Field " + field.getName() + ": " + Errors.describe(e), Errors.internal(e));
			}
		}
	}
	
	public static boolean equalsEntity(BaseEntity e1, BaseEntity e2) {
		if (e1 == null && e2 == null) {
			return true;
		}
		if (e1 == null && e2 != null) {
			return false;
		}
		if (e1 != null && e2 == null) {
			return false;
		}
		if (e1.getId() != null && e2.getId() != null) {
			return e1.getId().longValue() == e2.getId().longValue();
		}
		return e1.equals(e2);
	}

}

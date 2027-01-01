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

package com.proclos.colibriweb.system;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

/**
 * Wrapper class for an annotation
 * 
 * @author Bernhard Hablesreiter
 * 
 * @param <T>
 *            The type of the annotation
 */
public class ColibriAnnotationInfo<T extends Annotation> {
	private T annotation;
	private String classAnnotationName;
	private Class<?> declaringClass;
	private String name;
	private Method readMethod;
	private Class<?> type;

	/**
	 * Creates a new instance of AnnotationInfo
	 * 
	 * @param declaringClass
	 *            the declaring class
	 * @param name
	 *            the name
	 * @param type
	 *            the type
	 * @param annotation
	 *            the annotation
	 */
	public ColibriAnnotationInfo(Class<?> declaringClass, String name, Method readMethod, Class<?> type, T annotation) {
		super();
		this.declaringClass = declaringClass;
		this.name = name;
		this.type = type;
		this.annotation = annotation;
		this.readMethod = readMethod;
	}

	public T getAnnotation() {
		return annotation;
	}

	public String getClassAnnotationName() {
		return classAnnotationName;
	}

	public Class<?> getDeclaringClass() {
		return declaringClass;
	}

	public String getName() {
		return name;
	}

	public Class<?> getType() {
		return type;
	}

	public void setClassAnnotationName(String classAnnotationName) {
		this.classAnnotationName = classAnnotationName;
	}

	@Override
	public String toString() {
		return new StringBuilder().append("name=").append(name).append(", declaringClass=").append(declaringClass).append(", type=").append(type).append(", annotation=").append(annotation).toString();
	}

	public Method getReadMethod() {
		return readMethod;
	}

	public void setReadMethod(Method readMethod) {
		this.readMethod = readMethod;
	}
}
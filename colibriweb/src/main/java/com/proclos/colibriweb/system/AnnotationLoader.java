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

import com.proclos.etl.core.util.Errors;

import java.beans.BeanInfo;
import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import io.github.classgraph.MethodInfo;
import io.github.classgraph.MethodInfoList;
import io.github.classgraph.ScanResult;

public class AnnotationLoader {
	private static final Logger logger = LogManager.getLogger(AnnotationLoader.class);

	public AnnotationLoader() {
	};

	public static PropertyDescriptor getPropertyDescriptor(Method method) {
		try {
			Class<?> clazz = method.getDeclaringClass();
			BeanInfo info = Introspector.getBeanInfo(clazz);
			PropertyDescriptor[] props = info.getPropertyDescriptors();
			for (PropertyDescriptor pd : props) {
				if (method.equals(pd.getWriteMethod()) || method.equals(pd.getReadMethod())) {
					return pd;
				}
			}
		} catch (IntrospectionException e) {
			logger.warn("AnnotationLoader.getPropertyDescriptor failed: " + Errors.describe(e), e);
		} catch (Exception e) {
			logger.warn("Property descriptor not read: " + Errors.describe(e), e);
		}

		return null;
	}

	/**
	 * Returns a list of annotation infos for the specified annotation class
	 * 
	 * @param annotationClass
	 *            the annotation class
	 * @return a list of annotation infos for the specified annotation class
	 * @throws Exception
	 *             on error
	 */
	public <T extends Annotation> List<ColibriAnnotationInfo<T>> getAnnotations(Class<T> annotationClass) throws Exception {
		String pkg = "com.proclos.colibriweb.entity";
		logger.info("Loading annotations: " + annotationClass.getName());
		List<ColibriAnnotationInfo<T>> annotations = new ArrayList<ColibriAnnotationInfo<T>>();

		try (ScanResult scanResult = new ClassGraph()
				.enableAllInfo()
				.acceptPackages(pkg)
				.scan()) { // Start the scan
			for (ClassInfo classInfo : scanResult.getClassesWithMethodAnnotation(annotationClass)) {
				if (!classInfo.isInterface() && !classInfo.isAbstract()) {
					MethodInfoList clazzMethods = classInfo.getMethodInfo();
					for (MethodInfo mi : clazzMethods) {
						if (!mi.isDefault()) { // we have a problem with overridden interface default methods
							Method readMethod = mi.loadClassAndGetMethod();
							T annotation = readMethod.getAnnotation(annotationClass);
							if (annotation != null) {
								PropertyDescriptor propertyDescriptor = getPropertyDescriptor(readMethod);
								if (propertyDescriptor != null) {
									Class<?> type = propertyDescriptor.getPropertyType();
									ColibriAnnotationInfo<T> annotationInfo = new ColibriAnnotationInfo<T>(classInfo.loadClass(), propertyDescriptor.getName(), readMethod, type, annotation);
									annotations.add(annotationInfo);
								}
							}
						}
					}
				}
			}
		}
		return annotations;
	}
}

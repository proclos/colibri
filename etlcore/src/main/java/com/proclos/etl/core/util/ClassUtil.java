/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.util;

import java.util.ArrayList;

public class ClassUtil {

	public static ArrayList<Class<?>> getAllInterfaces(Class<?> implementingClass) {
		Class<?> aClass = implementingClass;
		ArrayList<Class<?>> results = new ArrayList<Class<?>>();
		while (aClass != null) {
			for (Class<?> i : aClass.getInterfaces()) {
				results.add(i);
			}
			aClass = aClass.getSuperclass();
		}
		return results;
	}

	public static boolean implementsInterface(Class<?> implementingClass, Class<?> myInterface) {
		ArrayList<Class<?>> interfaces = getAllInterfaces(implementingClass);
		for (Class<?> aInterface : interfaces) {
			if (aInterface.equals(myInterface))
				return true;
		}
		return false;
	}

}

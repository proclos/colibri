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

package com.proclos.etl.components.function;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.core.util.Errors;

import java.lang.reflect.Method;

import com.proclos.etl.components.config.function.JavaConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class Java extends Function {

	private static final Logger log = LogManager.getLogger(Java.class);

	private String className;
	private String methodName;
	private Method method = null;
	private Object object = null;
	private Class<?>[] constructorParam = null;
	private Class<?> transformClass = null;
	private String[] classInputNames = null;
	private String[] classInputTypes = null;
	private Object[] classInputValues = null;
	private String[] methodInputNames = null;
	private String[] methodInputTypes = null;
	private Object[] methodInputValues = null;

	public Java() {
		setConfigurator(new JavaConfigurator());
	}

	public JavaConfigurator getConfigurator() {
		return (JavaConfigurator) super.getConfigurator();
	}

	protected Object transform(Row values) throws FunctionException {
		return getResult(values);
	}

	private Object[] assignValues(Row row, String[] inputNames, String[] inputTypes, Object[] inputValues) throws FunctionException {
		try {
			Object[] result = new Object[inputValues.length];
			for (int i = 0; i < inputValues.length; i++) {
				if (inputValues[i] == null) {// variable input
					IColumn column = row.getColumn(inputNames[i]);
					if (column != null) {
						result[i] = convert(column);
					}
				} else {
					Column c = new Column(inputNames[i]);
					c.setValueType(getClassesForTypes(inputTypes)[i]);
					c.setValue(inputValues[i]);
					result[i] = convert(c);
				}
			}
			return result;
		} catch (Exception e) {
			throw new FunctionException(e);
		}
	}

	private Method getMethod() throws FunctionException {
		try {
			if (method == null) {
				Class<?>[] methodParamTypes = getClassesForTypes(methodInputTypes);
				method = transformClass.getMethod(methodName, methodParamTypes);
			}
		} catch (NoSuchMethodException e) {
			throw new FunctionException("No method " + methodName + " found in class " + className);
		}
		return method;
	}

	private Object getResult(Row row) throws FunctionException {
		// try to instantiate with a constructor having the input as parameter. This is rather costly in performance!
		try {
			if (object == null) {
				constructorParam = getClassesForTypes(classInputTypes);
				try {
					object = transformClass.getConstructor(constructorParam).newInstance(assignValues(row, classInputNames, classInputTypes, classInputValues));
				} catch (Exception e) {
					// fail silent and try static mode. set object to some non null value.
					object = "static";
				}
			} else if (getConfigurator().getVariableClassInputCount() > 0) {// if there are variables, construct a new object on them
				object = transformClass.getConstructor(constructorParam).newInstance(assignValues(row, classInputNames, classInputTypes, classInputValues));
			}
			return getMethod().invoke(object, assignValues(row, methodInputNames, methodInputTypes, methodInputValues));

		} catch (Exception e) {
			throw new FunctionException(e);
		}
	}

	public Class<?> getValueType() {
		Class<?> result = null;
		try {
			result = getMethod().getReturnType();
		} catch (Exception e) {
			log.debug("Return type of the Java function not known: " + Errors.describe(e));
		}
		return result;
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, true);
	}

	protected void validateParameters() throws ConfigurationException {
		try {
			className = getConfigurator().getClassName();
			methodName = getConfigurator().getMethodName();
			classInputNames = getConfigurator().getClassInputNames();
			classInputTypes = getConfigurator().getClassInputTypes();
			classInputValues = getConfigurator().getClassInputValues();
			methodInputNames = getConfigurator().getMethodInputNames();
			methodInputTypes = getConfigurator().getMethodInputTypes();
			methodInputValues = getConfigurator().getMethodInputValues();
			transformClass = Class.forName(className);
		} catch (ClassNotFoundException e) {
			throw new ConfigurationException("Class not found: " + Errors.describe(e), e);
		} catch (Exception e) {
			throw new ConfigurationException("Unexpected Exception: " + Errors.describe(e), e);
		}
	}
}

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

package com.proclos.etl.components.config.function;


import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.function.FunctionConfigurator;
import com.proclos.etl.core.config.function.InputInfo;

public class JavaConfigurator extends FunctionConfigurator {


	private InputInfo classInfo;
	private InputInfo methodInfo;
	private String methodName;
	private String className;
	private int varClassInputs = -1;
	private int varMethodInputs = -1;

	public void configure() throws ConfigurationException {
		super.configure();
		className = getParameter("class", null);
		methodName = getParameter("method", null);
		if ((className == null) || (methodName == null)) {
			throw new ConfigurationException("'class' and 'method' have to be set as parameters");
		}
		classInfo = new InputInfo(getChildren(getXML(), "input"), "class");
		methodInfo = new InputInfo(getChildren(getXML(), "input"), "method");
	}

	private String[] concat(String[] a, String[] b) {
		String[] c = new String[a.length + b.length];
		for (int i = 0; i < a.length; i++) {
			c[i] = a[i];
		}
		for (int i = 0; i < b.length; i++) {
			c[i + a.length] = b[i];
		}
		return c;
	}

	public String[] getClassInputNames() throws ConfigurationException {
		return classInfo.getInputNames();
	}

	public String[] getClassInputValues() throws ConfigurationException {
		return classInfo.getInputValues();
	}

	public String[] getClassInputTypes() throws ConfigurationException {
		return classInfo.getInputTypes();
	}

	public String[] getMethodInputNames() throws ConfigurationException {
		return methodInfo.getInputNames();
	}

	public String[] getMethodInputValues() throws ConfigurationException {
		return methodInfo.getInputValues();
	}

	public String[] getMethodInputTypes() throws ConfigurationException {
		return methodInfo.getInputTypes();
	}

	private int getVariableInputCount(String[] values) {
		int count = 0;
		for (int i = 0; i < values.length; i++) {
			if (values[i] == null)
				count++;
		}
		return count;
	}

	public int getVariableClassInputCount() throws ConfigurationException {
		if (varClassInputs < 0)
			varClassInputs = getVariableInputCount(getClassInputValues());
		return varClassInputs;
	}

	public int getVariableMethodInputCount() throws ConfigurationException {
		if (varMethodInputs < 0)
			varMethodInputs = getVariableInputCount(getMethodInputValues());
		return varMethodInputs;
	}

	public String getClassName() throws ConfigurationException {
		return className;
	}

	public String getMethodName() throws ConfigurationException {
		return methodName;
	}

	public String[] getInputNames() {
		return concat(classInfo.getInputNames(), methodInfo.getInputNames());
	}

	public String[] getInputValues() {
		return concat(classInfo.getInputValues(), methodInfo.getInputValues());
	}

	public String[] getInputTypes() {
		return concat(classInfo.getInputTypes(), methodInfo.getInputTypes());
	}

	public String[] getAliases() {
		return concat(classInfo.getAliases(), methodInfo.getAliases());
	}
}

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.Row;
import com.proclos.joc.ICell;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class OlapData extends Function {

	private IOLAPConnection connection;
	private String cubeName;

	private IDimension[] dims;
	private ICube cube;
	private List<HashMap<String, IElement>> maps;

	private void initOlapData() throws ComponentRuntimeException {
		maps = new ArrayList<HashMap<String, IElement>>();
		IDatabase db = connection.getDatabase(false, true);
		cube = db.getCubeByName(cubeName);
		if (cube == null) {
			throw new ComponentRuntimeException("Cube " + cubeName + " does not exist in connection " + connection.getName());
		}
		dims = cube.getDimensions();

		for (int i = 0; i < dims.length; i++) {
			maps.add(new HashMap<String, IElement>());
		}
	}

	@Override
	protected Object transform(Row inputs) throws FunctionException {

		try {
			if (maps == null) {
				initOlapData();
			} else {
				if (dims == null || cube == null)
					throw new ComponentRuntimeException("An error occured while trying to read the cube " + cubeName
							+ " the first time, please check the previous warning for more information.");
			}

			if (dims.length != inputs.getColumns().size())
				throw new ComponentRuntimeException("Number of dimensions does not match with the number of inputs");

			IElement[] elements = new IElement[inputs.getColumns().size()];
			for (int i = 0; i < inputs.getColumns().size(); i++) {
				String elementName = inputs.getColumn(i).getValueAsString();
				IElement element = maps.get(i).get(elementName);
				if (element == null) {
					if (!maps.get(i).containsKey(elementName)) {
						element = dims[i].getElementByName(elementName);
						maps.get(i).put(elementName, element);
						if (element == null) {
							throw new ComponentRuntimeException("Element " + elementName + " does not exist in dimension " + dims[i].getName());
						}
					} else {
						throw new ComponentRuntimeException("Element " + elementName + " does not exist in dimension " + dims[i].getName());
					}
				}
				elements[i] = element;

			}
			ICell cell = cube.getCell(elements);
			return cell.getValue();
		} catch (ComponentRuntimeException e) {
			throw new FunctionException(e.getMessage());
		}
	}

	public void close() {
		if (maps != null) {
			maps.clear();
		}
		maps = null;
		dims = null;
		cube = null;
	}

	protected void validateParameters() throws ConfigurationException {

		String connectionName = getParameter("connection", "");
		if (connectionName.isEmpty()) {
			throw new ConfigurationException("Connection parameter can not be empty.");
		}
		String locatorstr = this.getLocator().getRootName() + ".connections." + connectionName;
		Locator locator = Locator.parse(locatorstr);
		connection = (IOLAPConnection) getContext().getComponent(locator);

		cubeName = getParameter("cube", "");
		if (cubeName.isEmpty())
			throw new ConfigurationException("Cube parameter can not be empty.");
	}

	public void init() throws InitializationException {
		try {
			super.init();
			// add to Connection Manager for dependency graph
			ConnectionManager manager = new ConnectionManager();
			addManager(manager);
			manager.add(connection);
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

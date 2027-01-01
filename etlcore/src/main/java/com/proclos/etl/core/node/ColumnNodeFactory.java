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

package com.proclos.etl.core.node;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.proclos.joc.IAttribute;

public class ColumnNodeFactory {

	private static final ColumnNodeFactory instance = new ColumnNodeFactory();

	public static final ColumnNodeFactory getInstance() {
		return instance;
	}

	public AttributeNode createAttributeNode(IAttribute definition, IColumn input) {
		AttributeNode node = new AttributeNode(definition.getName());
		node.setInput(input);
		node.setDefinition(definition);
		return node;
	}

	public LevelNode createLevelNode(String name, IColumn input) {
		LevelNode node = new LevelNode(name);
		node.setInput(input);
		return node;
	}

	public CoordinateNode createCoordinateNode(String name, IColumn input) {
		CoordinateNode node = new CoordinateNode(name);
		node.setInput(input);
		return node;
	}

	public ValueNode createValueNode(String target, String name, IColumn input) {
		ValueNode node = new ValueNode(name, target);
		node.setInput(input);
		return node;
	}

	public RelationalNode createRelationalNode(String name, IColumn input) {
		RelationalNode node = new RelationalNode(name);
		node.setInput(input);
		return node;
	}

	public <T extends ColumnNode> List<T> getDynamicColumns(Class<T> clazz, Row fixedColumns, Row processorColumns, String includeExp, String excludeExp)
			throws RuntimeException {
		try {
			Row result = new Row();
			if (excludeExp != null && includeExp == null) {
				includeExp = "."; // include all available columns (except fixed) before excluding
			}
			Set<String> existingInputNames = new HashSet<String>();
			for (ColumnNode c : fixedColumns.getColumns(ColumnNode.class)) {
				existingInputNames.add(c.getInputName());
			}
			if (includeExp != null) {
				Pattern includePattern = Pattern.compile(includeExp);
				for (IColumn c : processorColumns.getColumns()) {
					if (includePattern.matcher(c.getName()).find() && !fixedColumns.containsColumn(c.getName()) && !existingInputNames.contains(c.getName())) {
						IColumn tCol = clazz.getDeclaredConstructor().newInstance();
						tCol.mimic(c);
						result.addColumn(tCol);
					}
				}
			}
			if (excludeExp != null) {
				Pattern excludePattern = Pattern.compile(excludeExp);
				for (IColumn c : processorColumns.getColumns()) {
					if (excludePattern.matcher(c.getName()).find() && !fixedColumns.containsColumn(c.getName()) && !existingInputNames.contains(c.getName())) {
						result.removeColumn(c.getName());
					}
				}
			}
			return result.getColumns(clazz);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

}

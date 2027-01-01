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

package com.proclos.etl.core.source.processor;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.LevelNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ConsolidationMode;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * Generates a tree representation (internally used by tree based sources) by interpreting a column based input as a specific view of a tree. Note: Only information available in
 * the flat input can be used for building the tree.
 * 
 * @author Christian Schwarzinger
 *
 */
public class TreeBuildProcessor extends IdProcessor implements ITreeProcessor {

	private ITreeManager manager;
	private ElementType globalElementType = ElementType.ELEMENT_NUMERIC;
	private boolean skipEmptyLevel = false;
	private Views view;
	private String name;
	private String defaultElement;
	private String defaultParentElement;
	private List<AttributeNode> attributes;
	private final Map<String, IAttribute> attributesByName = new HashMap<>();
	private ConsolidationMode mode = ConsolidationMode.MULTIPLE;
	private static final Logger log = LogManager.getLogger(TreeBuildProcessor.class);

	private double convertToDouble(Row row, int pos) {
		if (pos < row.size()) {
			try {
				return Double.parseDouble(row.getColumn(pos).getValueAsString());
			} catch (Exception e) {
				// not a number: the default below
			}
		}
		return 1;
	}

	private ElementType getAttributeType(IColumn column) {
		if (column instanceof AttributeNode)
			return ((AttributeNode) column).getDefinition().getType();
		else
			return ElementType.ELEMENT_STRING;
	}

	public TreeBuildProcessor(IProcessor sourceProcessor, Views view) {
		super(sourceProcessor);
		this.name = sourceProcessor.getName();
		this.view = view;
	}

	protected void init() throws ComponentRuntimeException {
		this.manager = new TreeManager(name);
		this.manager.setConsolidationMode(mode);
		// add all attribute defintions even if source is empty)
		if (attributes != null) {
			for (AttributeNode c : attributes) {
				manager.addAttribute(c.getName(), c.getDefinition().getType());
			}
		}
	}

	public void setGlobalElementType(ElementType globalElementType) {
		this.globalElementType = globalElementType;
	}

	public void setSkipEmptyLevel(boolean skipEmptyLevel) {
		this.skipEmptyLevel = skipEmptyLevel;
	}

	public void setDefaultElement(String defaultElement) {
		this.defaultElement = defaultElement;
	}

	public void setDefaultParentElement(String defaultParentElement) {
		this.defaultParentElement = defaultParentElement;
	}

	private String getValues(Row row) {
		StringBuffer names = new StringBuffer();
		for (int j = 0; j < row.size(); j++) {
			IColumn c = row.getColumn(j);
			names.append(c.getValueAsString() + ",");
		}
		names.deleteCharAt(names.length() - 1);
		return names.toString();
	}

	public void setAttributes(List<AttributeNode> attributes) throws ComponentRuntimeException {
		this.attributes = attributes;
	}

	/** The tree's attribute of a column's name; looked up once per name, as the lookup normalizes it. */
	private IAttribute getAttribute(ITreeManager manager, String name) {
		return attributesByName.computeIfAbsent(name, manager::getAttributeByName);
	}

	private void addAttributeValue(ITreeManager manager, String attribute, IElement element, Object value) {
		IAttribute att = getAttribute(manager, attribute);
		if (att != null) {
			manager.addAttributeValue(att, element, value);
		}
	}

	protected void generateFHWAFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {
		Row row = processor.next();
		while (row != null) {
			try {
				ITreeElement parent = null;
				List<LevelNode> levels = row.getColumns(LevelNode.class);
				for (int i = 0; i < levels.size(); i++) {
					LevelNode cn = levels.get(i);
					// take value from the result set, where the column points to.
					String name = cn.getValueAsString();
					if (name.trim().isEmpty()) {
						if (!skipEmptyLevel) {
							// Check if after empty node a lower level has a filled node
							for (int j = i + 1; j < levels.size(); j++) {
								LevelNode ln = levels.get(j);
								if ((ln.getValue()) != null && !ln.getValue().toString().trim().isEmpty()) {
									log.warn("In transform " + processor.getName() + " value " + ln.getValueAsString() + " of " + ln.getName()
											+ " has empty parent and is therefor ignored. Use a default value in the source to fix this.");
									break;
								}
							}
							break;
						}
					}
					// Ignore node if equal name as parent node
					else if (parent != null && name.equals(parent.getName())) {
						log.debug("Ignore consolidation of node " + name + " to parent with same name");
					} else {
						ITreeElement tn = manager.provideElement(name, globalElementType);
						manager.addConsolidation(parent, tn, cn.getWeight());
						Row attributes = cn.getAttributes();
						for (AttributeNode c : attributes.getColumns(AttributeNode.class)) {
							// check if there is a definition.
							IAttribute a = getAttribute(manager, c.getName());
							if (a == null)
								throw new ComponentRuntimeException("Internal Error: Attribute " + c.getName() + " not existing in transform " + processor.getName());
							manager.addAttributeValue(a, tn, c.getValue());
						}
						parent = tn;
					}
				}
			} catch (Exception e) {
				fail(log, "Failed to build tree from data " + getValues(row) + " in transform " + processor.getName() + ": " + Errors.describe(e), Errors.internal(e));
			}
			row = processor.next();
		}
	}

	protected void generateFHWFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {
		Row row = processor.next();
		while (row != null) {
			IElement parent = null;
			for (int i = 0; i < row.size(); i += 2) {
				String name = row.getColumn(i).getValueAsString();
				if (!name.trim().isEmpty()) {
					Double weight = 1.0;
					if (i > 1)
						weight = convertToDouble(row, i - 1);
					// see if there is
					IElement tn = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
					if (parent != null)
						manager.addConsolidation(parent, tn, weight);
					parent = tn;
				}
			}
			row = processor.next();
		}
	}

	protected void generateFHFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {
		Row row = processor.next();
		while (row != null) {
			IElement parent = null;
			for (int i = 0; i < row.size(); i++) {
				String name = row.getColumn(i).getValueAsString();
				if (!name.trim().isEmpty()) {
					// name = name.trim();
					// see if there is
					IElement tn = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
					if (parent != null)
						manager.addConsolidation(parent, tn, 1.0);
					parent = tn;
				}
			}
			row = processor.next();
		}
	}

	protected void generatePCWFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {
		Row row = processor.next();
		while (row != null) {
			String parentName = row.getColumn(0).getValueAsString();
			String childName = row.getColumn(1).getValueAsString();
			String type = row.getColumn(3).getValueAsString();
			IElement parent = null;
			if (!parentName.trim().isEmpty()) {
				parent = manager.getElement(parentName);
				if (parent == null) { // if parent element is not defined as child yet the default element type Numeric is assigned
					parent = manager.provideElement(parentName, ElementType.ELEMENT_NUMERIC);
				}
			}
			if (!childName.trim().isEmpty()) {
				double weight = convertToDouble(row, 2);
				IElement child = manager.provideElement(childName, getElementType(type));
				manager.addConsolidation(parent, child, weight);
				for (int i = 3; i < row.size(); i++) {
					addAttributeValue(manager, row.getColumn(i).getName(), child, row.getColumn(i).getValue());
				}
			}
			row = processor.next();
		}
	}

	protected void generateEAFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {
		Row row = processor.next();
		List<Attribute> attributesList = new ArrayList<Attribute>();
		if (row != null && attributes == null) { // add attribute definitions once
			for (int i = 1; i < row.size(); i++) {
				attributesList.add(manager.addAttribute(row.getColumn(i).getName(), getAttributeType(row.getColumn(i))));
			}
		}
		while (row != null) {
			String elementName = row.getColumn(0).getValueAsString();
			if (!elementName.trim().isEmpty()) {
				// create with condolidation on root level
				IElement element = manager.provideElement(elementName, ElementType.ELEMENT_NUMERIC);
				for (int i = 1; i < row.size(); i++) {
					addAttributeValue(manager, row.getColumn(i).getName(), element, row.getColumn(i).getValue());
				}
			}
			row = processor.next();
		}
	}

	/** The level, -1 if it is no number. */
	private static int parseLevel(String level) {
		try {
			return Integer.parseInt(level);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	protected void generateLEWAFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {

		TreeMap<Integer, IElement> parents = new TreeMap<>();
		Row row = processor.next();
		if (row != null && attributes == null) { // add attribute definitions once
			for (int i = 4; i < row.size(); i++) {
				manager.addAttribute(row.getColumn(i).getName(), getAttributeType(row.getColumn(i)));
			}
		}
		int baselevel = -1;
		while (row != null) {
			String elementName = row.getColumn(1).getValueAsString();
			final int level = parseLevel(row.getColumn(0).getValueAsString());
			if (level < 0) {
				log.warn("Invalid level " + row.getColumn(0).getValueAsString() + ". The element " + elementName + " is ignored.");
			} else {
				String type = row.getColumn(3).getValueAsString();
				IElement element = manager.provideElement(elementName, getElementType(type));
				if (parents.isEmpty()) { // from the first row: the level of root elements, normally 0 or 1
					baselevel = level;
					log.debug("Setting base level to " + baselevel);
				}
				parents.tailMap(level, false).clear(); // elements of an earlier branch: no parents for what follows
				parents.put(level, element);
				if (level > baselevel) {
					IElement parent = parents.lowerEntry(level).getValue(); // the last one with a smaller level; the base level is always there
					manager.addConsolidation(parent, element, convertToDouble(row, 2));
				} else if (level < baselevel)
					throw new ComponentRuntimeException("Level " + level + " is less than the base level.");
				for (int i = 4; i < row.size(); i++) {
					addAttributeValue(manager, row.getColumn(i).getName(), element, row.getColumn(i).getValue());
				}
			}
			row = processor.next();
		}
	}

	private ElementType getElementType(String type) throws ComponentRuntimeException {
		if (type.trim().isEmpty() || "N".equalsIgnoreCase(type))
			return ElementType.ELEMENT_NUMERIC;
		if ("S".equalsIgnoreCase(type))
			return ElementType.ELEMENT_STRING;
		if ("C".equalsIgnoreCase(type))
			return ElementType.ELEMENT_CONSOLIDATED;
		throw new ComponentRuntimeException("type " + type + " is not a valid element type, possible values are N,S and C");
	}

	protected void generateNCFormat(ITreeManager manager, IProcessor processor) throws ComponentRuntimeException {
		IElement parent = null;
		Row row = processor.next();
		if (row != null && attributes == null) { // add attribute definitions once
			for (int i = 3; i < row.size(); i++) {
				manager.addAttribute(row.getColumn(i).getName(), getAttributeType(row.getColumn(i)));
			}
		}
		if (row == null || row.size() >= 2) {
			while (row != null) {
				String type = row.getColumn(0).getValueAsString();
				String name = row.getColumn(1).getValueAsString();
				if (!name.trim().isEmpty()) {
					IElement te = null;
					double weight = convertToDouble(row, 2);
					if ("N".equalsIgnoreCase(type) || "S".equalsIgnoreCase(type)) {
						te = manager.provideElement(name, getElementType(type));
						for (int i = 3; i < row.size(); i++) {
							addAttributeValue(manager, row.getColumn(i).getName(), te, row.getColumn(i).getValue());
						}
					} else if ("C".equalsIgnoreCase(type)) {
						// add on root level
						te = manager.provideElement(name, ElementType.ELEMENT_CONSOLIDATED);
						parent = te;
						for (int i = 3; i < row.size(); i++) {
							addAttributeValue(manager, row.getColumn(i).getName(), te, row.getColumn(i).getValue());
						}
					} else if (type == null || type.trim().isEmpty()) {
						// Empty type indicates child of last C-node
						te = manager.getElement(name);
						if (te == null) {
							// this should not be, when the format is correct. but we accept it gracefully :-)
							te = manager.provideElement(name, ElementType.ELEMENT_NUMERIC);
							manager.addConsolidation(parent, te, weight);
						} else {
							manager.addConsolidation(parent, te, weight);
						}
					} else {
						log.warn("The type " + type + " for node " + name + " is not supported in Tree format NC. It is ignored.");
					}
				}
				row = processor.next();
			}
		} else
			throw new ComponentRuntimeException("The tree format NC needs at least two columns: type and name.");
	}

	/**
	 * creates an additional element in the tree and consolidates it under a parent element if given. Element can be used for default or non-assigned values
	 */
	public void addDefaultElement(String defaultElement, String defaultParentElement) {
		if (defaultElement != null) {
			if (manager.getElement(defaultElement) != null)
				log.info("Default Element " + defaultElement + " is already existing in Tree.");
			ITreeElement element = manager.provideElement(defaultElement, ElementType.ELEMENT_NUMERIC);
			if (defaultParentElement != null) {
				ITreeElement parent = manager.getElement(defaultParentElement);
				if (parent == null)
					log.info("Element " + defaultParentElement + " is not existing. The default element " + defaultElement + " will not get consolidated.");
				else {
					manager.addConsolidation(parent, element, 1.0);
				}
			}
		}
	}

	public int getRowsAccepted() {
		return manager.getElements().length;
	}

	/**
	 * generates the tree from a flat (column based) representation by interpreting it as view on a tree.
	 * 
	 * @param processor the processor holding the flat data structure
	 * @param view      the view format as which the data should be interpreted
	 * @throws ComponentRuntimeException
	 */
	public void run() throws ComponentRuntimeException {
		ExecutionTimer.enter(getTimeAccount()); // the build runs when the tree is requested, not in this processor's next()
		try {
			build();
		} finally {
			ExecutionTimer.exit();
		}
	}

	private void build() throws ComponentRuntimeException {
		boolean autocommit = manager.isAutoCommit();
		manager.setAutoCommit(false);
		if (view.equals(Views.NONE))
			throw new ComponentRuntimeException("A format has to be specified for the generation of a tree.");
		else {
			switch (view) {
			case FH:
				generateFHFormat(manager, getSourceProcessor());
				break;
			case FHW:
				generateFHWFormat(manager, getSourceProcessor());
				break;
			case FHWA:
				generateFHWAFormat(manager, getSourceProcessor());
				break;
			case NCW:
				generateNCFormat(manager, getSourceProcessor());
				break;
			case NCWA:
				generateNCFormat(manager, getSourceProcessor());
				break;
			case PC:
				generatePCWFormat(manager, getSourceProcessor());
				break;
			case EA:
				generateEAFormat(manager, getSourceProcessor());
				break;
			case PCW:
				generatePCWFormat(manager, getSourceProcessor());
				break;
			case PCWA:
				generatePCWFormat(manager, getSourceProcessor());
				break;
			case LEW:
				generateLEWAFormat(manager, getSourceProcessor());
				break;
			case LEWTA:
				generateLEWAFormat(manager, getSourceProcessor());
				break;
			default:
				throw new ComponentRuntimeException("A tree can't be built from the format " + view + ".");
			}
			addDefaultElement(defaultElement, defaultParentElement);
			manager.commitConsolidations();
			manager.commitAttributeValues();
		}
		manager.setAutoCommit(autocommit);
	}

	@Override
	public ITreeManager getManager() {
		return manager;
	}

	public ConsolidationMode getConsolidationMode() {
		return mode;
	}

	public void setConsolidationMode(ConsolidationMode mode) {
		this.mode = mode;
	}

}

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

package com.proclos.etl.components.load;

import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.node.tree.TreeManagers;
import com.proclos.etl.components.config.load.DimensionConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.node.tree.ITreeExporter;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class ElementLoad extends AbstractDimensionLoad {

	private static final Logger log = LogManager.getLogger(ElementLoad.class);
	private int existingElementsNum;
	private ArrayList<Integer> toMove = new ArrayList<Integer>();
	private int elementBulkSize;

	private IDimension addDimension(IDatabase d) {
		IDimension dim = null;
		try {
			log.info("Creating dimension " + getDimensionName());
			dim = d.addDimension(getDimensionName());
		} catch (Exception e) {
			log.warn("Failed to add dimension " + getDimensionName() + ": " + Errors.describe(e), e);
		}
		return dim;
	}

	private IDimension recreateDimension(IDimension dim) throws ComponentRuntimeException {
		IDatabase d = getDatabase();
		if (dim != null) {
			try {
				synchronized (ElementLoad.class) {
					ArrayList<ICube> cubes2delete = new ArrayList<ICube>();
					ICube[] cubes = d.getCubes(dim);
					for (ICube c : cubes) {
						if ((c != null) && (!c.getType().equals(CubeType.CUBE_ATTRIBUTE)
								&& (!c.getType().equals(CubeType.CUBE_SYSTEM) && (!c.getType().equals(CubeType.CUBE_USERINFO))))) {
							cubes2delete.add(c);
						}
					}
					for (ICube c : cubes2delete) {
						try {
							log.info("Removing cube " + c.getName());
							d.removeCube(c);
						} catch (Exception e) {
							log.warn("Failed to remove cube " + c.getName() + ": ", e);
						}
						;
					}
					log.info("Deleting dimension " + dim.getName());
					d.removeDimension(getDimension());
				}
			} catch (Exception e) {
				log.warn("Failed to delete dimension: ", e);
			}
		}
		return addDimension(d);
	}

	/**
	 * internal Initialization
	 *
	 */
	private IDimension initInternal() throws InitializationException, ComponentRuntimeException {

		IDatabase d = getConnection().getDatabase(true, true); // create database if necessary
		IDimension dim = d.getDimensionByName(getDimensionName());
		switch (getMode()) {
			case CREATE: {
				// recreate dimension
				dim = recreateDimension(dim);
				break;
			}
			case ADD:
			case UPDATE:
			case INSERT: {
				// create dimension if not present
				if (dim == null)
					dim = addDimension(d);
				break;
			}
			case DELETE: {
				// dimension has to exist before
				break;
			}
			default: {
				getContext().fail(log, "Unsupported mode in load " + getName(), null);
			}
		}
		if (dim == null) {
			throw new InitializationException("Dimension " + getDimensionName() + " does not exist in database " + getDatabaseName());
		}
		return dim;
	}

	public ElementLoad() {
		setConfigurator(new DimensionConfigurator());
	}

	public ElementLoad(IConfigurator configurator) throws InitializationException {
		setConfigurator(configurator);
		init();
	}

	private HashSet<IElement> getElementsForDeletion(IDimension dim, ITreeExporter exporter) throws ComponentRuntimeException {
		HashSet<IElement> toRemove = new HashSet<IElement>();
		IElement[] elements = null;
		while (exporter.hasNext()) {
			elements = exporter.getNextBulk();
			for (IElement e : elements) {
				IElement dimElement = dim.getElementByName(e.getName());
				if (dimElement != null)
					toRemove.add(dimElement);
			}
		}
		return toRemove;
	}

	private void addElements(IDimension dim, ITreeExporter exporter, boolean isInsertMode, HashSet<IElement> toRemove) throws ComponentRuntimeException {
		IElement[] elements = null;
		existingElementsNum = dim.getElements().length;
		int offset = 0; // position in the source of the first element of the bulk

		while (exporter.hasNext()) {
			elements = exporter.getNextBulk();
			IElement[] newElements;
			if (existingElementsNum != 0) {
				ArrayList<IElement> toAdd = new ArrayList<IElement>();
				toMove.clear();
				for (int i = 0; i < elements.length; i++) {
					IElement e = elements[i];
					IElement dimElement = dim.getElementByName(e.getName());
					if (dimElement == null) {
						toAdd.add(e);
						if (isInsertMode)
							toMove.add(offset + i);
					} else {
						// Element types differ. Create element anew (this will destroy all values in existing cube even when in mode update!)
						if ((ElementType.ELEMENT_NUMERIC.equals(dimElement.getType()) && ElementType.ELEMENT_STRING.equals(e.getType()))
								|| (ElementType.ELEMENT_STRING.equals(dimElement.getType()) && ElementType.ELEMENT_NUMERIC.equals(e.getType()))) {
							toAdd.add(e);
							if (isInsertMode)
								toMove.add(offset + i);
						}
						if (toRemove != null)
							toRemove.remove(dimElement); // in the source, also with another type
					}
				}
				newElements = toAdd.toArray(new IElement[toAdd.size()]);
			} else {
				// no need to move or to build a new toAdd list
				newElements = elements;
			}
			// bulk add
			log.debug("Loading " + newElements + " new elements");
			dim.appendElements(newElements);

			offset += elements.length;

			// for moving
			if (existingElementsNum != 0 && isInsertMode) { // only applies for insert mode. no toRemove set needed here. will renew cRache
				ArrayList<IElement> serverAdded = new ArrayList<IElement>();
				boolean duplicatesExist = false;
				for (int i = 0; i < newElements.length; i++) {
					IElement element = dim.getElementByName(newElements[i].getName());
					if (element == null) {
						// Handling of elements with the same name as existing elements on ICU secondary comparison level (e.g. A2 and A²)are in newElements array but are not created on sever differ in
						// ICU
						// They are in newElements array but are not created on the Server. They have to be removed from the toMove array, too
						log.warn("Element with name " + newElements[i].getName() + " is duplicat on ICU secondary comparison level.");
						duplicatesExist = true;
						break;

					} else {
						serverAdded.add(element);
					}
				}

				if (duplicatesExist)
					log.warn("Duplicat elements on ICU secondary comparison level exist, therefor no sorting could be applied.");
				else if (serverAdded.size() > 0)
					dim.moveElements(serverAdded.toArray(new IElement[0]), toMove.toArray(new Integer[0]));
			}
		}

		int addedElements = dim.getDimensionInfo().getNumberOfElements() - existingElementsNum;
		if (addedElements > 0)
			log.info("New elements loaded: " + addedElements);
		else
			log.info("No new elements are loaded");
		log.debug("Finished load of elements.");
	}

	protected void removeElements(IDimension dim, HashSet<IElement> toRemove) {
		int removedElements = toRemove.size();
		if (removedElements > 0) {
			dim.removeElements(toRemove.toArray(new IElement[toRemove.size()]));
			log.info("Elements deleted: " + removedElements);
		}
	}

	protected void exportElements(ITreeExporter exporter) throws InitializationException, ComponentRuntimeException {
		initInternal();
		IDimension dim = getDimension();
		exporter.setBulkSize(elementBulkSize);
		try {
			switch (getMode()) {
				case CREATE: {
					addElements(dim, exporter, false, null);
					break;
				}
				case ADD: {
					addElements(dim, exporter, false, null);
					break;
				}
				case UPDATE: {
					HashSet<IElement> toRemove = new HashSet<IElement>();
					toRemove.addAll(Arrays.asList(dim.getElements()));
					addElements(dim, exporter, true, toRemove);
					// a source that ended early (the execution was stopped or has failed) doesn't say what is to be deleted
					StateManager.getInstance().flushLog(); // errors reach the execution's state with its log, which is written in batches
					if (isExecutable())
						removeElements(dim, toRemove);
					else
						log.warn("Load " + getName() + " was stopped: no elements are deleted from dimension " + dim.getName() + ".");
					break;
				}
				case INSERT: {
					addElements(dim, exporter, true, null);
					break;
				}
				case DELETE: {
					HashSet<IElement> toRemove = getElementsForDeletion(dim, exporter);
					removeElements(dim, toRemove);
					break;
				}
				default: {
					getContext().fail(log, "Unsupported mode in load " + getName(), null);
				}
			}
		} finally {
		}
	}

	// currently not use
	// For non-treebased sources a tree is created with TreeManagerNG (not optimised with FlatTreeExporter)
	public void executeLoad() {
		log.info("Starting load of Elements: " + getDimensionName());
		try {
			IDimension manager = getView().renderTree(Views.EA).getManager();
			exportElements(TreeManagers.exporter(manager));
		} catch (Exception e) {
			getContext().fail(log, "Cannot load Elements: " + getDimensionName() + ": " + Errors.describe(e), Errors.internal(e));
			log.debug(e);
		}
		log.info("Finished load of Elements " + getDimensionName() + ".");
	}

	public void init() throws InitializationException {
		try {
			super.init();
			existingElementsNum = 0;
			try {
				elementBulkSize = getConfigurator().getElementBulkSize();
			} catch (ConfigurationException e) {
				throw new InitializationException(Errors.describe(e), e);
			}

			// elementType = getConfigurator().getElementsType();
			// this is for future extensions for restriction on operations on a certain part of the hierarchy
			// dimensionRoot = null;
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

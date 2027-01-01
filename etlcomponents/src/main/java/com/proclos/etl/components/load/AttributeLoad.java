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

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.node.tree.TreeManagers;
import com.proclos.etl.components.config.load.DimensionConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeExporter;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.TypeConversionUtil;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class AttributeLoad extends AbstractDimensionLoad {

	private static final Logger log = LogManager.getLogger(AttributeLoad.class);
	private int addedAttributes = 0;
	private int attributeBulkSize;
	private HashMap<String, IAttribute> attributesInDim = null;

	public AttributeLoad() {
		setConfigurator(new DimensionConfigurator());
	}

	public AttributeLoad(IConfigurator configurator) throws InitializationException {
		setConfigurator(configurator);
		init();
	}

	private void addAttributeValues(IDimension dim, ITreeExporter exporter, boolean skipEmpty) throws ComponentRuntimeException {
		IElement[] treeElements;
		while (exporter.hasNext()) {
			treeElements = exporter.getNextBulk();
			// iterate over all elements and attributes
			for (Attribute a : exporter.getAttributes()) {
				String attributeName = a.getKey();
				ArrayList<String> attributeValues = new ArrayList<String>();
				IAttribute attribute = attributesInDim.get(attributeName);
				ArrayList<IElement> elementsBulk = new ArrayList<IElement>();
				if (attribute != null) {
					// get the non null values of this attribute for each element present in the dimension
					for (int j = 0; j < treeElements.length; j++) {
						IElement e = treeElements[j];
						String elementName = e.getName();
						Object attributeValueObject = null;
						try {
							attributeValueObject = TypeConversionUtil.convertAttribute(attribute, e);
						} catch (NumberFormatException nfe) {
							log.warn("Failed to insert non-numerical attribute value \"" + e.getAttributeValue(a) + "\" for the numerical element \""
									+ elementName + "\" and its numeric attribute \"" + attribute.getName() + "\"");
							continue;
						}
						if (attributeValueObject != null || !skipEmpty) {
							String attributeValue = (attributeValueObject != null) ? attributeValueObject.toString() : "";
							if (attribute.getType() == ElementType.ELEMENT_NUMERIC) {
								if (skipEmpty && (attributeValue.equals("0") || attributeValue.replace(",", ".").equals("0.0"))) {
									continue;
								}
							}
							IElement element = dim.getElementByName(e.getName());
							if (element != null) {
								// do not assign numeric attribute values to consolidated elements because splashing is disabled for now!
								if (!(element.getChildCount() > 0 && attribute.getType() == ElementType.ELEMENT_NUMERIC)) {
									elementsBulk.add(element);
									attributeValues.add(attributeValue);
									// if(j==treeElements.length-1 || attributeValues.size() >= attributesBulkSize){// if it is the last element in the dimension or it exceeded the bulk size
									// exportSingleAttribute(dim,elementsBulk, attributeValues, attribute);
									// }
								} else {
									if (!(attributeValue.equals("0") || attributeValue.replace(",", ".").equals("0.0"))) { // null or empty attribute values are converted to "0.0" in convertToNumeric
										log.debug("Element " + element.getName() + " is consolidated and thus does not accept numerical attribute "
												+ attribute.getName());
									}
								}
							}
						}
					}
				}
				if (elementsBulk.size() != 0) {
					// if the last element is null, the list will still contain some elements for export
					exportSingleAttribute(dim, elementsBulk, attributeValues, attribute);
				}
				if (addedAttributes == 0)
					log.info("For attribute " + attributeName + ", no new attributes are loaded");
				addedAttributes = 0;
			}
		}

	}

	private void exportSingleAttribute(IDimension dim, ArrayList<IElement> elements, ArrayList<String> attributeValues, IAttribute attribute) {
		// export this attribute
		dim.addAttributeValues(attribute, elements.toArray(new IElement[elements.size()]), attributeValues.toArray(new String[attributeValues.size()]));
		addedAttributes += attributeValues.size();
		log.info("For attribute " + attribute.getName() + ", values loaded: " + addedAttributes);
		elements.clear();
		attributeValues.clear();
	}

	// add attributes from source processor to dimension
	private void addAttributes(IDimension dim, ITreeExporter exporter) throws ComponentRuntimeException {
		Attribute[] attributes = exporter.getAttributes();
		if (attributesInDim == null) {
			buildAttributesMap(dim);
		}
		for (Attribute a : attributes) {
			String keyName = a.getKey();
			if (attributesInDim.get(keyName) == null) {
				switch (a.getType()) {
					case ELEMENT_NUMERIC:
						attributesInDim.put(keyName, dim.addAttribute(a.getName(), ElementType.ELEMENT_NUMERIC));
						break;
					default:
						attributesInDim.put(keyName, dim.addAttribute(a.getName(), ElementType.ELEMENT_STRING));
				}
			}
		}
	}

	private void buildAttributesMap(IDimension dim) {
		attributesInDim = new HashMap<String, IAttribute>();
		IAttribute[] atts = dim.getAttributes();
		for (IAttribute att : atts) {
			String keyName = att.getKey();
			attributesInDim.put(keyName, att);
		}
	}

	private void deleteAttributeValues(IDimension dim, ITreeExporter exporter) throws ComponentRuntimeException {
		// get set of elements from dimension
		HashSet<IElement> elementsSet = new HashSet<IElement>();
		if (attributesInDim == null) {
			buildAttributesMap(dim);
		}

		while (exporter.hasNext()) {
			IElement[] treeElements = exporter.getNextBulk();
			for (IElement treeElement : treeElements) {
				IElement dimElement = dim.getElementByName(treeElement.getName());
				if (dimElement != null)
					elementsSet.add(dimElement);
			}
			// iterate over all attributes
			int deletedAttributes = 0;
			for (IAttribute a : exporter.getAttributes()) {
				String keyName = a.getKey();
				IAttribute attribute = attributesInDim.get(keyName);
				if (attribute != null) {
					// remove attribute values
					dim.removeAttributeValues(attribute, elementsSet.toArray(new IElement[elementsSet.size()]));
					deletedAttributes++;
				} else {
					log.warn(
							"Attribute " + a.getName() + " of source not existing in dimension " + dim.getName() + " and therefor values will not be deleted.");
				}
			}
			if (deletedAttributes != 0)
				log.info("Deleted values of " + deletedAttributes + " attributes for " + elementsSet.size() + " elements");
		}
	}

	// remove attributes of source processor from dimension
	private void deleteAttributes(IDimension dim, ITreeExporter exporter) {
		ArrayList<IAttribute> todelete = new ArrayList<IAttribute>();
		if (attributesInDim == null) {
			buildAttributesMap(dim);
		}
		for (IAttribute a : exporter.getAttributes()) {
			String keyName = a.getKey();
			IAttribute dimAttr = attributesInDim.get(keyName);
			if (dimAttr != null && !kept(dimAttr)) {
				todelete.add(dimAttr);
				attributesInDim.remove(keyName);
			}
		}
		dim.removeAttributes(todelete.toArray(new IAttribute[todelete.size()]));
	}

	// remove all attributes of dimension
	private void deleteAllAttributes(IDimension dim) {
		ArrayList<IAttribute> todelete = new ArrayList<IAttribute>();
		for (IAttribute a : dim.getAttributes()) {
			if (!kept(a)) {
				todelete.add(a);
			}
		}
		if (!todelete.isEmpty()) {
			dim.removeAttributes(todelete.toArray(new IAttribute[todelete.size()]));
		}
		attributesInDim = null; // rebuilt from the dimension, with the kept attributes
	}

	/**
	 * Attributes the modes create and update never delete: a plan variant's state ({@code #_planstate_}) is set in the OLAP
	 * explorer, and a load must not unlock what a planner locked. Values the source delivers for it are still written.
	 */
	private static boolean kept(IAttribute attribute) {
		return DimensionMetadataUtil.ATT_PLANSTATE.getName().equals(attribute.getName());
	}

	protected void exportAttributes(ITreeExporter exporter) throws ComponentRuntimeException {
		if (exporter.getAttributes() == null || exporter.getAttributes().length == 0) {
			log.info("No attributes are defined");
			return;
		}

		IDimension dim = getDimension();
		attributesInDim = null; // of this run: the dimension may have been created anew since the last one
		dim.getElements();
		exporter.setBulkSize(attributeBulkSize);
		try {
			switch (getMode()) {
				case CREATE: {
					deleteAllAttributes(dim); // also attributes not in source will get deleted
					addAttributes(dim, exporter);
					addAttributeValues(dim, exporter, true);
					break;
				}
				case ADD: {
					addAttributes(dim, exporter);
					addAttributeValues(dim, exporter, true);
					break;
				}
				case INSERT: {
					addAttributes(dim, exporter);
					addAttributeValues(dim, exporter, false);
					break;
				}
				case UPDATE: {
					deleteAttributes(dim, exporter); // all attributes of source will get deleted
					addAttributes(dim, exporter);
					addAttributeValues(dim, exporter, true);
					break;
				}
				case DELETE: {
					deleteAttributeValues(dim, exporter);
					break;
				}
				default: {
					getContext().fail(log, "Unsupported mode in load " + getName(), null);
				}
			}
			// No-op on legacy Palo; on backends that store attribute values as
			// cells in a per-dimension backing cube, folds that cube's
			// newly-written (or removed, for DELETE) cells into their
			// compressed storage now that this pass is finished -- see
			// IDimension.compact()'s doc comment for why this is never
			// triggered automatically by the write path itself.
			dim.compact();
		} catch (Exception e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		} finally {
		}
	}

	// currently not use
	// For non-treebased sources a tree is created with TreeManagerNG (not optimised with FlatTreeExporter)
	public void executeLoad() {
		log.info("Starting load of Attributes: " + getName());
		try {
			if (getDimension() != null) {
				IDimension manager = getView().renderTree(Views.EA).getManager();
				exportAttributes(TreeManagers.exporter(manager));
			}
		} catch (Exception e) {
			getContext().fail(log, "Cannot load " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			log.debug(e);
		}
		log.info("Finished load of Attributes " + getName() + ".");
	}

	public void init() throws InitializationException {
		try {
			attributeBulkSize = getConfigurator().getAttributeBulkSize();
		} catch (ConfigurationException e) {
			throw new InitializationException(Errors.describe(e), e);
		}
		super.init();
	}

}

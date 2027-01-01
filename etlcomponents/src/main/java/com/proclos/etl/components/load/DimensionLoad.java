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
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.node.tree.TreeManagers;
import com.proclos.etl.components.config.load.DimensionConfigurator;
import com.proclos.etl.components.extract.CalendarExtract;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.tree.FlatTreeExporter;
import com.proclos.etl.core.node.tree.ITreeExporter;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.PlanDimension;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IRule;

public class DimensionLoad extends AbstractDimensionLoad {

	private static final Logger log = LogManager.getLogger(DimensionLoad.class);
	private Modes elementsMode;
	private Modes hierarchyMode;
	private Modes attributesMode;
	private ElementLoad elementLoad;
	private ConsolidationLoad consolidationLoad;
	private AttributeLoad attributeLoad;

	public DimensionLoad() {
		setConfigurator(new DimensionConfigurator());
	}

	private ITreeExporter getExporter(IDimension manager, IView view) throws ComponentRuntimeException {
		if (view.isTreeBased())
			return TreeManagers.exporter(manager);
		else
			return new FlatTreeExporter(getProcessor());
	}

	/**
	 * Export the serialized Tree Structure as a dimension of a cube
	 */
	public void executeLoad() {

		boolean deactivateRule = false;
		ArrayList<ICube> cubes = new ArrayList<ICube>();
		ArrayList<ArrayList<IRule>> ruleLists = new ArrayList<ArrayList<IRule>>();

		try {
			log.info("Starting load " + getName() + " of Dimension " + getDimensionName());
			IDimension manager = null;
			IView view = getView();
			if (view.isTreeBased()) {
				ITreeProcessor processor = view.renderTree(Views.EA);
				manager = processor.getManager();
				// register own processor for output lines.
				initProcessor(new TreeManagerProcessor(processor), Facets.INPUT);
			}

			/* deactivate rules if needed */
			IDatabase db = getConnection().getDatabase(true, false);
			IDimension dim = null;
			if (db != null)
				dim = db.getDimensionByName(getConfigurator().getDimensionName());
			deactivateRule = (getConfigurator().deactivateRules() && dim != null);
			if (deactivateRule) {
				ICube[] dimCubes = getDatabase().getCubes(dim);
				for (ICube dimCube : dimCubes) {
					ArrayList<IRule> cRules = deactivateRules(dimCube);
					if (cRules.size() > 0) {
						cubes.add(dimCube);
						ruleLists.add(cRules);
					}
				}
			}

			if (isExecutable() && elementLoad != null) {
				log.debug("Exporting Elements...");
				elementLoad.setMode(elementsMode);
				elementLoad.exportElements(getExporter(manager, view));
			}
			if (isExecutable() && consolidationLoad != null) {
				log.debug("Exporting Consolidations...");
				consolidationLoad.setMode(hierarchyMode);
				if (!view.isTreeBased()) {
					log.warn("Source " + view.getProcessor().getName() + " of load " + getName()
							+ " has to be a tree for the loading of consolidations. Dimension will be flat.");
				} else {
					consolidationLoad.exportConsolidations(manager);
				}
			}
			if (isExecutable() && attributeLoad != null) {
				log.debug("Exporting Attributes...");
				attributeLoad.setMode(attributesMode);
				attributeLoad.exportAttributes(getExporter(manager, view));
			}
			if (isExecutable()) {
				writeMeanings(manager);
			}
			// now set dimension metadata
			String dimType = getConfigurator().getDimensionType().toUpperCase();
			Map<String, Object> meta = new HashMap<>();
			meta.put(DimensionMetadataUtil.MetaKeys.TYPE.toString(), dimType);
			Map<String, Object> previous = new DimensionMetadataUtil(getDatabase(), getDimension().getName()).getDimensionMetaValues();
			boolean wasPlan = DimensionMetadataUtil.DimensionTypes.PLAN.toString().equalsIgnoreCase(String.valueOf(previous.get(DimensionMetadataUtil.MetaKeys.TYPE.toString())));
			String master = getConfigurator().getRestrictionAttribute();
			if (DimensionMetadataUtil.DimensionTypes.PLAN.toString().equals(dimType)) { // MASTER = the plan dimension's actual element
				meta.put(DimensionMetadataUtil.MetaKeys.MASTER.toString(), planActual(wasPlan ? previous.get(DimensionMetadataUtil.MetaKeys.MASTER.toString()) : null, master));
			} else if (!master.isEmpty()) { // MASTER dimension Attribute needed in case of Customerdep type.
				meta.put(DimensionMetadataUtil.MetaKeys.MASTER.toString(), master);
			} else if (wasPlan) { // no longer a plan dimension: its actual element's name is no restriction attribute
				meta.put(DimensionMetadataUtil.MetaKeys.MASTER.toString(), "");
			}
			if (DimensionMetadataUtil.DimensionTypes.TIME.toString().equals(dimType)) {
				for (IComponent c : getDependencies()) {
					if (c instanceof CalendarExtract) { // try to get time config from calendar
						Element xml = c.getConfigurator().getXML();
						String config = XMLUtil.jdomToString(xml);
						meta.put(DimensionMetadataUtil.MetaKeys.INFO.toString(), config);
						break;
					}
					// a copy from another OLAP connection: its dimension's time settings; never the load's own target (that is the
					// dimension itself, whose old metadata, empty on the first run, would replace the type TIME)
					if (c instanceof IOLAPConnection connection && c != getConnection()) {
						IDatabase sdb = connection.getDatabase(false, false);
						if (sdb != null) { // try to get time config from source dimension in case of dimension copy
							IDimension sdim = sdb.getDimensionByName(getDimension().getName());
							if (sdim != null) {
								DimensionMetadataUtil sutil = new DimensionMetadataUtil(sdb, sdim.getName());
								meta = sutil.getDimensionMetaValues();
								Object copiedType = meta.get(DimensionMetadataUtil.MetaKeys.TYPE.toString());
								if (copiedType == null || copiedType.toString().isEmpty()) {
									meta.put(DimensionMetadataUtil.MetaKeys.TYPE.toString(), dimType);
								}
								break;
							}
						}
					}
				}
				checkCalendar(meta, previous);
			}
			DimensionMetadataUtil util = new DimensionMetadataUtil(getDatabase(), getDimension().getName());
			util.setDimensionMetaValues(meta);
		} catch (Exception e) {
			getContext().fail(log, "Cannot load Dimension " + getDimensionName() + ": " + Errors.describe(e), e);
			log.debug("Cannot load Dimension " + getDimensionName() + ": " + e.getMessage(), e);
		} finally {
			if (deactivateRule) {
				for (int i = 0; i < cubes.size(); i++) {
					try {
						reactivateRules(cubes.get(i), ruleLists.get(i));
					} catch (ComponentRuntimeException e) {
						getContext().fail(log, "Rules of cube " + cubes.get(i).getName() + " are still deactivated: " + Errors.describe(e), Errors.internal(e));
					}
				}
			}
		}
		log.info("Finished load " + getName() + " of Dimension " + getDimensionName());
	}

	/**
	 * A time dimension always has a calendar, as everything that works with its type counts on one. A load that rebuilds the
	 * elements has to bring it (a Calendar extract among its sources, or a copied dimension that has one); one that only adds
	 * elements or attributes keeps the calendar stored so far. Without a calendar the dimension becomes a normal one.
	 */
	private void checkCalendar(Map<String, Object> meta, Map<String, Object> previous) {
		String type = DimensionMetadataUtil.MetaKeys.TYPE.toString();
		String info = DimensionMetadataUtil.MetaKeys.INFO.toString();
		if (!DimensionMetadataUtil.DimensionTypes.TIME.toString().equalsIgnoreCase(String.valueOf(meta.get(type))) || !isBlank(meta.get(info))) {
			return;
		}
		boolean rebuilds = elementsMode == Modes.UPDATE || elementsMode == Modes.CREATE;
		if (!rebuilds && !isBlank(previous.get(info))) {
			meta.put(info, previous.get(info));
			return;
		}
		meta.put(type, DimensionMetadataUtil.DimensionTypes.NORMAL.toString());
		meta.put(info, "");
		log.warn("Dimension " + getDimensionName() + " is loaded as type normal, not time: a time dimension needs a calendar, and no Calendar extract is among the sources of load "
				+ getName());
	}

	private static boolean isBlank(Object value) {
		return value == null || value.toString().isBlank();
	}

	/**
	 * The actual element of a plan dimension (OLAP planning, {@link PlanDimension}): the option {@code master}, which must name a
	 * leaf; without it the actual element so far, or the dimension's first leaf when there is none. Every other leaf is a plan
	 * variant. When the actual element changes, the former one keeps the real data loaded so far and is locked, so planners
	 * can't overwrite it.
	 */
	private String planActual(Object before, String configured) throws ComponentRuntimeException {
		IDimension dim = getDimension();
		String formerName = before != null ? before.toString().trim() : "";
		IElement former = formerName.isEmpty() ? null : dim.getElementByName(formerName);
		if (former != null && former.getChildCount() > 0) {
			former = null;
		}
		String name;
		if (!configured.isEmpty()) {
			IElement e = dim.getElementByName(configured);
			if (e == null) {
				throw new ComponentRuntimeException("Plan dimension " + dim.getName() + ": the actual element " + configured + " (option master) is not in the dimension");
			}
			if (e.getChildCount() > 0) {
				throw new ComponentRuntimeException("Plan dimension " + dim.getName() + ": the actual element " + configured + " (option master) is consolidated; it must be a leaf");
			}
			name = configured;
		} else if (former != null) {
			name = former.getName();
		} else {
			IElement first = PlanDimension.firstLeaf(dim);
			if (first == null) {
				throw new ComponentRuntimeException("Plan dimension " + dim.getName() + " has no leaf element for the real data");
			}
			name = first.getName();
			log.info("Plan dimension " + dim.getName() + ": option master not set, its first leaf " + name + " holds the real data");
		}
		if (former != null && !former.getName().equals(name)) {
			PlanDimension.setState(dim, former, false);
			log.warn("Plan dimension " + dim.getName() + ": the actual element changed from " + former.getName() + " to " + name + "; "
					+ former.getName() + " keeps the real data loaded so far and is now a locked plan variant");
		}
		log.info("Plan dimension " + dim.getName() + ": actual element " + name + ", " + new PlanDimension(dim, name).getVariants().size() + " plan variants");
		return name;
	}

	/**
	 * The designer's meanings ({@link DimensionConfigurator#getMeanings()}) as the attribute
	 * {@link DimensionMetadataUtil#ATT_MEANING}, after the attribute step, so they win over a source column of that name.
	 * Where the source delivers no such column, the configuration is the attribute's only owner: a meaning taken out of
	 * it is removed from the element too. A meaning whose element is not in the dimension is reported, not written.
	 */
	private void writeMeanings(IDimension source) throws Exception {
		Map<String, String> meanings = getConfigurator().getMeanings();
		IDimension dim = getDimension();
		String name = DimensionMetadataUtil.ATT_MEANING.getName();
		IAttribute attribute = attribute(dim, name);
		if (meanings.isEmpty() && attribute == null) {
			return;
		}
		boolean fromSource = source != null && attribute(source, name) != null;
		if (meanings.isEmpty() && fromSource) {
			return;
		}
		if (attribute == null) {
			attribute = dim.addAttribute(name, IElement.ElementType.ELEMENT_STRING);
		}
		List<IElement> elements = new ArrayList<>();
		List<Object> values = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		for (Map.Entry<String, String> m : meanings.entrySet()) {
			IElement e = dim.getElementByName(m.getKey());
			if (e == null) {
				missing.add(m.getKey());
			} else {
				elements.add(e);
				values.add(m.getValue());
			}
		}
		if (!missing.isEmpty()) {
			log.warn("Load " + getName() + ": meanings for elements not in dimension " + dim.getName() + " were not written: " + missing);
		}
		int removed = 0;
		if (!fromSource) {
			dim.preloadAttributes(List.of(attribute));
			List<IElement> stale = new ArrayList<>();
			for (IElement e : dim.getElements()) {
				Object v = e.getAttributeValue(attribute);
				if (v != null && !v.toString().isEmpty() && !meanings.containsKey(e.getName())) {
					stale.add(e);
				}
			}
			if (!stale.isEmpty()) {
				dim.removeAttributeValues(attribute, stale.toArray(new IElement[0]));
				removed = stale.size();
			}
		}
		if (!elements.isEmpty()) {
			dim.addAttributeValues(attribute, elements.toArray(new IElement[0]), values.toArray());
		}
		log.info("Load " + getName() + ": " + elements.size() + " meanings written to dimension " + dim.getName()
				+ (removed > 0 ? ", " + removed + " no longer configured removed" : ""));
	}

	private static IAttribute attribute(IDimension dim, String name) throws Exception {
		for (IAttribute a : dim.getAttributes()) {
			if (a.getName().equals(name)) {
				return a;
			}
		}
		return null;
	}

	public void init() throws InitializationException {

		try {
			super.init();

			elementsMode = getConfigurator().getElementsMode();
			if (elementsMode != null && !elementsMode.equals(Modes.INACTIVE))
				elementLoad = new ElementLoad(getConfigurator());
			hierarchyMode = getConfigurator().getHierarchyMode();
			if (hierarchyMode != null && !hierarchyMode.equals(Modes.INACTIVE))
				consolidationLoad = new ConsolidationLoad(getConfigurator());
			attributesMode = getConfigurator().getAttributesMode();
			if (attributesMode != null && !attributesMode.equals(Modes.INACTIVE))
				attributeLoad = new AttributeLoad(getConfigurator());

			// check case of table source, which can not be used for elements / attributes and consolidations at the same time
			// if (!getView().isTreeBased()) {
			// if (hierarchyMode != null)
			// throw new InitializationException("Source "+getProcessor().getName()+" of load "+getName()+" is not valid for loading of consolidations. The source has to be a tree.");
			// }
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}
}

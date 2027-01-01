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

package com.proclos.etl.components.extract;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import com.proclos.etl.core.util.StreamUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.ICell;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class CubeFilter {

	private HashMap<String, IDimension> dimensionLookup = new HashMap<String, IDimension>();
	private List<IDimension> dimensions = new ArrayList<IDimension>();
	private HashMap<String, DimensionFilter> filters = new HashMap<String, DimensionFilter>();
	private String cubeName;
	private ICube cube;
	private FilterModes defaultMode;
	private boolean basesOnly = false;
	private boolean forceBases = false;
	private static final Logger log = LogManager.getLogger(CubeFilter.class);

	public CubeFilter(ICube cube) {
		this.cube = cube;
		cubeName = cube.getName();
		IDimension[] dims = cube.getDimensions();
		for (IDimension dim : dims) {
			dimensionLookup.put(dim.getName(), dim);
			dimensions.add(dim);
		}
	}

	public ICube getCube() {
		return cube;
	}

	public IDimension[] getFilteredDimensions() {
		List<IDimension> filteredDims = new ArrayList<IDimension>();
		for (IDimension dim : dimensions) {
			if (filters.get(dim.getName()) != null) {
				filteredDims.add(dim);
			}
		}
		return filteredDims.toArray(new IDimension[filteredDims.size()]);
	}

	public List<Integer> getFilteredDimensionPositions() {
		List<Integer> result = new ArrayList<>();
		for (int i = 0; i < dimensions.size(); i++) {
			if (filters.get(dimensions.get(i).getName()) != null) {
				result.add(i);
			}
		}
		return result;
	}

	public boolean isDimensionFiltered(String dimensionName) {
		for (IDimension dim : getFilteredDimensions()) {
			if (dim.getName().equals(dimensionName))
				return true;
		}
		return false;
	}

	public String[] getPathNames(ICell cell) throws RuntimeException {
		String[] pathNames = cell.getPathNames();
		if (pathNames == null) {
			throw new RuntimeException("Pathnames are null");
		}
		return pathNames;
	}

	private boolean isAllBases(IElement[] elements) {
		if (elements != null)
			for (IElement e : elements) {
				if (e.getChildCount() > 0)
					return false;
			}
		return true;
	}

	private IElement[] checkForceBases(IElement[] elements) {
		if (!forceBases || elements == null) {
			return elements;
		} else {
			ArrayList<IElement> result = new ArrayList<>();
			for (IElement e : elements) {
				if (e.getChildCount() == 0) {
					result.add(e);
				}
			}
			return result.toArray(new IElement[result.size()]);
		}
	}

	public IElement[][] getBasisElements() throws com.proclos.etl.core.component.ComponentRuntimeException {
		IElement[][] basis = new IElement[dimensions.size()][];
		Map<String, IElement[]> coordinatesMap = StreamUtil.getStream(dimensions).map(d -> filters.get(d.getName())).filter(f -> f != null)
				.map(f -> new Tuple<String, IElement[]>(f.getName(), f.getElements())).collect(Collectors.toConcurrentMap(Tuple::getFirst, Tuple::getSecond));
		for (int i = 0; i < dimensions.size(); i++) {
			IDimension d = dimensions.get(i);
			basis[i] = checkForceBases(coordinatesMap.get(d.getName()));
		}
		if (FilterModes.onlyBases.equals(defaultMode)) {
			basesOnly = true;
			for (int i = 0; i < dimensions.size(); i++) {
				basesOnly = basesOnly && isAllBases(basis[i]);
			}
		}
		if (defaultMode != null && !basesOnly) { // we have to generate Filters for missing dimensions according to default
			try {
				for (int i = 0; i < dimensions.size(); i++) {
					if (basis[i] == null) {
						IDimension dim = dimensions.get(i);
						if (FilterModes.onlyRoots.equals(defaultMode)) {
							IElement[] roots = dim.getRootElements();
							basis[i] = roots.length > 0 ? roots : null;
						}
						if (FilterModes.onlyBases.equals(defaultMode)) {
							List<IElement> list = Arrays.asList(dim.getElements()).stream().filter(e -> e.getChildCount() == 0).collect(Collectors.toList());
							IElement[] bases = list.toArray(new IElement[list.size()]);
							basis[i] = bases.length > 0 ? bases : null;
						} // do nothing for root to bases, since this is handled by olap.
					}
				}
			} catch (Exception e) {
				throw new com.proclos.etl.core.component.ComponentRuntimeException(e);
			}
		}
		for (int i = 0; i < dimensions.size(); i++) {
			IDimension d = dimensions.get(i);
			/* Dimension is empty. No basis available, Resultset will be empty. */
			if (basis[i] != null && basis[i].length == 0) {
				log.info("No elements apply to filter criteria for dimension " + d.getName() + ". Result set of cube " + cubeName + " will be empty.");
				return null;
			}
			// check if all elements are included. In this case deliver null to use olap * optimization
			if (basis[i] != null && basis[i].length == d.getElements().length) {
				basis[i] = null;
			}
		}
		return basis;
	}

	public boolean isBasesOnly() {
		return basesOnly;
	}

	public DimensionFilter addDimensionFilter(String dimension, DimensionFilterDefinition dfd) throws RuntimeException {
		IDimension dim = dimensionLookup.get(dimension);
		if (dim == null) {
			throw new RuntimeException("Failed to find Dimension " + dimension + " in Cube " + cubeName + ".");
		}
		DimensionFilter filter = new DimensionFilter(dim, dfd);
		filter.configure();
		return filter;
	}

	public void configure(List<DimensionFilterDefinition> definitions, FilterModes defaultMode) {
		this.defaultMode = defaultMode;
		List<DimensionFilter> filterList = StreamUtil.getStream(definitions).map(d -> addDimensionFilter(d.getName(), d)).collect(Collectors.toList());
		for (DimensionFilter f : filterList) {
			if (filters.containsKey(f.getName())) {
				throw new RuntimeException("Duplicate filter for Dimension " + f.getName() + " in Cube " + cubeName + ".");
			}
			filters.put(f.getName(), f);
		}
	}

	public boolean isForceBases() {
		return forceBases;
	}

	public void setForceBases(boolean forceBases) {
		this.forceBases = forceBases;
		if (forceBases) {
			defaultMode = null;
		}
	}
}

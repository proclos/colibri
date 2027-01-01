/*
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

package com.proclos.etl.components.config.extract;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.filter.Condition;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class TreeCondition extends Condition {
	protected FilterModes mode = FilterModes.onlyNodes;
	protected String id;
	private IDimension dimension;
	/**
	 * Shared across every {@code TreeCondition} of one {@link com.proclos.etl.components.extract.DimensionFilter}
	 * evaluation pass (see {@code DimensionFilter}'s constructor, which injects the same map instance into
	 * every condition it holds) so that {@code dimension.getAttributeSearch(...)} -- a full pass building a
	 * reverse index over every element of the dimension -- runs at most once per attribute per pass, not once
	 * per condition. A filter with several conditions on the same attribute field (e.g. "Status = A" OR
	 * "Status = B", two separate accept conditions) previously rebuilt that same index from scratch for each
	 * one. {@code null} (the default) preserves the old always-recompute behavior for any caller that doesn't
	 * wire a shared cache in.
	 */
	private Map<String, Map<String, List<IElement>>> attributeSearchCache;

	public FilterModes getFilterMode() {
		return mode;
	}

	public String getId() {
		return id;
	}

	public Collection<? extends IElement> evaluateList() throws ComponentRuntimeException {
		if (getFieldName().equals(NamingUtil.getElementnameElement())) {
			return getEvaluator().evaluateTree(dimension);
		} else {
			Map<String, List<IElement>> nameMap = attributeSearchCache != null
					? attributeSearchCache.computeIfAbsent(getFieldName(), f -> dimension.getAttributeSearch(dimension.getAttributeByName(f)))
					: dimension.getAttributeSearch(dimension.getAttributeByName(getFieldName()));
			Collection<String> attributeResult = getEvaluator().evaluateList(nameMap.keySet());
			Set<IElement> tempResultSet = new HashSet<>();
			for (String s : attributeResult) {
				tempResultSet.addAll(nameMap.get(s));
			}
			return tempResultSet;
		}
	}

	public IDimension getDimension() {
		return dimension;
	}

	public void setDimension(IDimension dimension) {
		this.dimension = dimension;
	}

	public void setAttributeSearchCache(Map<String, Map<String, List<IElement>>> attributeSearchCache) {
		this.attributeSearchCache = attributeSearchCache;
	}

}
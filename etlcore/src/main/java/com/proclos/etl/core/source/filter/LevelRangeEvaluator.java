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

package com.proclos.etl.core.source.filter;


import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class LevelRangeEvaluator extends RangeEvaluator implements IDimensionHolder {

	private IDimension dimension;

	public LevelRangeEvaluator(String definition, boolean ignoreCase) throws ConfigurationException {
		super(definition, ignoreCase);
	}

	/** The lengths of the paths from the element up to a root, each once; each ancestor is looked at once. */
	private Set<Integer> getLevels(IElement element, Map<String, Set<Integer>> known) {
		Set<Integer> result = known.get(element.getKey());
		if (result == null) {
			result = new HashSet<>();
			if (element.getParentCount() == 0) {
				result.add(0);
			} else {
				for (IElement p : element.getParents()) {
					for (int level : getLevels(p, known)) {
						result.add(level + 1);
					}
				}
			}
			known.put(element.getKey(), result);
		}
		return result;
	}

	private Set<Integer> getLevels(String elementName) {
		IElement element = dimension.getElementByName(elementName);
		return element != null ? getLevels(element, new HashMap<>()) : Set.of();
	}

	public boolean evaluate(Object value) {
		if (value == null)
			return false;
		Set<Integer> levels = getLevels(value.toString());
		return levels.stream().anyMatch(l -> evaluateRange(l.doubleValue()));
	}

	public void setDimension(IDimension dimension) {
		this.dimension = dimension;
	}

}

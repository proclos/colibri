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

package com.proclos.colibriweb.olap;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * The root element that stands for a dimension's total. A dimension may have many root elements (e.g. one per
 * producer next to "Alle Producer"); the default selection lists the total first, because the first selected
 * element is the filter element when none is chosen.
 */
public final class TotalRoot {

	private TotalRoot() {
	}

	/**
	 * The only root, or among several the first that consolidates every leaf of the dimension with weight 1.
	 * Null if the dimension is empty or no root does.
	 */
	public static IElement find(IDimension dimension) {
		IElement[] roots = dimension.getRootElements();
		if (roots.length == 0) {
			return null;
		}
		if (roots.length == 1) {
			return roots[0];
		}
		int leaves = dimension.getBaseElementCount();
		for (IElement root : roots) {
			if (consolidatesAll(root, leaves)) {
				return root;
			}
		}
		return null;
	}

	/** The root elements in their order, with the total root (if any) moved to the front. */
	public static IElement[] rootsTotalFirst(IDimension dimension) {
		IElement[] roots = dimension.getRootElements();
		if (roots.length < 2) {
			return roots;
		}
		IElement total = find(dimension);
		if (total == null || total == roots[0]) {
			return roots;
		}
		IElement[] ordered = new IElement[roots.length];
		ordered[0] = total;
		int i = 1;
		for (IElement root : roots) {
			if (root != total) {
				ordered[i++] = root;
			}
		}
		return ordered;
	}

	private static boolean consolidatesAll(IElement root, int leaves) {
		if (root.getChildCount() == 0) {
			return leaves == 1;
		}
		Set<String> seen = new HashSet<>();
		Deque<IElement> open = new ArrayDeque<>();
		open.push(root);
		seen.add(root.getName());
		int found = 0;
		while (!open.isEmpty()) {
			IElement parent = open.pop();
			for (IElement child : parent.getChildren()) {
				Double weight = child.getWeight(parent);
				if (weight == null || weight != 1.0) {
					return false; // not a plain sum, so not the total
				}
				if (seen.add(child.getName())) {
					if (child.getChildCount() == 0) {
						found++;
					} else {
						open.push(child);
					}
				}
			}
		}
		return found == leaves;
	}
}

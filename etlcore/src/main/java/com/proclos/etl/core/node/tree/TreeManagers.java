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

package com.proclos.etl.core.node.tree;

import java.util.Collection;
import java.util.concurrent.atomic.AtomicLong;

import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * Tree managers for any {@link IDimension}. The OLAP interfaces know nothing of colibri's tree managers, so copying a dimension
 * into one happens here: a dimension that is a tree manager copies itself, any other is copied element by element.
 */
public final class TreeManagers {

	private TreeManagers() {
	}

	/** A tree manager with copies of these elements of the dimension (ids kept) and of its attributes; see {@link TreeManager#copyOf(IDimension, Collection, AtomicLong)} for a dimension that is not a tree manager. */
	public static ITreeManager copyOf(IDimension dimension, Collection<? extends IElement> elements, AtomicLong idGenerator) {
		if (dimension instanceof ITreeManager manager) {
			return manager.copyOf(elements, idGenerator);
		}
		return TreeManager.copyOf(dimension, elements, idGenerator);
	}

	/**
	 * The tree exporter of a dimension that is a tree manager (every dimension colibri's tree views hand out is one).
	 *
	 * @throws UnsupportedOperationException for any other dimension, as the olap4j wrapper's own {@code getExporter} did
	 */
	public static ITreeExporter exporter(IDimension dimension) {
		if (dimension instanceof ITreeManager manager) {
			return manager.getExporter();
		}
		throw new UnsupportedOperationException("Dimension " + dimension.getName() + " is not a tree manager and has no tree exporter.");
	}
}

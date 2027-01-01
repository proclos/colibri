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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class ElementSelectionHandler {

	private List<ElementWrapper> selectedElementObjects = new ArrayList<>();
	private List<ElementWrapper> elementObjectsBackup = new ArrayList<>();
	private ElementWrapper selectedFilterElement;
	private IAttribute attribute = null;
	private Consumer<ElementWrapper> changeCallback;
	private Collection<ElementWrapper> calculationSelection;
	private List<ElementWrapper> expandedSelection;

	public List<ElementWrapper> getSelectedElementObjects() {
		return selectedElementObjects;
	}

	public ElementWrapper getSelectedElementObject(int index) {
		return index < selectedElementObjects.size() ? selectedElementObjects.get(index) : null;
	}

	public ElementWrapper getSelectedFilterElement() {
		if (selectedFilterElement == null) {
			selectedFilterElement = getSelectedElementObject(0);
		}
		return selectedFilterElement;
	}

	public String getSelectedFilterLabel() {
		return getSelectedFilterElement() != null ? getSelectedFilterElement().toString(getAttribute()) : "-- none --";
	}

	public void setSelectedFilterElement(ElementWrapper selectedFilterElement) {
		boolean changed = !Objects.equals(this.selectedFilterElement, selectedFilterElement);
		this.selectedFilterElement = selectedFilterElement;
		if (changed) {
			notifyChange(selectedFilterElement);
		}
	}

	/** Forgets the filter element without notifying, so that it falls back to the first selected element. */
	public void clearSelectedFilterElement() {
		this.selectedFilterElement = null;
	}

	public void restoreElements() {
		if (!elementObjectsBackup.isEmpty()) {
			selectedElementObjects.clear();
			selectedElementObjects.addAll(elementObjectsBackup);
		}
	}

	public void backup() {
		elementObjectsBackup.clear();
		elementObjectsBackup.addAll(selectedElementObjects);
	}

	public List<ElementWrapper> getBackup() {
		return elementObjectsBackup;
	}

	public void updateElements(Set<String> elements, boolean withBackup) {
		if (withBackup) {
			backup();
		}
		if (elements != null && !elements.isEmpty()) {
			List<Integer> indices = new ArrayList<Integer>();
			for (int i = 0; i < selectedElementObjects.size(); i++) {
				ElementWrapper ew = selectedElementObjects.get(i);
				if (!elements.contains(ew.getElement().getName())) {
					indices.add(i);
				}
			}
			ElementWrapper lastElement = null;
			for (int i = indices.size() - 1; i >= 0; i--) {
				int idx = indices.get(i).intValue();
				lastElement = selectedElementObjects.remove(idx);
			}
			if (selectedElementObjects.isEmpty() && lastElement != null) { // ensure we do not empty dimension completly. Keep topmost element in this case
				selectedElementObjects.add(lastElement);
			}
		}
	}

	public int getElementIndex(IElement element) {
		if (element != null) {
			for (int i = 0; i < getSelectedElementObjects().size(); i++) {
				if (getSelectedElementObjects().get(i).getElement().getName().equals(element.getName())) {
					return i;
				}
			}
		}
		return -1;
	}

	public int getSelectedPathIndex(String path) {
		for (int i = 0; i < getSelectedElementObjects().size(); i++) {
			if (getSelectedElementObjects().get(i).getStringPath().equals(path)) {
				return i;
			}
		}
		return -1;
	}

	public void remove(Integer index) {
		if (index < selectedElementObjects.size()) {
			ElementWrapper e = selectedElementObjects.get(index);
			if (e.equals(selectedFilterElement)) {
				selectedFilterElement = null;
			}
			selectedElementObjects.remove(e);
		}
	}

	// This takes relativlely long time. Do not call it often
	public TreeManager getSelectionTree() {
		TreeManager result = new TreeManager("selection");
		result.setAutoCommit(false);
		for (ElementWrapper w : getSelectedElementObjects()) {
			result.addBaseElement(w.getStringPath(), ElementType.ELEMENT_CONSOLIDATED).setVisible(w.getElement().isVisible());
			;
		}
		for (ElementWrapper w : getSelectedElementObjects()) {
			IElement p = result.getElement(w.getParentStringPath());
			IElement c = result.getElement(w.getStringPath());
			if (p != null) {
				result.addConsolidation(p, c, 1.0);
			}
		}
		result.commitConsolidations();
		return result;
	}

	public Integer getMinSelectionLevel() {
		Integer minLevel = Integer.MAX_VALUE;
		for (ElementWrapper w : getSelectedElementObjects()) {
			minLevel = Math.min(minLevel, w.getParentPath().length);
		}
		return minLevel;
	}

	public IAttribute getAttribute() {
		return attribute;
	}

	public String getAttributeName() {
		return attribute != null ? attribute.getName() : null;
	}

	public void setAttribute(IAttribute attribute) {
		this.attribute = attribute;
	}

	public String getSelectedAttribute() {
		return (getAttribute() != null ? getAttribute().getName() : null);
	}

	public Consumer<ElementWrapper> getChangeCallback() {
		return changeCallback;
	}

	public void setChangeCallback(Consumer<ElementWrapper> changeCallback) {
		this.changeCallback = changeCallback;
	}

	public void notifyChange(ElementWrapper elementWrapper) {
		if (changeCallback != null) {
			changeCallback.accept(elementWrapper);
		}
	}

	public List<ElementWrapper> getExpandedSelection() {
		return expandedSelection;
	}

	public void setExpandedSelection(List<ElementWrapper> expandedSelection) {
		this.expandedSelection = expandedSelection;
	}

	public Collection<ElementWrapper> getCalculationSelection() {
		return calculationSelection != null ? calculationSelection : getExpandedSelection() != null ? getExpandedSelection() : getSelectedElementObjects();
	}

	public void setCalculationSelection(Collection<ElementWrapper> calculationSelection) {
		this.calculationSelection = calculationSelection;
	}
	// -------------------------------------------------------------------------

}

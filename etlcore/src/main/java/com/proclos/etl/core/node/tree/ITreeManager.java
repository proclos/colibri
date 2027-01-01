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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public interface ITreeManager extends IDimension {

	public static enum ElementExpansion {
		FLEXIBLE, FORCED, RESTRICTED
	}

	public enum ConsolidationMode {
		MULTIPLE, FIRST, LAST
	}

	public ITreeElement getElement(String name);

	public ITreeElement provideElement(String name, ElementType type) throws JocException;

	public ITreeElement getChild(IElement element, String childName) throws JocException;

	public ITreeElement getParent(IElement element, String parentName) throws JocException;

	public List<ITreeElement> getAncestors(IElement element, boolean includeElement) throws JocException;

	public List<ITreeElement> getDescendants(IElement element, boolean includeElement) throws JocException;

	public Attribute addAttribute(String name, ElementType type) throws JocException;

	public void addAttributes(IAttribute[] attributes, boolean override);

	public Attribute[] getAttributes() throws OlapException, JocException;

	public void addAttributeValue(IAttribute attribute, IElement element, Object value) throws JocException;

	public void commitAttributeValues() throws JocException;

	public void addElements(IElement[] elements, boolean withConsolidations);

	public void addElements(IElement[] elements, boolean withConsolidations, boolean withAttributes);

	public void retainElements(IElement[] toRetain) throws JocException;

	public void addSubtree(IElement subTreeRoot, IConsolidation[] consolidations) throws JocException;

	public void removeConsolidation(IElement element) throws JocException;

	public void removeConsolidations(IConsolidation[] consolidations) throws OlapException, JocException;

	public void clearConsolidations();

	public ITreeElement renameElement(String oldName, String newName) throws JocException;

	public void addConsolidation(IElement parent, IElement child, Double weight);

	public void addConsolidations(IConsolidation[] consolidations);

	public ITreeElement[] getRootElements() throws OlapException, JocException;

	public ITreeElement addBaseElement(String name, ElementType type) throws JocException, OlapException;

	public ITreeElement addBaseElement(String name, ElementType type, Long id) throws JocException, OlapException;

	public ITreeElement[] getElements() throws OlapException, JocException;

	public Collection<? extends IElement> getElementsSet() throws OlapException, JocException;

	public void commitConsolidations() throws JocException;

	public void clear();

	public List<ITreeElement> getElementsByAttribute(IAttribute attribute, String value);

	public void setId(Long id);

	default public Collection<String> getMatches() {
		return null;
	}

	default public void setMatches(Collection<String> matches) {
	}

	/**
	 * removes the elements
	 * 
	 * @param el
	 *            name of the elements to be removed
	 * @param pa
	 *            name of the parent of the elements to be removed
	 * @throws OlapException
	 *             exception from OLAP server
	 * @throws JocException
	 *             exception from the library itself
	 */
	public void removeElementSubtree(IElement el, boolean keepElement) throws JocException;

	public void setConsolidationMode(ConsolidationMode mode);

	public void sort(Map<String, Boolean> sortDefinition, boolean sortPositions, boolean fallbackToId);

	public int getOpenLevelsCount();

	public void setOpenLevelsCount(int openLevelsCount);

	public ElementExpansion getExpansion();

	public void setExpansion(ElementExpansion expansion);

	public void setType(DimensionType dimensionType);

	public boolean isCompleteDimension();

	public void setCompleteDimension(boolean completeDimension);

	public ITreeElement getSubstitutedRoot();

	public void setSubstitutedRoot(ITreeElement substitutedRoot);

	public void mapElementId(Long oldId, Long newId);

	public ITreeElement getRoot();


	/**
	 * A tree manager with copies of these elements (ids kept) and of this dimension's attributes. For any {@link IDimension}, use
	 * {@link TreeManagers#copyOf}.
	 */
	public ITreeManager copyOf(Collection<? extends IElement> elements, AtomicLong idGenerator);

	/** @return an exporter that writes this tree's elements, consolidations and attributes to a target dimension */
	public ITreeExporter getExporter();

}

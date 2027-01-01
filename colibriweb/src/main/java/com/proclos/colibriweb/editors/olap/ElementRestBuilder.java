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

package com.proclos.colibriweb.editors.olap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.TreeFilterGroup;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ElementAccess.Logic;
import com.proclos.colibriweb.entity.olap.ElementAccess.Mode;
import com.proclos.colibriweb.entity.olap.ElementAccess.Operator;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.etl.core.node.tree.Element;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class ElementRestBuilder extends ElementBuilder {

	public ElementRestBuilder(DynamicDimension dimension, String defaultNumberFormat, String language, String prefix,
			SelectOneMenuListSelector<IAttribute> attributeSelectorTemplate) {
		super(dimension, defaultNumberFormat, language, prefix, attributeSelectorTemplate);
	}

	// TODO move this to treeModel
	protected int buildTree(TreeNode<ITreeFilterable> tree) {
		String filterPrefix = getPrefix();
		int maxChildNodes = 0;
		List<IElement> roots = new ArrayList<>();
		// --- analyse elements ----------------------------------
		for (ITreeManager manager : getDimension().getDynamicForrest().getAll()) {
			Optional<DynamicElement> dynElement = getDimension().getManagedDimension().getDynamicElementById(manager.getId());
			if (dynElement.isPresent()) {
				if (dynElement.get().getType().isBasic()) {
					Element ie = new Element(manager.getName(), ElementType.ELEMENT_STRING, manager.getId());
					String prefix = ie.getName().substring(0, 1);
					if (prefix.equals(filterPrefix)) {
						roots.add(ie);
					}
				}
			} else {
				log.debug("not found");
			}
		}
		// --- build elementTree ---------------------------------
		TreeFilterGroup g = new TreeFilterGroup("group", "Coverage Elements");
		TreeNode<ITreeFilterable> tn = new DefaultTreeNode<>(g.getType(), g, tree);
		if (!roots.isEmpty()) {
			tn.setExpanded(true);
		} else {
			tn.setExpanded(true);
			new DefaultTreeNode<>("noNativeElement", null, tn);
		}
		return maxChildNodes;
	}

	@Override
	public void save(DynamicAccessUI<?> holder, boolean allowNameAutoUpdate) {
		IDynamicAccess element = holder.getElement();
		if (element.getName() != null) {
			setSelectedSynName(element.getTreeName());
			saveSynElement();
		}
		element.getElementFilters().clear();
		for (int i = 0; i < getSampleDimensionElements().size(); i++) {
			ElementWrapper sel = getSampleDimensionElements().get(i);
			ElementAccess ea = new ElementAccess();
			ea.setAccept(Logic.deny);
			ea.setIgnoreCase(true);
			ea.setMode(Mode.nodesToBases);
			ea.setOperator(Operator.contains);
			ea.setValue(sel.getElement().getName());
			ea.setWeight(sel.getWeight());
			ea.setAttribute(String.valueOf(sel.getElement().getId())); // use this for fallback on DynamicElement ID
			element.getElementFilters().add(ea);
			holder.handleFilterParent(ea);
		}

	}

}

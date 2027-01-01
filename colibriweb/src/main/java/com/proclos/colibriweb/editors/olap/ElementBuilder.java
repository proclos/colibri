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

import static org.omnifaces.util.Messages.createError;

import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ElementAccess.Logic;
import com.proclos.colibriweb.entity.olap.ElementAccess.Mode;
import com.proclos.colibriweb.entity.olap.ElementAccess.Operator;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;

public class ElementBuilder extends ElementSelector implements IElementAccessProvider {

	private String selectedSynName;

	private IElement activeSyntheticElement;

	public ElementBuilder(DynamicDimension dimension, String defaultNumberFormat, String language, String prefix,
			SelectOneMenuListSelector<IAttribute> attributeSelectorTemplate) {
		super(dimension, defaultNumberFormat, language, prefix, attributeSelectorTemplate, false);
		includeForrest = false;
	}

	public void removeSyntheticElement() {
		getDimension().getDynamicForrest().removeSyntheticElement(activeSyntheticElement);
	}

	private String getFinalName(String name) {
		if (name != null) {
			String finalSynName = getPrefix() + name;
			return finalSynName;
		}
		return null;
	}

	private boolean isLegal(String name) {
		if (name != null) {
			DynamicDimension w = getDimension();
			String finalSynName = getFinalName(name);
			boolean legal = (activeSyntheticElement != null && finalSynName.equals(activeSyntheticElement.getName()))
					|| w.getElementByName(finalSynName) == null;
			return legal;
		}
		return false;
	}

	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		if (!isLegal(obj.toString())) {
			DynamicDimension w = getDimension();
			String errorMessage = "Name " + getFinalName(obj.toString()) + " is already in use in " + w.getName();
			throw new ValidatorException(createError(errorMessage));
		}
	}

	public void saveSynElement() {
		if (selectedSynName != null) {
			String finalSynName = getFinalName(selectedSynName);
			boolean legal = isLegal(selectedSynName);
			if (!legal) {
				error("Name " + finalSynName + " is already in use in dimension " + getDimension().getName());
				PrimeFaces.current().ajax().update("messages");
			}
		}
	}

	public String getSelectedSynName() {
		return selectedSynName;
	}

	public void setSelectedSynName(String selectedSynName) {
		this.selectedSynName = selectedSynName;
	}

	public IElement getActiveSyntheticElement() {
		return activeSyntheticElement;
	}

	public void setActiveSyntheticElement(IElement activeSyntheticElement) {
		this.activeSyntheticElement = activeSyntheticElement;
		if (activeSyntheticElement != null) {
			String displayName = activeSyntheticElement.getName().startsWith(getPrefix()) ? activeSyntheticElement.getName().substring(1)
					: activeSyntheticElement.getName();
			setSelectedSynName(displayName);
			updateSampleSelection();
		}
	}

	public void updateSampleSelection() {
		setSampleDimensionElements(new NotificationList<>());
		if (activeSyntheticElement != null) {
			for (IElement c : activeSyntheticElement.getChildren()) {
				ElementWrapper s = new ElementWrapper(c, new String[] {});
				s.setWeight(c.getWeight(activeSyntheticElement));
				getSampleDimensionElements().add(s);
			}
		}
	}

	public boolean updateElementSelection(boolean isFilter) {
		return false;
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
			ElementWrapper child = getSampleDimensionElements().get(i);
			ElementAccess ea = new ElementAccess();
			ea.setSortOrder(i);
			ea.setAccept(Logic.accept);
			ea.setIgnoreCase(true);
			ea.setMode(Mode.nodesToBases);
			ea.setOperator(Operator.equal);
			ea.setValue(child.getElement().getName());
			ea.setWeight(child.getWeight());
			element.getElementFilters().add(ea);
			holder.handleFilterParent(ea);
		}

	}

}

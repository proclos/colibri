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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;

import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.olap.DynamicElementRename;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.core.util.DimensionMetadataUtil;

import jakarta.enterprise.context.Dependent;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class DynamicElementUI extends DynamicAccessUI<DynamicElement> {

	private static final Logger log = LogManager.getLogger(DynamicElementUI.class);

	private FilterBuilder<DynamicElement> filterBuilder;
	private SelectOneMenuListSelector<DynamicType> typeSelector;

	@Override
	public void clear() {
		super.clear();
		filterBuilder = null;
		typeSelector = null;
	}

	@Override
	protected DynamicElement getShadowCopy() {
		DynamicElement copy = getPersistedEntity().shallowCopyOf(new DynamicElement());
		copy.setId(getPersistedEntity().getId()); // necessary for localDynCache hashkey usage
		return copy;
	}

	@Override
	protected void refreshUI() {
		if (getPanel() != null && getPanel().getExpanded()) {
			switch (getElement().getType()) {
				case FILTER: {
					PrimeFaces.current().ajax().update("dynamicPanel:previewTree");
					PrimeFaces.current().ajax().update("dynamicPanel:previewCount");
					break;
				}
				default: {
					PrimeFaces.current().ajax().update("dynamicPanel:previewTree");
					PrimeFaces.current().ajax().update("dynamicPanel:previewCount");
					PrimeFaces.current().ajax().update("dynamicPanel:nameField");
				}
			}
		}
	}

	@Override
	protected void applyShadowCopy() {
		DynamicElement copy = getElement();
		copy.shallowCopyOf(getPersistedEntity());
	}

	public void validateName(FacesContext context, UIComponent component, Object obj, String currentName) throws ValidatorException {
		String name = (String) obj;
		if (currentName != null && name != null && name.trim().equalsIgnoreCase(currentName)) {
			return; // unchanged
		}
		checkFree(name, getElement().getId());
	}

	/** {@code excludeId}: the element being edited, null for a clone, which may not keep its source's name. */
	private void checkFree(String name, Long excludeId) throws ValidatorException {
		Long viewId = getElement().getView() != null ? getElement().getView().getId() : null;
		ValidationUtil.check(NamingRules.dynamicElementName(ValidationUtil.entityManager(), getElement().getDimension().getId(), viewId, name, excludeId));
	}

	@Override
	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateName(context, component, obj, getPersistedEntity().getName());
	}

	public void validateClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		checkFree((String) obj, null);
	}

	@Override
	public void handleFilterParent(ElementAccess ea) {
		ea.setElement(getPersistedEntity());
	}

	@Override
	protected DynamicElement saveEntity(EntityManager manager, DynamicElement entity) {
		for (ElementAccess ea : getPersistedEntity().getElementFilters()) {
			if (ea.isNew()) { // remove temp ids to be mergeable
				ea.setId(null);
			}
		}
		DynamicElement saved = HibernateUtil.checkMerge(manager, entity);
		// the layouts reference it by name (layout version 2): a rename rewrites them in the same transaction
		saved.setOrigName(entity.getOrigName());
		manager.flush();
		DynamicElementRename.afterSave(manager, saved);
		entity.setOrigName(saved.getOrigName());
		return saved;
	}

	@Override
	public String getPrefix() {
		return getEntity().getView() == null ? DimensionMetadataUtil.DYNPREFIX : DimensionMetadataUtil.SYNPREFIX;
	}

	@Override
	protected void checkProjection() {
		try {
			if (getCalendarEdit().getTimeUtil().getProjectionSelector().getSelection() != null) {
				getConsolidatesSelector().setSelection(true);
				getElement().setCalcConsolidates(true);
				Levels projection = getCalendarEdit().getTimeUtil().getProjectionSelector().getSelection();
				getCalendarEdit().getTimeUtil().setProjectionPattern(getCalendarEdit().getTimeUtil().getDefaultProjectionPattern(projection));
				getCalendarEdit().calculate();
			} else {
				getConsolidatesSelector().setSelection(false);
				getElement().setCalcConsolidates(false);
				getCalendarEdit().calculate();
			}
			PrimeFaces.current().ajax().update("dynamicPanel:consolidates");
		} catch (Exception e) {
			log.warn("Projection not checked: " + Errors.describe(e), e);
		}
	}

	@Override
	public FilterBuilder<DynamicElement> getFilterBuilder() {
		if (filterBuilder == null && isManaged()) {
			filterBuilder = new FilterBuilder<DynamicElement>(this);
		}
		return filterBuilder;
	}

	@Override
	public Class<DynamicElement> getEntityClass() {
		return DynamicElement.class;
	}

	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<DynamicType> getTypeSelector() {
		if (typeSelector == null) {
			List<DynamicType> root = new ArrayList<>();

			boolean isNew = getPersistedEntity().isNew();
			boolean isComposite = !getPersistedEntity().getType().isBasic();
			boolean isTime = getDynamicDimension().getManagedDimension().isTimeDimension();

			for (DynamicType dt : DynamicType.values()) {

				boolean addType = true;

				switch (dt) {

					case FILTER:
					case RANKING:
					case EXPLICIT: {
						if (!isNew && isComposite) {
							addType = false;
						}
						break;
					}
					case TIMECOMPARE: // fallthrough
					case TIME: {
						if ((!isNew && isComposite) || !isTime) {
							addType = false;
						}
						break;
					}
					case COMPOSITION: // fallthrough
					case ALL_THE_REST: {
						if (!isNew && !isComposite) {
							addType = false;
						}
						break;
					}
				}

				if (addType) {
					root.add(dt);
				}
			}
			List<DynamicType> list = new ArrayList<>();
			list.add(getElement().getType());
			typeSelector = new SelectOneMenuListSelector<DynamicType>(list, root);
		}
		return typeSelector;
	}

	// ---------------------------------------------------------------------
	public void setTypeSelector(SelectOneMenuListSelector<DynamicType> typeSelector) {
		this.typeSelector = typeSelector;
	}

	@Override
	public void close() {
		getPanel().setPanelExpanded(false);
	}

	/** The panel's save: what can't be saved keeps the panel open, so that the input isn't lost. */
	@Transactional
	public void saveAndClose(PanelHelper panel) {
		if (!isValid()) {
			warn(getElement().getName() == null ? "Not saved: the element needs a name." : "Not saved: the element has no members.");
			return;
		}
		if (formulaRefused()) {
			return;
		}
		persist();
		panel.setPanelExpanded(false);
	}

	@Override
	@Transactional
	public String persist() {
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		saveChanges();
		return super.persist();
	}
}

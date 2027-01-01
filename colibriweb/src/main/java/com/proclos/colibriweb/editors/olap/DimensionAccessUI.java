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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jdom2.Verifier;
import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.user.GroupModule;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.system.Security;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.DimensionMetadataUtil;

import jakarta.enterprise.context.Dependent;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class DimensionAccessUI extends DynamicAccessUI<DimensionAccess> {

	private static final Logger log = LogManager.getLogger(DimensionAccessUI.class);

	@Inject
	protected GroupModule groupModule;

	private SelectOneMenuListSelector<ColibriGroup> userGroupSelector;
	private FilterBuilder<DimensionAccess> filterBuilder;

	@Override
	public void clear() {
		super.clear();
		filterBuilder = null;
		userGroupSelector = null;
	}

	@Override
	public void initEditor(DynamicDimension dim) throws ComponentRuntimeException {
		super.initEditor(dim);
		if (getEntity().getType() == null) {
			getEntity().setType(DynamicType.FILTER);
		}
	}

	@Override
	protected DimensionAccess getShadowCopy() {
		DimensionAccess copy = getPersistedEntity().shallowCopyOf(new DimensionAccess());
		copy.setId(getPersistedEntity().getId()); // necessary for localDynCache hashkey usage
		return copy;
	}

	@Override
	protected void applyShadowCopy() {
		DimensionAccess copy = getElement();
		copy.shallowCopyOf(getPersistedEntity());
	}

	@Override
	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		// syntactic validation
		String name = (String) obj;
		if (name != null) {
			name = name.toLowerCase().trim();
			final String reason = Verifier.checkCharacterData(name);
			if (reason != null) {
				throw new ValidatorException(createError(reason));
			}
		} else {
			throw new ValidatorException(createError("Name must not be empty"));
		}
		// check transient instances
		DimensionAccess element = getElement().getDimension().find(getElement().getDimension().getDimensionAccess(), (String) obj);
		boolean transientExists = element != null && !Objects.equals(element.getId(), getElement().getId());
		if (transientExists) {
			throw new ValidatorException(createError("Name already in use"));
		}
		// check database for persistent objects
		ValidationUtil.requireUnique("from DimensionAccess da where da.name is not null and da.dimension.id=" + getElement().getDimension().getId()
				+ " and lower(da.name) = :value and da.id != " + getElement().getId(), name, getElement().getName(), "Name already in use");
	}

	@Override
	public void handleFilterParent(ElementAccess ea) {
		ea.setDimension(getPersistedEntity());

	}

	@Override
	protected DimensionAccess saveEntity(EntityManager manager, DimensionAccess entity) {
		// the edited copy brought the ones the page has: read in an earlier request, and refused at the commit unless loaded
		entity.setDimension(HibernateUtil.getManagedReference(manager, entity.getDimension()));
		entity.setGroup(HibernateUtil.getManagedReference(manager, entity.getGroup()));
		for (ElementAccess ea : getPersistedEntity().getElementFilters()) {
			HibernateUtil.checkMerge(getEntityManager(), ea);
		}
		return HibernateUtil.checkMerge(manager, entity);
	}

	@Override
	public String getPrefix() {
		return DimensionMetadataUtil.DYNPREFIX;
	}

	public SelectOneMenuListSelector<ColibriGroup> getUserGroupSelector() {
		if (userGroupSelector == null) {
			try {
				ColibriUser currentUser = getCurrentUser();
				ColibriUser user = getEntityManager().find(ColibriUser.class, currentUser.getId());
				List<ColibriGroup> selectionRoot = new ArrayList<>();
				List<ColibriGroup> groups = groupModule.getList().getMasterData();
				for (ColibriGroup grp : groups) {
					if (Security.instance().hasAdminPermission() || user.hasGroup(grp.getName())) {
						selectionRoot.add(grp);
					}
				}
				List<ColibriGroup> selectionList = new ArrayList<>();
				if (getElement().getGroup() != null) {
					selectionList.add(getElement().getGroup());
				}
				userGroupSelector = new SelectOneMenuListSelector<ColibriGroup>(selectionList, selectionRoot);
				userGroupSelector.setSelectCallback(() -> onUserGroupChanged());
			} catch (Exception e) {
				log.warn("User groups of the access rule not listed: " + Errors.describe(e), e);
			}
		}
		return userGroupSelector;
	}

	public void setUserGroupSelector(SelectOneMenuListSelector<ColibriGroup> userGroupSelector) {
		this.userGroupSelector = userGroupSelector;
	}

	public void onUserGroupChanged() {
		getElement().setGroup(getUserGroupSelector().getSelection());
	}

	@Override
	public FilterBuilder<DimensionAccess> getFilterBuilder() {
		if (filterBuilder == null && isManaged()) {
			filterBuilder = new FilterBuilder<DimensionAccess>(this);
		}
		return filterBuilder;
	}

	@Override
	protected void refreshUI() {
		if (getPanel().getExpanded()) {
			PrimeFaces.current().ajax().update("accessPanel:previewTree");
			PrimeFaces.current().ajax().update("accessPanel:previewCount");
		}
	}

	@Override
	public Class<DimensionAccess> getEntityClass() {
		return DimensionAccess.class;
	}

	@Override
	public void close() {
		getPanel().setPanelExpanded(false);
	}

	@Override
	@Transactional
	public String persist() {
		refresh(true); // the rows as the panel has them now
		if (!isValid()) { // and nothing may be stored: a rule that allows nothing hides the whole dimension from its group
			warn(getElement().getName() == null ? "Not saved: the rule needs a name."
					: "Not saved: the rule allows no element, so its group would see nothing of the dimension. Add a filter that finds elements, or delete the rule to lift the restriction.");
			return null;
		}
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		saveChanges();
		String outcome = super.persist();
		close();
		return outcome;
	}
}

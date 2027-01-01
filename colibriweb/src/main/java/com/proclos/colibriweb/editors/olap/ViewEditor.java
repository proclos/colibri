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

import com.proclos.etl.core.util.Errors;

import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.system.Security;

import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class ViewEditor extends LayoutEditor<View> {

	private ViewDetail viewDetail = null;

	// ---------------------------------------------------------------
	public ViewEditor() {
	}

	@Override
	public void close() {
		userSession.redirectToLandingPage();
	}

	@Override
	public ViewDetail getViewDetail() {
		if (viewDetail == null) {
			try {
				viewDetail = new ViewDetail(getView(), getCurrentUser(), null);
				viewDetail.setCalcCallback(() -> calcDone());
				viewDetail.setPlanning(Boolean.TRUE.equals(getPlanning().getPlanningEnabled())); // a new detail (e.g. after saving) keeps planning's zero suppression
			} catch (Exception e) {
				log.error("Failed to open View: " + e.getMessage(), e);
				// this.addErrorMessage("Failed to open View "+getView().getName()+":
				// "+Errors.describe(e));
				viewDetail = new ViewDetail();
			}
		}
		return viewDetail;
	}

	// ---------------------------------------------------------------
	public void setViewDetail(ViewDetail viewDetail) {
		this.viewDetail = viewDetail;
		dataModel = null;
	}

	public void calcDone() {
		if (dataModel != null) {
			dataModel.setSelectedRows(null);
		}
	}

	// -------------------------------------------------------------------------
	// routine to clone the current view
	// -------------------------------------------------------------------------
	@Transactional
	public void cloneEntity() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		try {
			EntityManager manager = getEntityManager();
			View persistentView = manager.find(View.class, getPersistedEntity().getId());
			manager.refresh(persistentView); // we want fresh copy from db
			View view = persistentView.copyOf();
			view.setName(getCloneName());
			view.setId(null);
			view.preparePersist(manager, true);
			manager.flush();
			redirect(open(view.getId()));
			info("View cloned");
		} finally {
		}
	}

	@Override
	protected View provideShallowCopy() {
		return getPersistedEntity().shallowCopyOf(new View());
	}

	@Override
	public Class<View> getEntityClass() {
		return View.class;
	}

}

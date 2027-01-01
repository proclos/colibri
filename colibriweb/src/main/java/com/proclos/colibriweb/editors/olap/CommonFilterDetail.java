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
import com.proclos.etl.core.util.Errors;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IDimension;

public class CommonFilterDetail extends LayoutDetail<DashboardView> {

	/** The stored filters could not be loaded: what is shown then must not replace them. Set by init(), which super() calls: no initializer. */
	private boolean loadFailed;

	private static final Logger log = LogManager.getLogger(CommonFilterDetail.class);

	/** The common filters of a dashboard calculated for the portal group {@code portalRole} (null: none). */
	public CommonFilterDetail(DashboardView v, ColibriUser user, IPortalRole portalRole, DynamicElementCache dynCache, ViewLoadResult existingDimensions)
			throws RuntimeException {
		super(v, user, portalRole, dynCache, existingDimensions);
	}

	@Override
	protected void init(DashboardView v, ViewLoadResult existingDimensions) {
		try {
			String xml = v.getComponentXML();
			ViewLoadResult result = null;
			if (xml != null) { // common filter view detail
				ViewLoader loader = new ViewLoader(getView().getConnection(), getView().getConnection().getDatabase().getDimensions(false), getUser(),
						getPortalRole(), v.getId(), false);
				Element ele = XMLUtil.stringTojdom(xml);
				result = loader.load(ele, getDynCache());
				getFilters().addAll(result.filterDimensions);
				getUnused().addAll(result.passiveDimensions);
				getRows().addAll(result.rowDimensions);
				getColumns().addAll(result.columnDimensions);
			} else {
				for (IDimension d : getView().getConnection().getDatabase().getDimensions(false)) {
					DynamicDimension dd = getView().getConnection().managedDimension(d.getName()).getDynamicDimension(getUser(), getPortalRole(),
							false, getDynCache(), v.getId());
					dd.addRootElements(dd.getSelectionHandler());
					getUnused().add(dd);
				}
			}
			log.info("Loading view finished: " + v.getName());
			setAutoCalc(false);
		} catch (Exception e) {
			loadFailed = true;
			log.warn("Filter View not loaded: " + Errors.describe(e), e);
			addErrorMessage("The common filters could not be loaded and stay as they are stored: " + Errors.describe(e));
		}
	}

	@Override
	public void saveToEntity() {
		if (!loadFailed) {
			super.saveToEntity();
		}
	}

	public void addToFilters(DynamicDimension dimension, int index) {
		getFilters().add(index, dimension);
	}

	public void addToUnused(DynamicDimension dimension, int index) {
		getUnused().add(index, dimension);
	}

	@Override
	public DashboardView getEntity() {
		return getView();
	}

	@Override
	public DashboardView getPersistedEntity() {
		return getView();
	}

	@Override
	public void applyChanges() {
		saveToEntity();
	}

	@Override
	public void saveChanges() {
		applyChanges();
	}

	@Override
	public void revertChanges() {
	}

	@Override
	public boolean isEmbedded() {
		return false;
	}

}

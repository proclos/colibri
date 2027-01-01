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

import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;

public class ViewSettingsEditor {

	private static final Logger log = LogManager.getLogger(ViewSettingsEditor.class);

	private View view = null;

	private SelectOneMenuListSelector<ICube> cubeSelector = null;

	// ---------------------------------------------------------------------
	// public CreateViewEditor(..)
	// ---------------------------------------------------------------------
	// constructor
	// ---------------------------------------------------------------------
	public ViewSettingsEditor(Project project, Connection connection) {
		view = new View();
		view.setProject(project);
		view.setConnection(connection);
		if (getCubeSelector().getSelection() != null) {
			onCubeSelect();
		}
	}

	public ViewSettingsEditor(View view) {
		this.view = view;
	}

	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	public void validateName(FacesContext context, UIComponent component, Object obj, String currentName) throws ValidatorException {
		if (getEntity().getProject() != null && getEntity().getConnection() != null) {
			String newName = (String) obj;
			if (currentName != null && newName != null && newName.trim().equalsIgnoreCase(currentName)) {
				return; // unchanged
			}
			Long excludeId = currentName != null ? getEntity().getId() : null;
			if (getEntity() instanceof DashboardView dashboardView) {
				Long dashboardId = dashboardView.getDashboard() != null ? dashboardView.getDashboard().getId() : null;
				ValidationUtil.check(NamingRules.dashboardViewName(ValidationUtil.entityManager(), dashboardId, newName, excludeId));
			} else {
				ValidationUtil.check(NamingRules.viewName(ValidationUtil.entityManager(), getEntity().getProject().getId(), getEntity().getConnection().getId(),
						newName, excludeId));
			}
		}
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// public SelectOneMenuListSelector<ICube> getCubeSelector()
	// ---------------------------------------------------------------------
	// returns a list-selector to choose a cube
	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<ICube> getCubeSelector() {
		if (cubeSelector == null) {

			// --- create selectorLists --------------------------
			List<ICube> selectionRoot = new ArrayList<ICube>();
			List<ICube> selectionList = new ArrayList<ICube>();

			// --- add possible cubes to choose ------------------
			if (getEntity().getProject() != null && getEntity().getConnection() != null) {
				try {
					IDatabase db = getEntity().getConnection().getDatabase();
					if (db != null) {
						for (ICube c : db.getCubes(false)) {
							selectionRoot.add(c);
						}
					}
				} catch (Exception e) {
					log.warn("Cubes not listed: " + Errors.describe(e), e);
				}
			}
			if (selectionRoot.size() == 1) {
				selectionList.add(selectionRoot.get(0));
			}
			cubeSelector = new SelectOneMenuListSelector<ICube>(selectionList, selectionRoot);
			cubeSelector.setSelectCallback(() -> onCubeSelect());
		}
		return cubeSelector;
	}

	// ---------------------------------------------------------------------
	public void setCubeSelector(SelectOneMenuListSelector<ICube> cubeSelector) {
		this.cubeSelector = cubeSelector;
	}

	// ---------------------------------------------------------------------
	public void onCubeSelect() {
		view.setType(cubeSelector.getSelection().getName());
	}

	// -------------------------------------------------------------------------
	public View getEntity() {
		return view;
	}

	public String getOlapDatabaseName() {
		if (getCubeSelector().getSelection() != null) {
			return getCubeSelector().getSelection().getDatabase().getName();
		}
		return "";
	}

}

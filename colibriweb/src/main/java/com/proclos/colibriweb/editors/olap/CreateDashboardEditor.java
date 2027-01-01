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

import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.util.ValidationUtil;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;

public class CreateDashboardEditor {

	private String name;
	private Project project;
	private String description;
	private Dashboard dashboard = null;
	private Connection connection;

	private SelectOneMenuListSelector<Project> projectSelector = null;
	private SelectOneMenuListSelector<Connection> connectionSelector = null;

	// ---------------------------------------------------------------------
	// public CreateViewEditor(..)
	// ---------------------------------------------------------------------
	// constructor
	// ---------------------------------------------------------------------
	public CreateDashboardEditor(String name, Project project, Connection connection) {
		this.name = name;
		this.project = project;
		this.connection = connection;
	}

	// ---------------------------------------------------------------------
	public CreateDashboardEditor(Dashboard dashboard) {
		this.dashboard = dashboard;
		this.name = dashboard.getName();
		this.project = dashboard.getProject();
		this.connection = dashboard.getConnection();
		this.description = dashboard.getDescription();
	}

	// ---------------------------------------------------------------------
	public void applyToDashboard(Dashboard db) {
		db.setName(getName());
		db.setProject(getProject());
		db.setConnection(getConnection());
		db.setDescription(getDescription());
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// Property name
	// ---------------------------------------------------------------------
	public String getName() {
		return name;
	}

	// ---------------------------------------------------------------------
	public void setName(String name) {
		this.name = name;
	}

	// ---------------------------------------------------------------------
	/** {@code excludeId}: the dashboard being renamed, null for a new one or a copy (NamingRules, as the API). */
	public void validateName(FacesContext context, UIComponent component, Object obj, Long excludeId) throws ValidatorException {
		ValidationUtil.check(NamingRules.dashboardName(ValidationUtil.entityManager(), getConnection().getId(), (String) obj, excludeId));
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// Property project
	// ---------------------------------------------------------------------
	public Project getProject() {
		return project;
	}

	// ---------------------------------------------------------------------
	public void setProject(Project project) {
		this.project = project;
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// public SelectOneMenuListSelector<Project> getProjectSelector()
	// ---------------------------------------------------------------------
	// returns a list-selector to choose a project
	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<Project> getProjectSelector() {
		if (projectSelector == null) {

			// --- create selectorLists --------------------------
			List<Project> selectionRoot = new ArrayList<Project>();
			List<Project> selectionList = new ArrayList<Project>();

			// --- add possible projects to choose ---------------
			selectionRoot.add(null);

			// --- add already chosen project --------------------
			if (project != null) {
				selectionList.add(project);
			}

			// --- create selector -------------------------------
			projectSelector = new SelectOneMenuListSelector<Project>(selectionList, selectionRoot);
		}
		return projectSelector;
	}

	// ---------------------------------------------------------------------
	// public SelectOneMenuListSelector<Project> getProjectSelector()
	// ---------------------------------------------------------------------
	// returns a list-selector to choose a project
	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<Connection> getConnectionSelector() {
		if (connectionSelector == null) {

			// --- create selectorLists --------------------------
			List<Connection> selectionRoot = new ArrayList<>();
			List<Connection> selectionList = new ArrayList<>();

			// --- add possible projects to choose ---------------
			selectionRoot.add(null);

			// --- add already chosen project --------------------
			if (connection != null) {
				selectionList.add(connection);
			}

			// --- create selector -------------------------------
			connectionSelector = new SelectOneMenuListSelector<Connection>(selectionList, selectionRoot);
		}
		return connectionSelector;
	}

	// ---------------------------------------------------------------------
	public void setProjectSelector(SelectOneMenuListSelector<Project> projectSelector) {
		this.projectSelector = projectSelector;
	}

	// ---------------------------------------------------------------------
	public void validateProject(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		if (project == null) {
			throw new ValidatorException(createError("Project required"));
		}
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public Dashboard getDashboard() {
		return dashboard;
	}

	public void setDashboard(Dashboard dashboard) {
		this.dashboard = dashboard;
	}

	public Connection getConnection() {
		return connection;
	}

	public void setConnection(Connection connection) {
		this.connection = connection;
	}
}

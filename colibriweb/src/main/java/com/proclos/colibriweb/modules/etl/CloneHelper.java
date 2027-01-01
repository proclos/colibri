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

package com.proclos.colibriweb.modules.etl;

import static org.omnifaces.util.Messages.createError;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.system.UserSession;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import jakarta.enterprise.context.Dependent;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;

@Dependent
public class CloneHelper {

	private int mode = modeCopy;
	private int target = targetCurrent;
	private boolean withDependencies = false;
	private boolean updateDependencies = true;
	private Project targetProject;
	private String newProjectName;
	private String newComponentName;
	private boolean overwrite = false;
	private Project initialProject;
	private Component component;
	private String initialComponentName;

	private SelectOneMenuListSelector<Project> projectSelector = null;

	public static final int modeCopy = 1;
	public static final int modeMove = 2;
	public static final int modeDelete = 3;
	public static final int targetCurrent = 1;
	public static final int targetExisting = 2;
	public static final int targetNew = 3;

	@Inject
	UserSession userProvider;

	@Inject
	ETLProjectModule etlProjectModule;

	public CloneHelper() {
	}

	public void setComponent(Component component) {
		Project initialProject = component.getProject();
		String initialComponentName = component.getName();
		this.targetProject = initialProject;
		this.initialProject = initialProject;
		this.initialComponentName = initialComponentName;
		this.component = component;
	}

	public int getMode() {
		return mode;
	}

	public void setMode(int mode) {
		this.mode = mode;
	}

	public Boolean isModeCopy() {
		return mode == modeCopy;
	}

	public Boolean isModeMove() {
		return mode == modeMove;
	}

	public Boolean isModeDelete() {
		return mode == modeDelete;
	}

	public int getTarget() {
		return target;
	}

	public void setTarget(int target) {
		this.target = target;
		if (target == targetNew) {
			overwrite = false; // the dialog doesn't show the checkbox for a new project: a box ticked before must not count
		}
		if (target != targetCurrent) {
			newComponentName = initialComponentName;
		} else {
			newComponentName = null;
		}
	}

	public Boolean isTargetCurrent() {
		return target == targetCurrent;
	}

	public Boolean isTargetExisting() {
		return target == targetExisting;
	}

	public Boolean isTargetNew() {
		return target == targetNew;
	}

	public boolean isUpdateDependencies() {
		return updateDependencies;
	}

	public void setUpdateDependencies(boolean updateDependencies) {
		this.updateDependencies = updateDependencies;
	}

	public Project getTargetProject() {
		return targetProject;
	}

	public void setTargetProject(Project targetProject) {
		this.targetProject = targetProject;
	}

	public String getNewProjectName() {
		return newProjectName;
	}

	public void setNewProjectName(String newProjectName) {
		this.newProjectName = newProjectName;
	}

	public SelectOneMenuListSelector<Project> getProjectSelector() {
		if (projectSelector == null) {
			List<Project> selectionRoot = new ArrayList<Project>();
			List<Project> projects = etlProjectModule.getList().getMasterData();
			selectionRoot.addAll(projects);
			List<Project> selectionList = new ArrayList<Project>();
			if (targetProject != null) {
				selectionList.add(targetProject);
			}
			projectSelector = new SelectOneMenuListSelector<Project>(selectionList, selectionRoot);
		}
		return projectSelector;
	}

	public void setProjectSelector(SelectOneMenuListSelector<Project> projectSelector) {
		this.projectSelector = projectSelector;
	}

	public void checkInvalidCharacters(String name) throws ValidatorException {
		String messageId = "Name invalid: May not contain the following characters: .&<>\"\'";
		if (name.contains("&") || name.contains(".") || name.contains("<") || name.contains(">") || name.contains("\"") || name.contains("\'")) {
			throw new ValidatorException(createError(messageId));
		}
	}

	/**
	 * A new project's name: never one that exists, whatever the overwrite checkbox says (it isn't shown for a new project;
	 * the copy would go into the existing project, see ETLComponentEditor.executeInstanceActionInternal).
	 */
	public void validateProjectName(FacesContext context, UIComponent c, Object obj) throws ValidatorException {
		String name = (String) obj;
		if (name != null) {
			name = name.toLowerCase().trim();
			checkInvalidCharacters(name);
		}
		ValidationUtil.requireUnique("from Project project where project.name is not null and lower(project.name) = :value", name, null,
				"already exists");
	}

	public void validateComponentName(FacesContext context, UIComponent c, Object obj) throws ValidatorException {
		if (!overwrite && targetNew != target) {
			StringBuffer cTypes = new StringBuffer("(");
			cTypes.append(component.getdType());
			if (component.getdType() == ComponentTypes.EXTRACT) {
				cTypes.append("," + ComponentTypes.TRANSFORM);
			}
			if (component.getdType() == ComponentTypes.TRANSFORM) {
				cTypes.append("," + ComponentTypes.EXTRACT);
			}
			cTypes.append(")");
			String name = (String) obj;
			if (name != null) {
				name = name.toLowerCase().trim();
				checkInvalidCharacters(name);
			}
			ValidationUtil.requireUnique("from Component component where component.name is not null and component.dType in " + cTypes
					+ " and component.project.id = " + targetProject.getId() + " and lower(component.name) = :value", name, null, "already exists");
		} else if (obj != null) {
			checkInvalidCharacters(obj.toString());
			// Overwrite replaces a component of the same type (ETLComponentEditor.copyInstance). Extracts and transforms share
			// their names, so a name of the other kind would end up twice: refused also with overwrite.
			int other = component.getdType() == ComponentTypes.EXTRACT ? ComponentTypes.TRANSFORM
					: component.getdType() == ComponentTypes.TRANSFORM ? ComponentTypes.EXTRACT : -1;
			if (other >= 0 && targetNew != target) {
				ValidationUtil.requireUnique("from Component component where component.name is not null and component.dType = " + other
						+ " and component.project.id = " + targetProject.getId() + " and lower(component.name) = :value", obj.toString().trim(), null,
						"already exists as " + (other == ComponentTypes.EXTRACT ? "an extract" : "a transform") + "; overwrite replaces only a "
								+ (other == ComponentTypes.EXTRACT ? "transform" : "extract") + " of that name");
			}
		}
	}

	public String getNewComponentName() {
		return newComponentName;
	}

	public void setNewComponentName(String newComponentName) {
		this.newComponentName = newComponentName;
	}

	public boolean isOverwrite() {
		return overwrite;
	}

	public void setOverwrite(boolean overwrite) {
		this.overwrite = overwrite;
	}

	public boolean isWithDependencies() {
		return withDependencies;
	}

	public void setWithDependencies(boolean withDependencies) {
		this.withDependencies = withDependencies;
	}

}

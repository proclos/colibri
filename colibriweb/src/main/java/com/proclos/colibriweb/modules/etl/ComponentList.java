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

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.addGlobalWarn;

import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.ModuleList;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.rules.NamingRules.NameProblem;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

public abstract class ComponentList<T extends Component> extends ModuleList<T> {

	@Inject
	SyncUtil syncUtil;

	@Override
	protected void applyCustomFilters(CriteriaWrapper<T, ?> criteriaWrapper) {
		criteriaWrapper.addPredicate(AccessUtil.getAuthCriterion("project", getCurrentUser(), criteriaWrapper, getConfig().getScope(), true, true));
		super.applyCustomFilters(criteriaWrapper);
	}

	@Override
	public boolean isImportable() {
		return globalProject.getProject() != null && !globalProject.getProject().isNew() && security.hasManagePermission();
	}

	@Override
	protected void preRemove(Component instance, EntityManager manager) {
		try {
			try {
				IProject project = (IProject) getConfigManager().getProject(instance.getProject().getName());
				List<String> deps = project.getDirectDependents(instance.getLocator().toString(), false);
				for (String d : deps) {
					Locator depLoc = Locator.parse(d);
					if (!depLoc.isRoot()) { // unused components are considered as dependencies of the project for flow graph but can be deleted without warning
						addGlobalWarn("Still referenced by " + depLoc.getManager().substring(0, depLoc.getManager().length() - 1) + " "
								+ depLoc.getName() + ". Manual fix required.");
					}
				}
			} catch (Exception e) {
				// ignore this error in dep. handling, which may be caused by corrupt xml
			}
			getConfigManager().removeElement(instance.getLocator());
			getConfigManager().getProjectManager().remove(instance.getProject().getName());
			// remove dependencies
			syncUtil.preRemoveComponent(instance);
		} catch (Exception e) {
			addGlobalError(Messages.message("etl.xml.delete.failed") + ": " + Errors.describe(e));
		}
	}

	/** The import updates the component of exactly this name: any other of its name space with it (another case, a transform for an extract) is refused. */
	private void checkName(Element element) throws ImportException {
		String name = element.getAttributeValue("name");
		Long projectId = globalProject.getProject().getId();
		Long existing = getEntityManager().createQuery("select c.id from " + getEntityClass().getSimpleName() + " c where c.project.id = :project and c.name = :name", Long.class)
				.setParameter("project", projectId).setParameter("name", name).getResultStream().findFirst().orElse(null);
		NameProblem problem = NamingRules.componentName(getEntityManager(), projectId, ETLLocatorUtil.getComponentType(element.getName() + "s"), name, existing);
		if (problem != null) {
			throw new ImportException(name + ": " + problem.message());
		}
	}

	@Override
	protected List<String> importAllElements(Element element) throws ImportException {
		List<String> duplicates = NamingRules.duplicates(element.getChildren(), "imported components");
		if (!duplicates.isEmpty()) {
			throw new ImportException(String.join("; ", duplicates));
		}
		return super.importAllElements(element);
	}

	@Override
	protected ITransferableEntity importSingleElement(Element element) throws ImportException {
		if (isImportable()) {
			TransferableContext context = new TransferableContext();
			context.setProject(globalProject.getProject());
			setContext(context);
			checkName(element);
		}
		Component entity = (Component) super.importSingleElement(element);
		try {
			getConfigManager().add(entity.getLocator(), XMLUtil.stringTojdom(entity.getComponentXML()));
		} catch (ConfigurationException | IOException | JDOMException e) {
			throw new ImportException(e);
		}
		return entity;
	}

	protected ConfigManager getConfigManager() throws ConfigurationException {
		return ConfigManager.getInstance();
	}

	public abstract Integer getComponentType();

	public boolean hasFavoriteFeature() {
		return true;
	}

	@Override
	public void initialize(ModuleConfig config) {
		super.initialize(config);
		globalProject.setContextChangeListener(ctx -> {
			setDirty();
			PrimeFaces.current().ajax().update(getName() + "Form");
		});
	}

}
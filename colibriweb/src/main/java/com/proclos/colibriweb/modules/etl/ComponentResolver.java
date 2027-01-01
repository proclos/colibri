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

import com.proclos.etl.core.util.Errors;

import java.io.Serializable;

import org.jboss.logging.Logger;
import org.omnifaces.cdi.Param;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.system.Redirect;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;

import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;

/**
 * Renderer for all kinds of feeds
 * 
 * @author chris
 * 
 */
@Named("componentResolver")
@RequestScoped
public class ComponentResolver implements Serializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = 7355305274717163852L;

	@Param
	private String locator;

	@Inject
	private EntityManager entityManager;

	@Inject
	private Logger log;

	@Inject
	private UserSession userProvider;

	protected int getComponentType(String managerName) {
		switch (ITypes.Managers.valueOf(managerName)) {
		case connections:
			return ComponentTypes.CONNECTION;
		case extracts:
			return ComponentTypes.EXTRACT;
		case transforms:
			return ComponentTypes.TRANSFORM;
		case loads:
			return ComponentTypes.LOAD;
		case jobs:
			return ComponentTypes.JOB;
		default:
			return -1;
		}
	}

	private boolean checkAccess(IAccessControlled object) {
		if (!AccessUtil.hasAccess(userProvider.getCurrentUser(), object, userProvider.getCurrentScope())) {
			throw new UnauthorizedException(Messages.message("authorizationExceptionMessage"));
		}
		return true;
	}

	/**
	 * Resolves the component
	 */
	public void resolveComponent() {
		try {
			Locator l = Locator.parse(locator);
			if (l.isRoot()) {
				TypedQuery<Project> query = entityManager.createQuery("select project from Project project where project.name=:project", Project.class);
				query.setParameter("project", l.getRootName());
				Project project = query.getSingleResult();
				checkAccess(project);
				Redirect.redirect("/ETL/project/edit.xhtml?id=" + project.getId());
			} else {
				int dType = getComponentType(l.getManager());
				Query query = entityManager.createQuery(
						"select component from Component component join component.project project where component.dType=:dType and component.name=:name and project.name=:project");
				query.setParameter("dType", dType);
				query.setParameter("name", l.getName());
				query.setParameter("project", l.getRootName());
				Component component = (Component) query.getSingleResult();
				checkAccess(component.getProject());
				String module = l.getManager().substring(0, l.getManager().length() - 1);
				Redirect.redirect("/ETL/" + module + "/edit.xhtml?id=" + component.getId());
			}
		} catch (Exception e) {
			log.error("Component " + locator + "cannot be found: " + Errors.describe(e), Errors.internal(e));
		}
	}
}

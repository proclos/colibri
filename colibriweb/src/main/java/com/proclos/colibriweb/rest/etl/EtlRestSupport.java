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

package com.proclos.colibriweb.rest.etl;

import com.proclos.colibriweb.rest.ApiSupport;
import java.util.List;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.tags.Tags;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.context.IContext;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response.Status;

/**
 * Per-request helper of the ETL resources: the caller as {@link ColibriUser}, projects and components by name with the
 * access check of the ETL scope ({@link AccessUtil#hasAccess} in the default scope): 404 for one that does not exist,
 * 403 for one the caller may not see. A project is (re-)registered in etlcore's {@link ConfigManager} when it is not
 * there yet, as the old API did. The path policy of {@code /api/etl/*} admits every ETL role but the guest's; each endpoint
 * checks the permission its action needs ({@link #requirePermission}, EtlApiChecksTest).
 */
@RequestScoped
public class EtlRestSupport extends ApiSupport {

    /** The component scopes of a project, as they appear in locators and paths. */
    public enum Scope {
        connections(ComponentTypes.CONNECTION), extracts(ComponentTypes.EXTRACT), transforms(ComponentTypes.TRANSFORM), loads(ComponentTypes.LOAD),
        jobs(ComponentTypes.JOB);

        public final int dType;

        Scope(int dType) {
            this.dType = dType;
        }

        public static Scope of(String name) {
            try {
                return Scope.valueOf(name);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw EtlApiException.badRequest("Unknown scope " + name + ": connections, extracts, transforms, loads or jobs");
            }
        }

        /** Extracts and transforms share their names, as sources. */
        public List<Integer> nameSpace() {
            return com.proclos.colibriweb.rules.NamingRules.nameSpace(dType);
        }
    }

    @Inject
    ScopeProvider scopeProvider;

    /** Tags set through the API, as the UI's tag selection treats them ({@link Tags#register}). Returns the text to store. */
    public String registerTags(String text) {
        try {
            return Tags.register(entityManager, text);
        } catch (IllegalArgumentException e) {
            throw EtlApiException.badRequest(e.getMessage());
        }
    }

    /**
     * Whether the caller holds a permission of the ETL scope, as the ETL UI checks it: {@code view} to read, {@code edit}
     * to stop or restart an execution, {@code manage} to create, change and run, {@code admin} to delete, to import and
     * for the installation-wide settings.
     */
    public boolean hasPermission(String action) {
        return hasPermission(currentUser(), scope(), action);
    }

    /** 403 without the permission, naming the roles that hold it. */
    public void requirePermission(String action) {
        if (!hasPermission(action)) {
            String roles = switch (action) {
            case com.proclos.colibriweb.system.Security.ADMIN -> scope().getAdminRole();
            case com.proclos.colibriweb.system.Security.MANAGE -> scope().getCustomerAdminRole() + " or " + scope().getAdminRole();
            default -> scope().getUserRole() + ", " + scope().getCustomerAdminRole() + " or " + scope().getAdminRole();
            };
            throw EtlApiException.forbidden("This needs the '" + action + "' permission of the ETL scope (role " + roles + "); "
                    + currentUser().getUsername() + " lacks it");
        }
    }

    /** The ETL scope, in which access to projects is checked. */
    public ColibriScope scope() {
        return scopeProvider.getDefaultScope();
    }

    /** The project by its exact name, readable by the caller and registered in the ConfigManager. */
    public Project project(String name) {
        if (name == null || name.isBlank()) {
            throw EtlApiException.badRequest("project is required");
        }
        List<Project> projects = entityManager.createQuery("from Project where name = :name", Project.class).setParameter("name", name).getResultList();
        if (projects.isEmpty()) {
            throw new EtlApiException(jakarta.ws.rs.core.Response.Status.NOT_FOUND, "Project " + name + " not found"
                    + com.proclos.colibriweb.rest.NameSuggestions.didYouMean(name, visibleProjectNames()));
        }
        Project project = projects.get(0);
        if (!AccessUtil.hasAccess(currentUser(), project, scopeProvider.getDefaultScope())) {
            throw EtlApiException.forbidden("Not authorized for project " + name);
        }
        register(project);
        return project;
    }

    /** The project's ETL XML in the ConfigManager, if it is not there yet. */
    public void register(Project project) {
        try {
            ConfigManager.getInstance().getComponent(Locator.parse(project.getName()), IContext.defaultName);
        } catch (ConfigurationException e) {
            try {
                ConfigManager.getInstance().add(Locator.parse(project.getName()), project.getETLXML());
            } catch (ExportException | ConfigurationException e1) {
                throw new EtlApiException(Status.INTERNAL_SERVER_ERROR, "Project " + project.getName() + " cannot be registered: " + e1.getMessage());
            }
        }
    }

    /** A component of the project, or null. */
    public Component findComponent(Project project, Scope scope, String name) {
        List<Component> found = namesakes(project, scope, name);
        if (found.size() > 1) { // names are unique since 2026-12-27; older data may hold two: never just take one
            throw EtlApiException.conflict(project.getName() + "." + scope + " holds " + found.size() + " components named " + name + " (ids "
                    + found.stream().map(c -> String.valueOf(c.getId())).collect(java.util.stream.Collectors.joining(", "))
                    + "): rename or delete one of them with ?id=");
        }
        return found.isEmpty() ? null : found.get(0);
    }

    /** All components of exactly this name, by id; more than one only in data from before the names were checked. */
    public List<Component> namesakes(Project project, Scope scope, String name) {
        return entityManager.createQuery("from Component where project.id = :project and dType = :type and name = :name order by id", Component.class)
                .setParameter("project", project.getId()).setParameter("type", scope.dType).setParameter("name", name).getResultList();
    }

    /** The component of this name, and of this id if one is given; 404 if there is none, 409 if only the id could tell which. */
    public Component component(Project project, Scope scope, String name, Long id) {
        if (id == null) {
            return component(project, scope, name);
        }
        return namesakes(project, scope, name).stream().filter(c -> id.equals(c.getId())).findFirst()
                .orElseThrow(() -> EtlApiException.notFound("Component " + project.getName() + "." + scope + "." + name + " with id", id));
    }

    /** A component of the project; 404 if there is none. */
    public Component component(Project project, Scope scope, String name) {
        Component component = findComponent(project, scope, name);
        if (component == null) {
            List<String> names = entityManager.createQuery("select name from Component where project.id = :project and dType = :type", String.class)
                    .setParameter("project", project.getId()).setParameter("type", scope.dType).getResultList();
            throw new EtlApiException(jakarta.ws.rs.core.Response.Status.NOT_FOUND, "Component " + project.getName() + "." + scope + "." + name
                    + " not found" + com.proclos.colibriweb.rest.NameSuggestions.didYouMean(name, names));
        }
        return component;
    }

    /** The names of the projects the current user may open (for a "did you mean" that names nothing else). */
    /** The names of the projects the caller may read. */
    public List<String> visibleProjectNames() {
        var user = currentUser();
        return entityManager.createQuery("from Project", Project.class).getResultList().stream()
                .filter(p -> p.getName() != null && AccessUtil.hasAccess(user, p, scopeProvider.getDefaultScope())).map(Project::getName).toList();
    }

    public static Locator locator(String project, Scope scope, String name) {
        return new Locator().add(project).add(scope.name()).add(name);
    }
}

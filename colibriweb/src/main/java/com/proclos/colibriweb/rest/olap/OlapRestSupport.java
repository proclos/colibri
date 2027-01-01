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

package com.proclos.colibriweb.rest.olap;

import com.proclos.colibriweb.rest.ApiSupport;
import java.util.List;
import java.util.function.Predicate;

import com.proclos.colibriweb.IAccessControlled;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.RolePermission;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.rules.NamingRules.NameProblem;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.undo.UndoService;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response.Status;

/**
 * Per-request helper shared by the OLAP resources: resolves the calling {@link ColibriUser} from
 * the bearer token and applies the same object-level authorization the JSF OLAP scope uses.
 * <p>
 * Two layers, deliberately: a KJUB role (viewer, viewmanager, viewadmin; not the guest role) is the door of the whole
 * {@code /api/olap/*} path (application.properties; until 2026-12-03 the API's own role {@code olapadmin}), while per-object reads go through {@link AccessUtil#hasAccess} against
 * the {@value #OLAP_SCOPE} scope, and writes additionally need the scope permission the JSF
 * equivalent checks: {@code manage} to create and to update (the editors' save), {@code admin} to delete.
 */
@RequestScoped
public class OlapRestSupport extends ApiSupport {

    /** The OLAP scope's name in WEB-INF/config/modules/02_kjub/modules.xml. */
    public static final String OLAP_SCOPE = "kjub";

    @Inject
    ScopeProvider scopeProvider;

    public ColibriScope scope() {
        ColibriScope scope = scopeProvider.getScopeByName(OLAP_SCOPE);
        if (scope == null) {
            throw new OlapApiException(Status.INTERNAL_SERVER_ERROR, "OLAP scope '" + OLAP_SCOPE + "' is not configured");
        }
        return scope;
    }

    public boolean canRead(IAccessControlled entity) {
        return AccessUtil.hasAccess(currentUser(), entity, scope());
    }

    public <T extends IAccessControlled> List<T> readable(List<T> entities) {
        Predicate<T> readable = this::canRead;
        return entities.stream().filter(readable).toList();
    }

    /** Loads an entity by id and checks read access; 404 when missing, 403 when not accessible. */
    public <T extends BaseEntity & IAccessControlled> T requireReadable(Class<T> type, Long id, String label) {
        T entity = find(type, id, label);
        if (!canRead(entity)) {
            throw OlapApiException.forbidden("Not authorized for " + label + " " + id);
        }
        return entity;
    }

    /**
     * Whether the caller holds a permission ({@link Security#EDIT}, {@link Security#MANAGE},
     * {@link Security#ADMIN}) in the OLAP scope -- the same RolePermission rows
     * {@code Security.hasPermission(action)} evaluates for JSF, plus the scope's admin role.
     */
    public boolean hasPermission(String action) {
        return hasPermission(currentUser(), scope(), action);
    }

    public void requirePermission(String action) {
        if (!hasPermission(action)) {
            throw OlapApiException.forbidden("Missing '" + action + "' permission in scope " + scope().getName());
        }
    }

    /** Create: JSF checks {@code manage} (e.g. OlapProjectEditor.saveView()). */
    public void requireCreate() {
        requirePermission(Security.MANAGE);
    }

    /**
     * Update: {@code manage} + object access, as the JSF editors' save (LayoutEditor.saveChanges, DynamicAccessUI.saveChanges,
     * ManagedDimensionUI.saveChanges: checkRestriction(entity, MANAGE)). {@code edit}, which a plain viewer holds, only applies a
     * change to the open View in the session; until 2026-12-03 it let a viewer store changes through the API that KJUB
     * would not save for them.
     */
    public <T extends BaseEntity & IAccessControlled> T requireEditable(Class<T> type, Long id, String label) {
        requirePermission(Security.MANAGE);
        T entity = requireReadable(type, id, label);
        UndoRecorder.touch(entity, UndoService.KJUB);
        return entity;
    }

    /** Delete: {@code admin} + object access, like ModuleList.delete()'s checkRestriction(instance, ADMIN). */
    public <T extends BaseEntity & IAccessControlled> T requireDeletable(Class<T> type, Long id, String label) {
        requirePermission(Security.ADMIN);
        T entity = requireReadable(type, id, label);
        UndoRecorder.touch(entity, UndoService.KJUB);
        return entity;
    }

    /**
     * (Re-)registers a project's ETL XML in etlcore's ConfigManager, as BaseEditor.addToBackend()
     * does whenever the JSF project editor opens a project. OLAP connections resolve their
     * execution context through it (ContextUtil.createEtlOlapConnection), so a new project -- and
     * a project that just got a new connection -- must be registered before its OLAP database can
     * be reached.
     */
    public void registerProject(Project project) {
        try {
            Locator locator = new Locator().add(project.getName());
            Element projectElement = project.getETLXML();
            ConfigManager.getInstance().removeElement(locator);
            ConfigManager.getInstance().getProjectManager().remove(project.getName());
            ConfigManager.getInstance().add(locator, projectElement);
        } catch (Exception e) {
            throw new OlapApiException(Status.INTERNAL_SERVER_ERROR, "Could not register project " + project.getName() + " with the ETL backend: "
                    + e.getMessage(), e);
        }
    }

    /** A text field of an update: blank clears it (null in the entity); a field left out (null) is not changed. */
    public static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    public static Long idOf(BaseEntity entity) {
        return entity != null ? entity.getId() : null;
    }

    /** NamingRules result -> 400 (malformed) / 409 (taken). The rules are shared with the JSF editors. */
    public static void check(NameProblem problem, String label) {
        if (problem != null) {
            String message = label + " name: " + problem.message();
            throw problem.kind() == NamingRules.Kind.DUPLICATE ? OlapApiException.conflict(message) : OlapApiException.badRequest(message);
        }
    }
}

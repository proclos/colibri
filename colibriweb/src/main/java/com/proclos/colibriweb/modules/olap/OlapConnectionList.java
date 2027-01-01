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

package com.proclos.colibriweb.modules.olap;

import com.proclos.etl.core.util.Errors;

import java.util.List;

import org.primefaces.event.ReorderEvent;

import com.proclos.colibriweb.entity.DisplayDescriptor;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.ColibriAnnotationInfo;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.Tuple;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.criteria.Predicate;
import jakarta.transaction.Transactional;

@Dependent
public class OlapConnectionList extends OlapComponentList<Connection> {

    @Inject
    SyncUtil syncUtil;

    @Override
    public Class<Connection> getEntityClass() {
        return Connection.class;
    }

    @Override
    protected void initializeResults(List<Connection> results, int initLevel) {
        super.initializeResults(results, initLevel);
        for (Connection r : results) {
            Tuple<Boolean, Boolean> permissions = checkConnectionAccess(r);
            r.setAllowEdit(permissions.getFirst());
            r.setAllowDelete(permissions.getSecond());
        }
    }

    private boolean hasDependencies(Connection c) {
        try {
            IProject project = (IProject) ConfigManager.getInstance().getProject(c.getProject().getName());
            List<String> deps = project.getDirectDependents(new Locator().add(c.getProject().getName()).add(ITypes.Connections).add(c.getName()).toString(),
                    false);
            deps.remove(c.getProject().getName());
            return !deps.isEmpty();
        } catch (Exception e1) {
            log.error("Use of connection " + c.getName() + " not determined, taken as used: " + Errors.describe(e1), Errors.internal(e1));
            return true;
        }
    }

    private boolean isUsedByViews(Connection c) {
        if (c != null) {
            Query query = getEntityManager().createQuery("select v.id from View v where v.connection.id = :connId");
            query.setParameter("connId", c.getId());
            if (!query.setMaxResults(1).getResultList().isEmpty()) {
                return true;
            }
            return !getEntityManager().createQuery("select d.id from Dashboard d where d.connection.id = :connId").setParameter("connId", c.getId())
                    .setMaxResults(1).getResultList().isEmpty();
        }
        return false;
    }

    public Tuple<Boolean, Boolean> checkConnectionAccess(Connection c) {
        boolean hasDeps = hasDependencies(c);
        boolean allowDelete = !hasDeps && !isUsedByViews(c) && getCurrentUser().hasRole(getConfig().getScope().getAdminRole());
        boolean allowEdit = !hasDeps && getCurrentUser().hasRole(getConfig().getScope().getAdminRole());
        return new Tuple<>(allowEdit, allowDelete);
    }

    @Override
    public boolean allowDeactivate(Connection instance) {
        return checkConnectionAccess(instance).getFirst();
    }

    @Override
    public boolean allowDelete(Connection instance) {
        return checkConnectionAccess(instance).getSecond();
    }

    @Override
    protected void initDisplayDescriptors() {
        getDisplayDescriptors().clear(); // we want only to display name here
        ColibriAnnotationInfo<UIDisplay> info = uiDisplayManager.getAnnotations(getEntityClass()).get("name");
        if (info != null) {
            DisplayDescriptor d = new DisplayDescriptor(info, getName());
            d.setWidth("75%");
            getDisplayDescriptors().add(d);
        }
        setSortValue("sortOrder"); // sort by order
    }

    @Override
    protected void applyCustomFilters(CriteriaWrapper<Connection, ?> criteriaWrapper) {
        Predicate p = criteriaWrapper.getRoot().get("type").in(Connection.olapTypes());
        criteriaWrapper.addPredicate(p);
        // filter out connections with variables in database. They are considered ETL internal
        Predicate xmlCondition = criteriaWrapper.b().isFalse(criteriaWrapper.b().function("xmlexists", Boolean.class,
                criteriaWrapper.b().literal("//database[contains(text(), '${')]"), criteriaWrapper.getRoot().get("xml")));
        criteriaWrapper.addPredicate(xmlCondition);
        super.applyCustomFilters(criteriaWrapper);
    }

    @Override
    protected void preRemove(Connection instance, EntityManager enityManager) {
        syncUtil.preRemoveComponent(instance);
    }

    /** Told the connections the new order was saved for (managed, with their new sort order and version). */
    private java.util.function.Consumer<List<Connection>> reorderCallback;

    public void setReorderCallback(java.util.function.Consumer<List<Connection>> reorderCallback) {
        this.reorderCallback = reorderCallback;
    }

    /**
     * Saves the new order at once, in its own transaction: each moved connection gets a new version. Whoever holds a detached
     * copy of one (the project editor) must take its sort order and version over ({@link #setReorderCallback}), or its next save
     * fails with "Row was already updated or deleted by another transaction" (stage, 2026-11-17).
     */
    @Override
    @Transactional
    public void onRowReorder(ReorderEvent event) {
        List<Connection> connections = getResults(0);
        Connection c = connections.remove(event.getFromIndex());
        connections.add(event.getToIndex(), c);
        List<Connection> managed = new java.util.ArrayList<>(connections.size());
        for (int i = 0; i < connections.size(); i++) {
            Connection conn = entityManager.find(Connection.class, connections.get(i).getId());
            UndoRecorder.touch(conn);
            conn.setSortOrder(i);
            managed.add(conn);
        }
        entityManager.flush(); // the versions are raised here
        if (reorderCallback != null) {
            reorderCallback.accept(managed);
        }
    }

}

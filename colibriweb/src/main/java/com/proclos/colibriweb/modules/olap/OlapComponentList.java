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

import java.util.Objects;

import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.ModuleList;
import com.proclos.etl.core.persistence.IPersistable;

import jakarta.persistence.criteria.Predicate;

public abstract class OlapComponentList<T extends ITransferableEntity> extends ModuleList<T> {

    @Override
    public boolean isImportable() {
        return globalProject.getProject() != null && !globalProject.getProject().isNew() && globalProject.getConnection() != null
                && !globalProject.getConnection().isNew() && security.hasManagePermission();
    }

    @Override
    public TransferableContext getContext() {
        TransferableContext context = super.getContext();
        if (context == null && isImportable()) { // no context set. fallback to globalProject settings
            context = new TransferableContext();
            context.setProject(globalProject.getProject());
            context.setConnection(globalProject.getConnection());
        }
        return context;
    }

    protected boolean hasContext() {
        TransferableContext context = super.getContext();
        return context != null;
    }

    @Override
    protected void applyCustomFilters(CriteriaWrapper<T, ?> criteriaWrapper) {
        TransferableContext context = getContext();
        if (context != null) {
            if (context.getDimension() != null) {
                Predicate p3 = criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("dimension").get("id"), context.getDimension().getId());
                criteriaWrapper.addPredicate(p3);
            } else if (context.getConnection() != null) {
                Predicate p2 = criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("connection").get("id"), context.getConnection().getId());
                criteriaWrapper.addPredicate(p2);
            } else {
                if (context.getProject() != null) {
                    Predicate p1 = criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("project").get("id"), context.getProject().getId());
                    criteriaWrapper.addPredicate(p1);
                }
            }
        }
        super.applyCustomFilters(criteriaWrapper);
    }

    protected boolean matchesContext(IPersistable o1, IPersistable o2) {
        if (o2 == null) {
            return true;
        }
        return Objects.equals(o1.getId(), o2.getId());
    }

}

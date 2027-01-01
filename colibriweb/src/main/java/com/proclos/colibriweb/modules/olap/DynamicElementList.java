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

import org.jdom2.Element;

import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.olap.DynamicElementReferences;

import jakarta.enterprise.context.Dependent;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;

@Dependent
public class DynamicElementList extends OlapComponentList<DynamicElement> {

    private View view;

    public void setView(View view) {
        this.view = view;
    }

    @Override
    public Class<DynamicElement> getEntityClass() {
        return DynamicElement.class;
    }

    @Override
    protected void preRemove(DynamicElement instance, EntityManager enityManager) {
        // deletion goes ahead (no confirm step here), but say what just lost this element
        DynamicElementReferences references = DynamicElementReferences.find(enityManager, instance);
        FacesContext context = FacesContext.getCurrentInstance();
        if (!references.isEmpty() && context != null) {
            String message = "Dynamic element '" + instance.getName() + "' was still used by " + references.describe()
                    + ". These no longer show it.";
            context.addMessage(null, new FacesMessage(FacesMessage.SEVERITY_WARN, message, message));
        }
    }

    @Override
    protected void applyCustomFilters(CriteriaWrapper<DynamicElement, ?> criteriaWrapper) {
        if (view != null) {
            Predicate p = criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("view").get("id"), view.getId());
            criteriaWrapper.addPredicate(p);
        } else {
            Predicate p = criteriaWrapper.b().isNull(criteriaWrapper.getRoot().get("view"));
            criteriaWrapper.addPredicate(p);
        }
        super.applyCustomFilters(criteriaWrapper);
    }

    /** Only an element of this list: one of the same name in another View, or a global one, is not taken from there. */
    @Override
    protected boolean updatedByImport(DynamicElement stored) {
        Long of = stored.getView() == null ? null : stored.getView().getId();
        return Objects.equals(of, view == null ? null : view.getId());
    }

    protected ITransferableEntity importSingleElement(Element element) throws ImportException {
        return importSingleElement(element, (entity) -> {
            if (view != null) {
                ((DynamicElement) entity).setView(view);
            }
        });
    }

}
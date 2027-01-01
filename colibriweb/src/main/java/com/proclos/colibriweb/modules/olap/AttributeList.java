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

import com.proclos.colibriweb.entity.olap.ManagedAttribute;

import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityManager;

@Dependent
public class AttributeList extends OlapComponentList<ManagedAttribute> {

    @Override
    public Class<ManagedAttribute> getEntityClass() {
        return ManagedAttribute.class;
    }

    @Override
    protected void preRemove(ManagedAttribute instance, EntityManager enityManager) {
        // nothing to to
    }

}

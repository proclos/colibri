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

import com.proclos.colibriweb.entity.olap.DimensionAccess;

import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityManager;

@Dependent
public class DynamicAccessList extends OlapComponentList<DimensionAccess> {

    @Override
    public Class<DimensionAccess> getEntityClass() {
        return DimensionAccess.class;
    }

    @Override
    protected void preRemove(DimensionAccess instance, EntityManager enityManager) {
        // nothing to do
    }

}

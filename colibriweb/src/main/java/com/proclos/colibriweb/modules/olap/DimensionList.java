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

import java.util.Arrays;

import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.service.SyncUtil;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

@Dependent
public class DimensionList extends OlapComponentList<ManagedDimension> {

    @Inject
    SyncUtil syncUtil;

    @Override
    public Class<ManagedDimension> getEntityClass() {
        return ManagedDimension.class;
    }

    @Override
    protected void preRemove(ManagedDimension instance, EntityManager enityManager) {
        syncUtil.preRemoveDimensions(Arrays.asList(instance.getId()));
    }

}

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

package com.proclos.colibriweb.extension;

import java.util.List;

import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;

/** {@link PortalGroups} where the scope {@code portal} is absent: no group is a portal group. */
@DefaultBean
@ApplicationScoped
public class NoPortalGroups implements PortalGroups {

	@Override
	public List<ColibriGroup> availableGroups(ColibriUser user, boolean allGroups) {
		return List.of();
	}

	@Override
	public List<ColibriGroup> availableGroups(ColibriUser user) {
		return List.of();
	}

	@Override
	public List<Dashboard> dashboards(ColibriGroup group) {
		return List.of();
	}
}

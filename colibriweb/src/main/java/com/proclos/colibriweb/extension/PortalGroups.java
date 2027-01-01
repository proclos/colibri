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

/**
 * The portal's groups and their dashboards, as the OLAP API's {@code portalRole} checks them. Provided by the scope
 * {@code portal}; without it, {@link NoPortalGroups} answers: no portal groups, so a {@code portalRole} is refused.
 */
public interface PortalGroups {

	/** Groups the user may act as in the portal (all portal groups with {@code allGroups}), sorted by name. */
	List<ColibriGroup> availableGroups(ColibriUser user, boolean allGroups);

	/** As above, all groups where the user holds the portal's manage permission. */
	List<ColibriGroup> availableGroups(ColibriUser user);

	/** The dashboards the group sees on any portal page. */
	List<Dashboard> dashboards(ColibriGroup group);
}

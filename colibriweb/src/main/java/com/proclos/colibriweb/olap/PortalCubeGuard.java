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
package com.proclos.colibriweb.olap;

import java.util.EnumSet;
import java.util.Set;

import com.proclos.colibriweb.entity.olap.StakeholderType;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.DimensionMetadataUtil.DimensionTypes;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;

/**
 * Refuses a cube read that a restricted portal group would get without a restriction that holds: a restricted
 * group must never see figures of members outside it. {@code ManagedDimension.getDynamicDimension} restricts dimension by
 * dimension; only some dimension types cut the cells down to the group's companies by themselves:
 * <ul>
 * <li>an organiser group (VA) needs a {@code customer} or {@code tenant} dimension in the cube,</li>
 * <li>an advance-booking group (VVK) needs a {@code sales} dimension.</li>
 * </ul>
 * A {@code customerdep} or {@code billing} dimension alone is not enough: it hides the other companies' elements but
 * keeps the totals above them, which are those of all companies. A restricted group of any other type has no rule at
 * all and reads nothing.
 */
public final class PortalCubeGuard {

	private static final Set<DimensionTypes> VA_TYPES = EnumSet.of(DimensionTypes.CUSTOMER, DimensionTypes.TENANT);
	private static final Set<DimensionTypes> VVK_TYPES = EnumSet.of(DimensionTypes.SALES);

	private PortalCubeGuard() {
	}

	/** The dimension types that restrict a role of this type by themselves; null for a type without rules. */
	public static Set<DimensionTypes> restrictingTypes(StakeholderType type) {
		if (StakeholderType.VA.equals(type)) {
			return VA_TYPES;
		}
		if (StakeholderType.VVK.equals(type)) {
			return VVK_TYPES;
		}
		return null;
	}

	/** Why the role's type can't be used for a restricted portal group, or null (F1). */
	public static String typeRefusal(IPortalRole role) {
		if (role == null || !role.isRestricted() || restrictingTypes(role.getType()) != null) {
			return null;
		}
		return "Portal group " + role.getName() + " has the type " + role.getType() + ", for which no data restriction exists: no data is shown";
	}

	/** Why {@code cube} must not be read as the portal group {@code role}, or null when the read is fine (also for no role). */
	public static String refusal(ICube cube, IPortalRole role) {
		if (role == null || !role.isRestricted() || cube == null) {
			return null;
		}
		String type = typeRefusal(role);
		if (type != null) {
			return type;
		}
		Set<DimensionTypes> needed = restrictingTypes(role.getType());
		for (IDimension d : cube.getDimensions()) {
			try {
				if (d != null && needed.contains(new DimensionMetadataUtil(cube.getDatabase(), d.getName()).getDimensionType())) {
					return null;
				}
			} catch (Exception e) {
				// no readable type: this dimension doesn't count
			}
		}
		return "Cube " + cube.getName() + " has no dimension that restricts its data to the companies of portal group " + role.getName()
				+ " (dimension type " + String.join(" or ", needed.stream().map(t -> t.name().toLowerCase()).toList()) + "): no data is shown";
	}
}

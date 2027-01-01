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

package com.proclos.colibriweb.rest.etl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.proclos.colibriweb.rest.etl.CubeReconciliation.Group;

/** The answer of {@code reconcile_cube} (the ETL MCP server): a {@link CubeReconciliation} as a table for the model. */
public final class CubeReconcile {

	private CubeReconcile() {
	}

	/** Source and cube per group: the differences first, then the groups that agree, then the groups only in the cube. */
	public static String table(CubeReconciliation.Comparison result, List<String> groupDims) {
		List<Group> differ = result.differing();
		List<Group> agree = result.agreeing();
		List<Group> onlyCube = result.onlyInCube();
		int lines = differ.size() + agree.size();
		StringBuilder out = new StringBuilder();
		out.append(differ.isEmpty() ? "**Source and cube agree** in all " + lines + " groups"
				: "**" + differ.size() + " of " + lines + " groups differ**").append(": source total ").append(plain(result.sourceTotal())).append(", cube ")
				.append(plain(result.cubeTotal())).append(" in the same groups.\n\n");
		String head = (groupDims.isEmpty() ? "total" : String.join(" | ", groupDims)) + " | source | cube | cube − source\n";
		int shown = 0;
		if (!differ.isEmpty() || !agree.isEmpty()) {
			out.append(head);
			for (Group l : differ) {
				if (shown++ == 50) {
					break;
				}
				out.append(row(l.key(), l.source(), l.cube(), l.difference())).append('\n');
			}
			for (Group l : agree) {
				if (shown++ >= 50) {
					out.append("… ").append(agree.size() + differ.size() - 50).append(" more groups agree\n");
					break;
				}
				out.append(row(l.key(), l.source(), l.cube(), l.difference())).append('\n');
			}
		}
		if (!onlyCube.isEmpty()) {
			out.append("\nOnly in the cube (other loads, older data): ").append(onlyCube.size()).append(" groups, total ").append(plain(result.onlyInCubeTotal())).append(": ")
					.append(String.join("; ", onlyCube.stream().limit(10).map(l -> String.join(" / ", l.key()) + " " + plain(l.cube())).toList()))
					.append(onlyCube.size() > 10 ? "; …" : "").append('\n');
		}
		return out.toString();
	}

	private static String row(List<String> key, BigDecimal source, BigDecimal cube, BigDecimal diff) {
		return (key.isEmpty() ? "total" : String.join(" | ", key.stream().map(k -> k.isEmpty() ? "(empty)" : k).toList())) + " | "
				+ (source == null ? "" : plain(source)) + " | " + (cube == null ? "—" : plain(cube)) + " | " + plain(diff);
	}

	private static String plain(BigDecimal n) {
		return n.setScale(Math.min(Math.max(n.stripTrailingZeros().scale(), 0), 4), RoundingMode.HALF_UP).toPlainString();
	}
}

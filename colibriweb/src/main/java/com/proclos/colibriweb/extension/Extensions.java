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

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InstanceHandle;

/**
 * Where code that is not a bean (entities) finds the extension points of this package: the bean that a scope provides,
 * else the core default. Without a container (plain unit tests) the core default. The implementations must be
 * {@code @Unremovable}: ArC removes beans nothing injects, and a lookup here doesn't count as one.
 */
public final class Extensions {

	private Extensions() {
	}

	public static GroupMembers groupMembers() {
		return find(GroupMembers.class, NoGroupMembers::new);
	}

	public static PageTheme pageTheme() {
		return find(PageTheme.class, NoPageTheme::new);
	}

	public static PortalSync portalSync() {
		return find(PortalSync.class, NoPortalSync::new);
	}

	private static <T> T find(Class<T> type, java.util.function.Supplier<? extends T> fallback) {
		ArcContainer container = Arc.container();
		if (container == null) {
			return fallback.get();
		}
		InstanceHandle<T> handle = container.instance(type);
		if (!handle.isAvailable()) {
			// every implementation is @Unremovable: a missing one would silently answer "no members" (found 2026-11-26)
			throw new IllegalStateException("No bean for " + type.getName());
		}
		return handle.get();
	}
}

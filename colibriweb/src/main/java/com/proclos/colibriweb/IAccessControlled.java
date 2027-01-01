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

package com.proclos.colibriweb;

import java.util.Set;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ColibriScope;

public interface IAccessControlled {

	public ColibriUser getCreator();

	/** The users who may access it: the members of its viewer groups and its creators, as stored (lists, the UI). */
	public Set<ColibriUser> getAllowedUsers();

	/**
	 * Whether the user is one of {@link #getAllowedUsers()}, judged by the user's own groups ({@link
	 * ColibriUser#isInAnyGroup}) instead of the groups' stored members: a web login's groups are synced and stored, an API
	 * or MCP call's come from its token and are not (plan ai-mcp-integration §5). Implementations that build their
	 * allowed users from groups override it; the default asks the stored set.
	 */
	public default boolean isAllowed(ColibriUser user) {
		return getAllowedUsers().contains(user);
	}

	public default boolean hasAccess(ColibriScope scope, ColibriUser user) {
		return isAllowed(user);
	}

}

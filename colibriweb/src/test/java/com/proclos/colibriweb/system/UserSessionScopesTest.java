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
package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Field;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;

/**
 * The requests of a session run in parallel, also during its login. A scope list that was empty or came from a user not yet
 * synced must not stay for the session: its user would count as having no access.
 */
class UserSessionScopesTest {

    private static final ColibriScope ETL = new ColibriScope();

    static {
        ETL.setId(1);
    }

    private static void set(UserSession session, String field, Object value) throws ReflectiveOperationException {
        Field f = UserSession.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(session, value);
    }

    private static UserSession session() throws ReflectiveOperationException {
        UserSession session = new UserSession();
        set(session, "scopeProvider", new ScopeProvider() {
            @Override
            public ColibriScope getScopeByName(String name) {
                return "etl".equals(name) ? UserSessionScopesTest.ETL : null; // qualified: ScopeProvider.ETL (an id) would shadow it here
            }
        });
        return session;
    }

    private static ColibriUser user(boolean withRole) {
        ColibriUser user = new ColibriUser();
        if (withRole) {
            ColibriRole role = new ColibriRole();
            role.setScope("etl");
            user.getRoles().add(role);
        }
        return user;
    }

    @Test
    void anAttemptDuringALoginLeavesNothingBehind() throws Exception {
        UserSession session = session();
        set(session, "currentUserInitializing", true);

        assertThrows(RuntimeException.class, session::getAvailableScopes); // "Transaction in progress"

        set(session, "currentUserInitializing", false);
        set(session, "currentUser", user(true));
        assertEquals(List.of(ETL), session.getAvailableScopes());
    }

    @Test
    void aUserStillBeingSyncedIsNotKept() throws Exception {
        UserSession session = session();
        set(session, "currentUserInitializing", true);
        set(session, "currentUser", user(false));

        assertEquals(List.of(), session.getAvailableScopes());

        set(session, "currentUserInitializing", false);
        set(session, "currentUser", user(true));
        assertEquals(List.of(ETL), session.getAvailableScopes());
    }

    @Test
    void theFinishedListIsKept() throws Exception {
        UserSession session = session();
        set(session, "currentUser", user(true));
        List<ColibriScope> first = session.getAvailableScopes();

        set(session, "currentUser", user(false));

        assertEquals(first, session.getAvailableScopes());
    }
}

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

package com.proclos.colibriweb.olap.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.plan.PlanService.PlanRefusedException;
import com.proclos.colibriweb.olap.plan.PlanService.Session;
import com.proclos.joc.CubeLock;
import com.proclos.joc.ICube;

class PlanSessionsTest {

	private final List<Integer> locks = new ArrayList<>(List.of(7));
	private boolean refuses;
	private boolean unreachable;

	private final ICube cube = (ICube) Proxy.newProxyInstance(ICube.class.getClassLoader(), new Class<?>[] { ICube.class }, (proxy, method, args) -> switch (method.getName()) {
		case "commitLock" -> {
			if (refuses || !locks.contains(args[0])) {
				throw new IllegalStateException("not now");
			}
			locks.remove(args[0]);
			yield null;
		}
		case "getLocks" -> locks.stream().map(id -> new CubeLock(id, false, null, 1)).toList();
		default -> null;
	});

	private final PlanService service = new PlanService() {
		@Override
		ICube findCube(Session s) {
			if (unreachable) {
				throw new IllegalStateException("no connection");
			}
			return cube;
		}
	};

	private Session open(Instant lastWrite) {
		Session s = new Session("me", "bob", "db", "Sales", "Plan", 7, lastWrite, lastWrite, 1);
		service.sessions.put(PlanService.key("db", "Sales", "Plan"), s);
		return s;
	}

	private Session session() {
		return service.session("me", "db", "Sales", "Plan");
	}

	@AfterEach
	void stop() {
		service.stop();
	}

	/** The lock of a forgotten session counts as orphaned: the next write rolled its changes back. */
	@Test
	void aFailedSaveKeepsTheSession() {
		open(Instant.now());
		refuses = true;
		assertThrows(PlanRefusedException.class, () -> service.commit("me", "db", "Sales", "Plan"));
		assertNotNull(session());
		refuses = false;
		unreachable = true;
		assertThrows(PlanRefusedException.class, () -> service.commit("me", "db", "Sales", "Plan"));
		assertNotNull(session());
		unreachable = false;
		service.commit("me", "db", "Sales", "Plan");
		assertNull(session());
	}

	@Test
	void aSessionWhoseLockIsGoneEndsWithAMessage() {
		open(Instant.now());
		locks.clear();
		assertThrows(PlanRefusedException.class, () -> service.commit("me", "db", "Sales", "Plan"));
		assertNull(session());
	}

	@Test
	void anIdleSessionIsTriedAgainUntilItIsSaved() {
		open(Instant.now().minus(PlanService.IDLE).minusSeconds(1));
		refuses = true;
		service.closeIdle();
		assertNotNull(session());
		refuses = false;
		service.closeIdle();
		assertNull(session());
	}

	@Test
	void aWriteThatEndsAfterTheSaveDoesNotBringTheSessionBack() {
		Session s = open(Instant.now());
		service.written(s);
		assertEquals(2, session().writes());
		service.commit("me", "db", "Sales", "Plan");
		service.written(s);
		assertNull(session());
	}
}

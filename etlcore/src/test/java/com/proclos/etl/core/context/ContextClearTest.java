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

package com.proclos.etl.core.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.source.ISource;

/** Whatever goes wrong while a context is cleaned up: its connections are closed and it is no longer registered. */
class ContextClearTest {

	private final List<String> done = new ArrayList<>();

	/** A component that notes what is called, and throws where told to. */
	@SuppressWarnings("unchecked")
	private <T> T component(Class<T> type, String name, String failing) {
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, args) -> {
			switch (m.getName()) {
			case "getName":
				return name;
			case "hashCode":
				return System.identityHashCode(p);
			case "equals":
				return p == args[0];
			case "toString":
				return name;
			case "invalidate", "close":
				if (m.getName().equals(failing)) {
					throw new IllegalStateException(name + " is broken");
				}
				done.add(m.getName() + " " + name);
				return null;
			default:
				return m.getReturnType() == boolean.class ? false : m.getReturnType() == int.class ? 0 : null;
			}
		});
	}

	private static IManager manager(String type, IComponent... components) {
		return (IManager) Proxy.newProxyInstance(IManager.class.getClassLoader(), new Class<?>[] { IManager.class }, (p, m, args) -> switch (m.getName()) {
		case "getName" -> type;
		case "getAll" -> components;
		default -> m.getReturnType() == boolean.class ? false : m.getReturnType() == int.class ? 0 : null;
		});
	}

	private static Context context(String name, IComponent[] sources, IComponent... connections) throws Exception {
		Context context = new Context();
		context.setName(name);
		context.setBaseContextName("none");
		context.addManager(new ContextManager(), IManager.LookupModes.Name);
		context.addManager(manager(ITypes.Sources, sources), IManager.LookupModes.Name);
		context.addManager(manager(ITypes.Connections, connections), IManager.LookupModes.Name);
		ContextManager.getInstance().add(context);
		return context;
	}

	@Test
	void anErrorInOnePartLeavesNoneOfTheOthersOut() throws Exception {
		Context context = context("clear-1", new IComponent[] { component(ISource.class, "s1", "invalidate"), component(ISource.class, "s2", null) },
				component(IConnection.class, "c1", "close"), component(IConnection.class, "c2", null));
		context.clear();
		assertEquals(List.of("invalidate s2", "close c2"), done);
		assertNull(ContextManager.getInstance().get("clear-1"));
		assertEquals(0, context.getManagers().length);
		context.clear(); // a second time does nothing
		assertEquals(2, done.size());
	}

	@Test
	void aChildThatFailsLeavesItsParentToBeCleaned() throws Exception {
		Context parent = context("clear-2", new IComponent[0], component(IConnection.class, "c", null));
		parent.addChildContext((IContext) Proxy.newProxyInstance(IContext.class.getClassLoader(), new Class<?>[] { IContext.class }, (p, m, args) -> switch (m.getName()) {
		case "getName" -> "child";
		case "clear" -> throw new IllegalStateException("child is broken");
		case "getManagers" -> new IManager[0];
		default -> m.getReturnType() == boolean.class ? false : m.getReturnType() == int.class ? 0 : null;
		}));
		parent.clear();
		assertEquals(List.of("close c"), done);
		assertNull(ContextManager.getInstance().get("clear-2"));
	}
}

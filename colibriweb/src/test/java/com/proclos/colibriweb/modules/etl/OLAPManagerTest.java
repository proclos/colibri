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

package com.proclos.colibriweb.modules.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.modules.etl.OLAPManager.DataPayload;
import com.proclos.joc.JocCapability;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;

/**
 * Opening the OLAP explorer must not load databases: listing them is registry-only, and a database is only loaded when its node is
 * expanded. The fakes count every call that would load one, and throw on anything unexpected.
 */
class OLAPManagerTest {

	/** Per database name: how often its structure was loaded (getDatabaseByName = init, getDimensions/getCubes = load). */
	private final Map<String, Integer> initCalls = new HashMap<>();
	private final Map<String, Integer> structureCalls = new HashMap<>();
	private final Map<String, Boolean> loaded = new HashMap<>();
	private final Map<String, Integer> unloadCalls = new HashMap<>();
	private final Map<String, Boolean> readOnly = new HashMap<>();
	private boolean readOnlySupported = true;
	/** Whether the database offers JocCapability.READ_ONLY_DATABASES (the Palo connector doesn't). */
	private boolean readOnlyOffered = true;
	private int failInitsRemaining = 0;
	private boolean filterRequest = false;
	private final List<String> infos = new ArrayList<>();
	private final List<String> errors = new ArrayList<>();

	@SuppressWarnings("unchecked")
	private <T> T fake(Class<T> type, InvocationHandler handler) {
		return (T) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { type }, handler);
	}

	private IDimension dimension(String name, DimensionType type) {
		return fake(IDimension.class, (proxy, m, args) -> switch (m.getName()) {
			case "getName" -> name;
			case "getType" -> type;
			case "hashCode" -> name.hashCode();
			case "equals" -> proxy == args[0];
			case "toString" -> name;
			default -> throw new UnsupportedOperationException("IDimension." + m.getName());
		});
	}

	private ICube cube(String name, CubeType type) {
		return fake(ICube.class, (proxy, m, args) -> switch (m.getName()) {
			case "getName" -> name;
			case "getType" -> type;
			case "hashCode" -> name.hashCode();
			case "equals" -> proxy == args[0];
			case "toString" -> name;
			default -> throw new UnsupportedOperationException("ICube." + m.getName());
		});
	}

	private IDatabase database(String name, DatabaseType type) {
		return fake(IDatabase.class, (proxy, m, args) -> switch (m.getName()) {
			case "getName" -> name;
			case "getType" -> type;
			case "isLoaded" -> loaded.getOrDefault(name, false);
			case "isReadOnly" -> readOnly.getOrDefault(name, false);
			case "supports" -> args[0] == JocCapability.READ_ONLY_DATABASES && readOnlyOffered;
			case "setReadOnly" -> {
				if (readOnlySupported) {
					readOnly.put(name, (Boolean) args[0]);
				} // else: a driver that offers the switch but ignores it
				yield null;
			}
			case "unload" -> {
				unloadCalls.merge(name, 1, Integer::sum);
				loaded.put(name, false);
				yield null;
			}
			case "getDimensions" -> {
				structureCalls.merge(name, 1, Integer::sum);
				loaded.put(name, true);
				yield new IDimension[] { dimension("Region", DimensionType.DIMENSION_NORMAL), dimension("#_DIMENSION_", DimensionType.DIMENSION_SYSTEM),
						dimension("#_Region_", DimensionType.DIMENSION_ATTRIBUTE) };
			}
			case "getCubes" -> {
				structureCalls.merge(name, 1, Integer::sum);
				loaded.put(name, true);
				yield new ICube[] { cube("Sales", CubeType.CUBE_NORMAL), cube("#_Region_", CubeType.CUBE_ATTRIBUTE) };
			}
			case "hashCode" -> name.hashCode();
			case "equals" -> proxy == args[0];
			case "toString" -> name;
			default -> throw new UnsupportedOperationException("IDatabase." + m.getName());
		});
	}

	private OLAPManager manager;
	private Map<String, IDatabase> byName;

	@BeforeEach
	void setUp() throws Exception {
		byName = new HashMap<>();
		byName.put("A", database("A", DatabaseType.DATABASE_NORMAL));
		byName.put("B", database("B", DatabaseType.DATABASE_NORMAL));
		byName.put("System", database("System", DatabaseType.DATABASE_SYSTEM));
		IConnection connection = fake(IConnection.class, (proxy, m, args) -> switch (m.getName()) {
			case "open" -> "session";
			case "getDatabases" -> new IDatabase[] { byName.get("A"), byName.get("B"), byName.get("System") };
			case "getDatabaseByName" -> {
				String name = (String) args[0];
				initCalls.merge(name, 1, Integer::sum);
				if (failInitsRemaining > 0) {
					failInitsRemaining--;
					throw new IllegalStateException("load failed");
				}
				yield byName.get(name);
			}
			default -> throw new UnsupportedOperationException("IConnection." + m.getName());
		});
		manager = new OLAPManager(connection) {
			@Override
			protected boolean isFilterRequest() {
				return filterRequest;
			}

			@Override
			public void info(String message) {
				infos.add(message); // the real one needs a FacesContext
			}

			@Override
			public void error(String message) {
				errors.add(message);
			}
		};
	}

	private TreeNode<DataPayload> databaseNode(String name) {
		return manager.getTree().getChildren().stream().filter(n -> name.equals(n.getData().getName())).findFirst().orElseThrow();
	}

	@Test
	void building_the_tree_lists_databases_without_loading_any() throws Exception {
		List<String> names = manager.getTree().getChildren().stream().map(n -> n.getData().getName()).toList();
		assertEquals(List.of("A", "B"), names, "system databases stay hidden by default");
		assertTrue(initCalls.isEmpty(), "no database may be initialized: " + initCalls);
		assertTrue(structureCalls.isEmpty(), "no database structure may be read: " + structureCalls);
		for (TreeNode<DataPayload> n : manager.getTree().getChildren()) {
			assertFalse(n.isLeaf(), "a database node must show an expander before it is loaded");
			assertEquals("database", n.getType());
		}
	}

	/**
	 * PrimeFaces renders an expanded node's children by looping over getChildCount() -- so it has to load, or expanding shows nothing
	 * (that was the bug: it reported 0 for an unloaded node).
	 */
	@Test
	void the_child_count_used_when_rendering_an_expanded_node_loads_it() throws Exception {
		TreeNode<DataPayload> a = databaseNode("A");
		assertTrue(initCalls.isEmpty(), "not loaded before it is asked");
		assertEquals(2, a.getChildCount(), "Dimensions and Cubes folders");
		assertEquals(1, initCalls.get("A"));
		assertEquals("Dimensions", a.getChildren().get(0).getData().getName());
		assertFalse(initCalls.containsKey("B"));
	}

	/**
	 * The regression that made every database load on page access: before each render PrimeFaces runs UITree.buildRowKeys over the
	 * WHOLE model, expanded or not. It only skips nodes that implement LazyTreeNode and report not loaded.
	 */
	@Test
	void primefaces_row_key_walk_over_the_whole_tree_does_not_load_databases() throws Exception {
		org.primefaces.component.tree.Tree tree = new org.primefaces.component.tree.Tree();
		tree.buildRowKeys(manager.getTree());
		assertTrue(initCalls.isEmpty(), "rendering the tree must not load any database: " + initCalls);
		assertEquals("0", databaseNode("A").getRowKey());
		assertEquals("1", databaseNode("B").getRowKey());

		// once expanded (loaded), the same walk numbers the children too
		databaseNode("B").getChildren();
		tree.buildRowKeys(manager.getTree());
		assertEquals("1_0", databaseNode("B").getChildren().get(0).getRowKey());
		assertEquals("1_1", databaseNode("B").getChildren().get(1).getRowKey());
		assertFalse(initCalls.containsKey("A"));
	}

	/** The tree's filter box makes PrimeFaces walk every node: that must search what is loaded, not load 100+ databases. */
	@Test
	void a_filter_request_walks_the_tree_without_loading_anything_and_still_sees_loaded_databases() throws Exception {
		databaseNode("B").getChildren(); // B is loaded, A is not
		initCalls.clear();
		filterRequest = true;
		int visited = 0;
		for (TreeNode<DataPayload> db : manager.getTree().getChildren()) {
			for (TreeNode<DataPayload> folder : db.getChildren()) { // what the filter walk does
				visited += folder.getChildCount();
			}
			visited += db.getChildCount();
		}
		assertTrue(initCalls.isEmpty(), "filtering must not load databases: " + initCalls);
		assertEquals(2 + 1 + 1, visited, "B contributes its two folders plus Region and Sales; A contributes nothing");
		filterRequest = false;
		assertEquals(2, databaseNode("A").getChildCount(), "an ordinary request expands it as usual");
		assertEquals(1, initCalls.get("A"));
	}

	@Test
	void expanding_a_database_loads_only_that_database_once() throws Exception {
		TreeNode<DataPayload> b = databaseNode("B");
		List<TreeNode<DataPayload>> folders = b.getChildren();
		assertEquals(List.of("Dimensions", "Cubes"), folders.stream().map(f -> f.getData().getName()).toList());
		assertEquals(List.of("Region"), folders.get(0).getChildren().stream().map(n -> n.getData().getName()).toList(), "only normal dimensions by default");
		assertEquals(List.of("Sales"), folders.get(1).getChildren().stream().map(n -> n.getData().getName()).toList(), "only normal cubes by default");
		assertEquals(1, initCalls.get("B"));
		assertEquals(2, structureCalls.get("B"), "one getDimensions and one getCubes");
		assertFalse(initCalls.containsKey("A"), "the other database must stay untouched");
		assertFalse(structureCalls.containsKey("A"));

		b.getChildren();
		assertEquals(2, b.getChildCount());
		assertEquals(1, initCalls.get("B"), "children are built once");
		assertSame(byName.get("B"), b.getData().getObject(), "the payload now holds the initialized database");
		assertEquals("dimension", folders.get(0).getChildren().get(0).getType());
		assertEquals("cube", folders.get(1).getChildren().get(0).getType());
	}

	@Test
	void collapse_all_and_expand_all_never_load_a_database() throws Exception {
		databaseNode("B").getChildren(); // load B only
		manager.collapseAll();
		manager.expandAll();
		assertFalse(initCalls.containsKey("A"), "expandAll must not load databases: " + initCalls);
		assertEquals(1, initCalls.get("B"));
		assertFalse(databaseNode("A").isExpanded(), "an unloaded database stays collapsed");
		assertTrue(databaseNode("B").isExpanded());
		assertTrue(databaseNode("B").getChildren().get(0).isExpanded(), "a loaded database is expanded all the way down");
		manager.collapseAll();
		assertFalse(databaseNode("B").isExpanded());
		assertFalse(initCalls.containsKey("A"));
	}

	@Test
	void toggling_show_system_rebuilds_the_tree_without_loading() throws Exception {
		manager.setShowSystem(true);
		manager.buildTree();
		assertEquals(List.of("A", "B", "System"), manager.getTree().getChildren().stream().map(n -> n.getData().getName()).toList());
		assertTrue(initCalls.isEmpty());
		assertTrue(structureCalls.isEmpty());
		manager.setShowAttribute(true);
		manager.buildTree(); // the filters apply while a database's children are built
		List<String> dims = databaseNode("A").getChildren().get(0).getChildren().stream().map(n -> n.getData().getName()).toList();
		assertEquals(List.of("Region", "#_DIMENSION_", "#_Region_"), dims, "system + attribute dimensions appear when enabled");
	}

	@Test
	void a_failed_load_leaves_no_partial_subtree_and_can_be_retried() throws Exception {
		failInitsRemaining = 1;
		TreeNode<DataPayload> a = databaseNode("A");
		assertThrows(IllegalStateException.class, a::getChildren);
		assertEquals(1, initCalls.get("A"));
		assertEquals(2, a.getChildren().size(), "retry builds the Dimensions and Cubes folders exactly once");
		assertEquals(2, initCalls.get("A"));
	}

	@Test
	void the_detail_view_only_reports_counts_for_a_loaded_database() throws Exception {
		TreeNode<DataPayload> a = databaseNode("A");
		manager.setSelected(a);
		assertFalse(manager.isSelectedLoaded());
		a.getChildren(); // expanding loads it
		assertTrue(manager.isSelectedLoaded());
		manager.setSelected(a.getChildren().get(0));
		assertFalse(manager.isSelectedLoaded(), "only database nodes report loaded");
		manager.setSelected(null);
		assertFalse(manager.isSelectedLoaded());
	}

	@Test
	void unloading_a_loaded_database_evicts_it_and_the_next_expand_loads_it_again() throws Exception {
		TreeNode<DataPayload> b = databaseNode("B");
		manager.setSelected(b);
		assertFalse(manager.mayUnload(), "nothing to unload before it is loaded");
		b.getChildren(); // expand: loads
		assertTrue(manager.mayUnload());
		b.setExpanded(true);

		manager.unload();

		assertEquals(1, unloadCalls.get("B"), "the database itself must be told to unload (for fluxolap: the engine's memory)");
		assertEquals(List.of("Database B unloaded."), infos);
		assertTrue(errors.isEmpty(), errors.toString());
		assertFalse(unloadCalls.containsKey("A"), "only the selected database");
		assertFalse(manager.mayUnload());
		assertFalse(manager.isSelectedLoaded());
		assertFalse(b.isExpanded(), "the node collapses");
		assertFalse(((org.primefaces.model.LazyTreeNode) b).isLoaded(), "and is unloaded again, without loading anything to find out");
		assertEquals(1, initCalls.get("B"));

		assertEquals(2, b.getChildren().size(), "expanding again rebuilds the folders");
		assertEquals(2, initCalls.get("B"), "by loading the database again");
		assertEquals(2, b.getChildren().size(), "and exactly once");
	}

	@Test
	void unload_only_applies_to_a_selected_database_node() throws Exception {
		TreeNode<DataPayload> a = databaseNode("A");
		a.getChildren();
		manager.setSelected(a.getChildren().get(0)); // the Dimensions folder
		assertFalse(manager.mayUnload());
		manager.unload();
		assertTrue(unloadCalls.isEmpty(), "unloading with a folder selected must not touch any database");
		assertTrue(infos.isEmpty() && errors.isEmpty());
		manager.setSelected(null);
		manager.unload();
		assertTrue(unloadCalls.isEmpty());
	}

	@Test
	void read_only_can_be_switched_on_and_off_for_a_database_without_loading_it() throws Exception {
		TreeNode<DataPayload> a = databaseNode("A");
		manager.setSelected(a);
		assertTrue(manager.mayChangeAccess());
		assertFalse(manager.isSelectedReadOnly());

		manager.toggleReadOnly();
		assertTrue(manager.isSelectedReadOnly());
		assertEquals(Boolean.TRUE, readOnly.get("A"));
		assertEquals(List.of("Database A is now read-only."), infos);

		manager.toggleReadOnly();
		assertFalse(manager.isSelectedReadOnly());
		assertEquals("Database A is now read-write.", infos.get(1));
		assertTrue(errors.isEmpty(), errors.toString());
		assertTrue(initCalls.isEmpty() && structureCalls.isEmpty(), "changing access must not load the database");
	}

	@Test
	void a_backend_without_read_only_databases_is_not_offered_the_switch() throws Exception {
		readOnlyOffered = false; // like the Palo connector
		readOnlySupported = false;
		manager.setSelected(databaseNode("B"));
		assertFalse(manager.mayChangeAccess());
		manager.toggleReadOnly();
		assertFalse(manager.isSelectedReadOnly());
		assertTrue(infos.isEmpty() && errors.isEmpty(), "nothing offered, nothing done");
	}

	@Test
	void a_backend_that_ignores_read_only_is_reported_instead_of_pretending() throws Exception {
		readOnlySupported = false; // offered, but the setter does nothing
		manager.setSelected(databaseNode("B"));
		manager.toggleReadOnly();
		assertFalse(manager.isSelectedReadOnly());
		assertTrue(infos.isEmpty(), "must not claim success");
		assertEquals(1, errors.size());
		assertTrue(errors.get(0).contains("not supported by this connection"), errors.get(0));
	}

	@Test
	void read_only_only_applies_to_a_selected_database_node() throws Exception {
		manager.setSelected(null);
		assertFalse(manager.mayChangeAccess());
		manager.toggleReadOnly();
		TreeNode<DataPayload> a = databaseNode("A");
		a.getChildren();
		manager.setSelected(a.getChildren().get(0)); // a folder
		assertFalse(manager.mayChangeAccess());
		assertFalse(manager.isSelectedReadOnly());
		manager.toggleReadOnly();
		assertTrue(readOnly.isEmpty() && infos.isEmpty() && errors.isEmpty());
	}
}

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

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.addGlobalInfo;

import com.proclos.etl.core.util.Errors;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.primefaces.event.NodeSelectEvent;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.LazyTreeNode;
import org.primefaces.model.TreeNode;
import org.primefaces.model.TreeNodeChildren;

import com.proclos.colibriweb.olap.OlapEngineMonitor;
import com.proclos.colibriweb.olap.OlapEngineStatistics;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.olap.transfer.OlapTransfer;
import com.proclos.colibriweb.olap.transfer.OlapTransferService;
import com.proclos.colibriweb.olap.transfer.OlapTransferTarget;
import com.proclos.colibriweb.olap.transfer.TransferClient;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.joc.JocCapability;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IDimension.DimensionType;

import io.quarkus.arc.Arc;
import jakarta.faces.context.FacesContext;

public class OLAPManager {

	public static class DataPayload {
		private String name;
		private String label;
		private Object object;

		public DataPayload(String name, String label, Object object) {
			this.name = name;
			this.label = label;
			this.object = object;
		}

		public String getLabel() {
			return label != null ? label : name;
		}

		public void setLabel(String label) {
			this.label = label;
		}

		public Object getObject() {
			return object != null ? object : name;
		}

		public void setObject(Object object) {
			this.object = object;
		}

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		@Override
		public String toString() {
			return name;
		}
	}

	/**
	 * A database node whose children (the Dimensions and Cubes folders and everything below) are only built -- and the database
	 * thereby loaded -- the first time somebody actually asks for them, i.e. when the user expands the node. Listing the databases
	 * of a connection must not load them: for the embedded fluxolap engine a load reads the whole database file, cells included.
	 * <p>
	 * Implements {@link LazyTreeNode} so PrimeFaces' whole-tree walks skip it until it is loaded. Always reports itself as not a leaf,
	 * so the tree shows an expander before anything is loaded. Everything that walks the tree
	 * without wanting to load (see {@link #loadedChildren}) must check {@link #isChildrenLoaded()} first, because
	 * {@link #getChildren()} and {@link #getChildCount()} load (the PrimeFaces tree only calls them for expanded nodes).
	 */
	private static class DatabaseNode extends DefaultTreeNode<DataPayload> implements LazyTreeNode {
		private static final long serialVersionUID = 1L;

		private static final ThreadLocal<Boolean> LOADING_SUPPRESSED = ThreadLocal.withInitial(() -> false);

		private final transient Consumer<DatabaseNode> loader;
		private final transient BooleanSupplier loadingDeferred;
		private boolean childrenLoaded;

		/**
		 * @param loadingDeferred true while the tree is being walked by something that must not cause a load (the PrimeFaces filter
		 *                        walks every node of the tree); an unloaded node then simply has no children
		 */
		DatabaseNode(DataPayload data, TreeNode<DataPayload> parent, Consumer<DatabaseNode> loader, BooleanSupplier loadingDeferred) {
			super(DATABASE, data, parent);
			this.loader = loader;
			this.loadingDeferred = loadingDeferred;
		}

		private boolean mustNotLoadNow() {
			return !childrenLoaded && (LOADING_SUPPRESSED.get() || (loadingDeferred != null && loadingDeferred.getAsBoolean()));
		}

		boolean isChildrenLoaded() {
			return childrenLoaded;
		}

		/** Back to the unloaded state: no children, collapsed, and the next expand loads again. */
		void reset() {
			super.getChildren().clear();
			childrenLoaded = false;
			setExpanded(false);
		}

		/**
		 * PrimeFaces' own contract for lazy nodes. It matters: before every render the tree calls {@code buildRowKeys} over the
		 * <i>whole</i> model (expanded or not), which walks {@code getChildCount()}/{@code getChildren()} of every node -- and skips
		 * exactly the nodes that say they are not loaded. Without this, rendering the page loaded every database.
		 */
		@Override
		public boolean isLoaded() {
			return childrenLoaded;
		}

		private void ensureChildrenLoaded() {
			if (!childrenLoaded) {
				childrenLoaded = true; // set first: building the children calls getChildren() on this node again
				try {
					loader.accept(this);
				} catch (RuntimeException e) { // (this file's ComponentRuntimeException is the checked etl one)
					childrenLoaded = false; // let the next expand retry, and don't leave a half-built subtree behind
					super.getChildren().clear();
					throw e;
				}
			}
		}

		@Override
		public TreeNodeChildren<DataPayload> getChildren() {
			if (!mustNotLoadNow()) {
				ensureChildrenLoaded();
			}
			return super.getChildren();
		}

		/**
		 * Loads, because that is what makes expanding work: PrimeFaces renders an expanded node's children by looping over
		 * {@code getChildCount()}, so a node that reported 0 here would expand into nothing.
		 * <p>
		 * PrimeFaces also calls it on every node at the moment the node is <i>added</i> to its parent (to renumber row keys), which
		 * must not load the database. {@link #withoutLoading} switches loading off while the tree is being built; in that state an
		 * unloaded node reports 0.
		 */
		@Override
		public int getChildCount() {
			if (mustNotLoadNow()) {
				return 0;
			}
			ensureChildrenLoaded();
			return super.getChildCount();
		}

		/** Runs {@code action} (adding database nodes to the tree) with {@link #getChildCount()} not loading anything. */
		static void withoutLoading(Runnable action) {
			LOADING_SUPPRESSED.set(true);
			try {
				action.run();
			} finally {
				LOADING_SUPPRESSED.remove();
			}
		}

		@Override
		public boolean isLeaf() {
			return false;
		}
	}

	private static final Logger log = LogManager.getLogger(OLAPManager.class);

	private static final String FOLDER = "folder";
	private static final String DATABASE = "database";
	private static final String DIMENSION = "dimension";
	private static final String CUBE = "cube";

	private IConnection connection;
	private TreeNode<DataPayload> treeRoot;

	private boolean showSystem = false;
	private boolean showAttribute = false;
	private TreeNode<DataPayload> selected;
	private String newName;

	public OLAPManager(IConnection connection) throws ComponentRuntimeException {
		this.connection = connection;
		connection.open();
		refresh();
	}

	public void refresh() throws ComponentRuntimeException {
		buildTree();
	}

	public void error(String message) {
		addGlobalError(message);
	}

	/** A failed action on the OLAP server: "what: description" for the user, and in the log (before, nothing was logged). */
	public void error(String what, Throwable e) {
		addGlobalError(what + ": " + com.proclos.etl.core.util.Errors.describe(e));
		if (com.proclos.etl.core.util.Errors.isInternal(e)) {
			log.error(what + ": " + e, e);
		} else {
			log.warn(what + ": " + com.proclos.etl.core.util.Errors.describe(e));
		}
	}

	public void info(String message) {
		addGlobalInfo(message);
	}

	/**
	 * Rebuilds the tree of databases. Only the database list is read here: the Dimensions/Cubes below each database are built lazily,
	 * when the node is expanded (see {@link DatabaseNode}), so opening the page never loads a database.
	 */
	public void refreshTree() throws ComponentRuntimeException {
		treeRoot.getChildren().clear();
		IDatabase[] databases = getConnection().getDatabases();
		DatabaseNode.withoutLoading(() -> {
			for (IDatabase d : databases) {
				if (showSystem || DatabaseType.DATABASE_NORMAL.equals(d.getType())) {
					new DatabaseNode(new DataPayload(d.getName(), "Database", d), treeRoot, this::loadDatabaseNode, this::isFilterRequest);
				}
			}
		});
	}

	/**
	 * True while the current request is the tree's filter box: PrimeFaces then walks <i>every</i> node of the tree to find matches,
	 * which would load every database. Unloaded databases are treated as having no children instead, so filtering searches the
	 * database names and whatever is already loaded.
	 */
	protected boolean isFilterRequest() {
		FacesContext context = FacesContext.getCurrentInstance();
		return context != null && context.getExternalContext().getRequestParameterMap().keySet().stream().anyMatch(k -> k.endsWith("_filtering"));
	}

	/** Builds the children of a database node -- this is the point where the database is initialized/loaded. */
	private void loadDatabaseNode(DatabaseNode dbNode) {
		IDatabase d = connection.getDatabaseByName(dbNode.getData().getName()); // init database (getConnection() declares the checked etl ComponentRuntimeException)
		dbNode.getData().setObject(d);
		TreeNode<DataPayload> dimFolder = new DefaultTreeNode<>(FOLDER, new DataPayload("Dimensions", null, null), dbNode);
		TreeNode<DataPayload> cubeFolder = new DefaultTreeNode<>(FOLDER, new DataPayload("Cubes", null, null), dbNode);
		for (IDimension dim : d.getDimensions()) {
			if (DimensionType.DIMENSION_NORMAL.equals(dim.getType()) || (showSystem && DimensionType.DIMENSION_SYSTEM.equals(dim.getType())
					|| (showAttribute && DimensionType.DIMENSION_ATTRIBUTE.equals(dim.getType())))) {
				new DefaultTreeNode<>(DIMENSION, new DataPayload(dim.getName(), "Dimension", dim), dimFolder);
			}
		}
		for (ICube c : d.getCubes()) {
			if (isShown(c)) {
				new DefaultTreeNode<>(CUBE, new DataPayload(c.getName(), "Cube", c), cubeFolder);
			}
		}
	}

	public void buildTree() throws ComponentRuntimeException {
		selected = null;
		treeRoot = new DefaultTreeNode<>(null, null);
		refreshTree();
	}

	public TreeNode<DataPayload> getTree() {
		return treeRoot;
	}

	public void close() {
		// do nothing
	}

	public boolean isShowSystem() {
		return showSystem;
	}

	public void setShowSystem(boolean showSystem) {
		this.showSystem = showSystem;
	}

	public boolean isShowAttribute() {
		return showAttribute;
	}

	public void setShowAttribute(boolean showAttribute) {
		this.showAttribute = showAttribute;
	}

	public TreeNode<DataPayload> getSelected() {
		return selected;
	}

	public void setSelected(TreeNode<DataPayload> selected) {
		this.selected = selected;
		this.newName = null;
	}

	public void onNodeSelect(NodeSelectEvent event) {
		newName = null;
	}

	public IConnection getConnection() throws ComponentRuntimeException {
		return connection;
	}

	/** A plan dimension's element as the explorer lists it (OLAP planning). */
	public record PlanElementRow(String name, String role, String state, boolean variant) {
	}

	private IDimension selectedDimension() {
		return selected != null && DIMENSION.equals(selected.getType()) && selected.getData().getObject() instanceof IDimension d ? d : null;
	}

	/** The selected dimension is a plan dimension (type plan in its metadata). */
	public boolean isSelectedPlanDimension() {
		IDimension dim = selectedDimension();
		if (dim == null) {
			return false;
		}
		try {
			IDatabase d = (IDatabase) selected.getParent().getParent().getData().getObject();
			return new com.proclos.etl.core.util.DimensionMetadataUtil(d, dim.getName()).getDimensionType() == com.proclos.etl.core.util.DimensionMetadataUtil.DimensionTypes.PLAN;
		} catch (Exception e) {
			return false;
		}
	}

	/** The plan dimension's elements with their roles; consolidations (comparisons) as read-only. */
	public List<PlanElementRow> getPlanElements() {
		List<PlanElementRow> result = new ArrayList<>();
		com.proclos.etl.core.util.PlanDimension roles = selectedPlanRoles();
		if (roles != null) {
			for (IElement e : roles.getDimension().getElements()) {
				boolean variant = roles.isVariant(e);
				String role = roles.isActual(e) ? "actual (real data)" : variant ? "variant" : e.getChildCount() > 0 ? "comparison (read-only)" : "read-only (the dimension has no actual element: run its dimension load)";
				result.add(new PlanElementRow(e.getName(), role, variant ? (roles.isOpen(e) ? "open" : "locked") : "", variant));
			}
		}
		return result;
	}

	/** The roles of the selected plan dimension's elements, or null (the actual element is in the dimension's metadata). */
	private com.proclos.etl.core.util.PlanDimension selectedPlanRoles() {
		IDimension dim = selectedDimension();
		if (dim == null) {
			return null;
		}
		try {
			IDatabase d = (IDatabase) selected.getParent().getParent().getData().getObject();
			return new com.proclos.etl.core.util.PlanDimension(d, dim);
		} catch (Exception e) {
			return null;
		}
	}

	/** Locks an open plan variant or opens a locked one. */
	public void togglePlanState(String elementName) {
		try {
			com.proclos.etl.core.util.PlanDimension roles = selectedPlanRoles();
			IElement e = roles != null ? roles.getDimension().getElementByName(elementName) : null;
			if (e != null) {
				boolean open = !roles.isOpen(e);
				roles.setOpen(e, open);
				info("Plan variant " + elementName + " is now " + (open ? "open: planners can write it." : "locked: read-only."));
			}
		} catch (Exception e) {
			error("Cannot change the plan variant", e);
		}
	}

	public List<ICube> getCubesForDimension() {
		List<ICube> result = new ArrayList<>();
		if (selected != null && DIMENSION.equals(selected.getType())) {
			IDatabase d = (IDatabase) selected.getParent().getParent().getData().getObject();
			IDimension dim = (IDimension) selected.getData().getObject();
			for (ICube c : d.getCubes(dim)) {
				if (isShown(c)) {
					result.add(c);
				}
			}
		}
		return result;
	}

	/** The cubes of the selected database, as the tree shows them ("Show System", "Show Attribute"); empty unless it is loaded. */
	public List<ICube> getCubesOfSelectedDatabase() {
		List<ICube> result = new ArrayList<>();
		if (isSelectedLoaded()) {
			for (ICube c : ((IDatabase) selected.getData().getObject()).getCubes()) {
				if (isShown(c)) {
					result.add(c);
				}
			}
		}
		return result;
	}

	/**
	 * When the cube's cells last changed, or null where that is unknown: the legacy Palo connector, a cube not written since
	 * the engine keeps the time, a restored backup without times (ICube.getLastModified, the source of the dashboards' data state).
	 */
	public Date lastModified(ICube cube) {
		try {
			Instant modified = cube == null ? null : cube.getLastModified();
			return modified == null ? null : Date.from(modified);
		} catch (Exception e) {
			log.debug("No modification time for cube " + cube.getName() + ": " + e.getMessage());
			return null;
		}
	}

	private boolean isShown(ICube c) {
		return CubeType.CUBE_NORMAL.equals(c.getType()) || (showSystem && CubeType.CUBE_SYSTEM.equals(c.getType()))
				|| (showAttribute && CubeType.CUBE_ATTRIBUTE.equals(c.getType()));
	}

	public void delete() {
		try {
			if (selected != null) {
				switch (selected.getType()) {
					case DATABASE: {
						IDatabase d = (IDatabase) selected.getData().getObject();
						getConnection().removeDatabase(d);
						transfers().deleted(d.getName());
						break;
					}
					case DIMENSION: {
						IDatabase d = (IDatabase) selected.getParent().getParent().getData().getObject();
						IDimension dim = (IDimension) selected.getData().getObject();
						d.removeDimension(dim);
						d.save(true);
						break;
					}
					case CUBE: {
						IDatabase d = (IDatabase) selected.getParent().getParent().getData().getObject();
						ICube cube = (ICube) selected.getData().getObject();
						d.removeCube(cube);
						d.save(true);
						break;
					}
					default:
						break;
				}
			}
			refreshTree();
			setSelected(null);
		} catch (Exception e) {
			error("Cannot delete", e);
		}
	}

	public void save() {
		try {
			if (selected != null) {
				switch (selected.getType()) {
					case DATABASE: {
						IDatabase d = (IDatabase) selected.getData().getObject();
						d.save(true);
						break;
					}
					default:
						break;
				}
			}
		} catch (Exception e) {
			error("Cannot save", e);
		}
	}

	public void rename() {
		try {
			if (selected != null && getNewName() != null) {
				switch (selected.getType()) {
					case DATABASE: {
						IDatabase d = (IDatabase) selected.getData().getObject();
						String oldName = d.getName();
						getConnection().renameDatabase(oldName, newName);
						transfers().renamed(oldName, newName);
						break;
					}
					case CUBE: {
						ICube cube = (ICube) selected.getData().getObject();
						IDatabase db = (IDatabase) selected.getParent().getParent().getData().getObject(); // cube -> Cubes folder -> database
						db.renameCube(cube.getName(), getNewName());
						break;
					}
					default:
						break;
				}
				selected.getData().setName(newName);
			}
		} catch (Exception e) {
			error("Cannot rename", e);
		}
	}

	/**
	 * Whether the selected database node is currently loaded. Its dimension/cube counts are only known once it is (they come from
	 * the loaded structure), so the detail view shows them only then instead of a misleading 0.
	 */
	public boolean isSelectedLoaded() {
		return selected != null && DATABASE.equals(selected.getType()) && selected.getData().getObject() instanceof IDatabase d && d.isLoaded();
	}

	/**
	 * Read-only can be switched on any database node, loaded or not (fluxolap keeps the flag in its registry), where the
	 * connection offers it ({@link JocCapability#READ_ONLY_DATABASES}).
	 */
	public boolean mayChangeAccess() {
		return selected != null && DATABASE.equals(selected.getType()) && selected.getData().getObject() instanceof IDatabase d
				&& d.supports(JocCapability.READ_ONLY_DATABASES);
	}

	public boolean isSelectedReadOnly() {
		return mayChangeAccess() && selected.getData().getObject() instanceof IDatabase d && d.isReadOnly();
	}

	/**
	 * Switches the selected database between read-only and read-write. Backends without the distinction (the legacy Palo connector)
	 * ignore the request, so the result is checked rather than assumed: the user is told when nothing changed.
	 */
	public void toggleReadOnly() {
		try {
			if (mayChangeAccess() && selected.getData().getObject() instanceof IDatabase d) {
				boolean target = !d.isReadOnly();
				d.setReadOnly(target);
				if (d.isReadOnly() != target) {
					error("Database " + d.getName() + " cannot be set " + (target ? "read-only" : "read-write") + ": not supported by this connection.");
				} else {
					info("Database " + d.getName() + " is now " + (target ? "read-only." : "read-write."));
				}
			}
		} catch (Exception e) {
			error("Cannot change access of database", e);
		}
	}

	private static OlapTransferService transfers() {
		return Arc.container().instance(OlapTransferService.class).get();
	}

	private IDatabase selectedDatabase() {
		return selected != null && DATABASE.equals(selected.getType()) && selected.getData().getObject() instanceof IDatabase d ? d : null;
	}

	/** The selected database is a copy taken from another installation: its row, else null. */
	public OlapTransfer getSelectedTransfer() {
		IDatabase d = selectedDatabase();
		return d != null ? transfers().getTransfer(d.getName()) : null;
	}

	/** Whether other installations may take a copy of the selected database: shareable, private, or (a copy itself) never. */
	public String getSelectedSharing() {
		IDatabase d = selectedDatabase();
		if (d == null) {
			return null;
		}
		OlapTransfer copy = transfers().getTransfer(d.getName());
		if (copy != null) {
			return "transferred from " + copy.getSource() + " (not shared on)";
		}
		if (d.getType() != DatabaseType.DATABASE_NORMAL) {
			return "not shared (" + d.getType().name().replace("DATABASE_", "").toLowerCase() + " database)";
		}
		if (!OlapTransferService.available()) {
			return "not shared (copies need the embedded engine)";
		}
		return transfers().isPrivate(d.getName()) ? "private" : "shareable";
	}

	/** Sharing can be switched on an own normal database, where copies are available (the embedded engine). */
	public boolean mayChangeSharing() {
		IDatabase d = selectedDatabase();
		return d != null && d.getType() == DatabaseType.DATABASE_NORMAL && OlapTransferService.available() && !transfers().isTransferred(d.getName());
	}

	public boolean isSelectedPrivate() {
		IDatabase d = selectedDatabase();
		return d != null && transfers().isPrivate(d.getName());
	}

	/** Makes the selected own database private (never leaves this installation) or shareable again. */
	public void toggleSharing() {
		try {
			IDatabase d = selectedDatabase();
			if (mayChangeSharing()) {
				boolean target = !transfers().isPrivate(d.getName());
				transfers().setPrivate(d.getName(), target);
				info("Database " + d.getName() + " is now " + (target ? "private: other installations can't take a copy." : "shareable."));
			}
		} catch (Exception e) {
			error("Cannot change sharing of database", e);
		}
	}

	public boolean mayUnload() {
		return selected instanceof DatabaseNode node && (node.isChildrenLoaded() || isSelectedLoaded());
	}

	/**
	 * Evicts the selected database from memory. For the embedded fluxolap engine that frees the engine's copy too (saved first if it
	 * has unsaved changes), not just this application's cached objects; anything using the database afterwards simply loads it again.
	 */
	public void unload() {
		try {
			if (selected instanceof DatabaseNode node && node.getData().getObject() instanceof IDatabase d) {
				d.unload();
				node.reset();
				info("Database " + d.getName() + " unloaded.");
			}
		} catch (Exception e) {
			error("Cannot unload database", e);
		}
	}

	/** The selected database is not loaded yet: it can be loaded without expanding it. */
	public boolean mayLoad() {
		return selected instanceof DatabaseNode && !isSelectedLoaded();
	}

	/** Loads the selected database (for fluxolap: reads its file into the engine); its node stays as it is. */
	public void load() {
		try {
			if (selected instanceof DatabaseNode node && node.getData().getObject() instanceof IDatabase d) {
				d.load();
				info("Database " + d.getName() + " loaded.");
			}
		} catch (Exception e) {
			error("Cannot load database", e);
		}
	}

	/** A cube of a fluxolap engine, embedded or a server, is selected: its hot tier can be compacted. */
	public boolean mayCompact() {
		return selected != null && CUBE.equals(selected.getType()) && connection.supports(JocCapability.ENGINE_STATISTICS);
	}

	/** Folds the selected cube's write-optimized (hot) cells into its compressed (cold) tier (ICube.compact). */
	public void compact() {
		try {
			if (mayCompact() && selected.getData().getObject() instanceof ICube c) {
				c.compact();
				monitor().sample();
				info("Cube " + c.getName() + " compacted.");
			}
		} catch (Exception e) {
			error("Cannot compact cube", e);
		}
	}

	// ---- the engine's statistics (OlapEngineMonitor): the explorer's monitoring ----

	public OlapEngineMonitor monitor() {
		return Arc.container().instance(OlapEngineMonitor.class).get();
	}

	/** The latest statistics, or null (legacy Palo, or none read yet). */
	public OlapEngineStatistics getEngineStatistics() {
		return monitor().latest();
	}

	/** Every database, the largest (estimated memory) first; not loaded ones after the loaded, by name. */
	public List<OlapEngineStatistics.Database> getDatabasesByMemory() {
		OlapEngineStatistics s = getEngineStatistics();
		if (s == null || s.engine().databases() == null) {
			return List.of();
		}
		List<OlapEngineStatistics.Database> result = new ArrayList<>(s.engine().databases());
		result.sort(Comparator.comparingLong(OlapEngineStatistics.Database::bytes).reversed().thenComparing(OlapEngineStatistics.Database::name,
				String.CASE_INSENSITIVE_ORDER));
		return result;
	}

	public long getLoadedDatabaseCount() {
		return getDatabasesByMemory().stream().filter(OlapEngineStatistics.Database::loaded).count();
	}

	private boolean showUnloaded = false;

	/** The engine table: the loaded databases, and the others only on request (there are often many more of them). */
	public List<OlapEngineStatistics.Database> getEngineTableDatabases() {
		return getDatabasesByMemory().stream().filter(d -> showUnloaded || d.loaded()).toList();
	}

	public boolean isShowUnloaded() {
		return showUnloaded;
	}

	public void toggleShowUnloaded() {
		showUnloaded = !showUnloaded;
	}

	public long getUnloadedDatabaseCount() {
		return getDatabasesByMemory().size() - getLoadedDatabaseCount();
	}

	/** The largest database's memory, for the bars; at least 1. */
	public long getMaxDatabaseBytes() {
		return Math.max(1L, getDatabasesByMemory().stream().mapToLong(OlapEngineStatistics.Database::bytes).max().orElse(1L));
	}

	/** The statistics of the selected database, or of the database of the selected cube or dimension; null if none. */
	public OlapEngineStatistics.Database getSelectedDatabaseStatistics() {
		String name = null;
		for (TreeNode<DataPayload> n = selected; n != null; n = n.getParent()) { // a cube's or dimension's database too
			if (DATABASE.equals(n.getType())) {
				name = n.getData().getName();
				break;
			}
		}
		if (name == null || name.isEmpty()) {
			return null;
		}
		String database = name;
		return getDatabasesByMemory().stream().filter(d -> d.name().equals(database)).findFirst().orElse(null);
	}

	/** The statistics of a cube of the selected database (or of the selected cube), or null. */
	public OlapEngineStatistics.Cube cubeStatistics(ICube cube) {
		OlapEngineStatistics.Database d = getSelectedDatabaseStatistics();
		if (d == null || cube == null || d.cubes() == null) {
			return null;
		}
		return d.cubes().stream().filter(c -> c.name().equals(cube.getName())).findFirst().orElse(null);
	}

	/** Selects a database's node in the tree, from the engine table. */
	public void selectDatabase(String name) {
		for (TreeNode<DataPayload> node : treeRoot.getChildren()) {
			if (node.getData() != null && name.equals(node.getData().getName())) {
				if (selected != null) {
					selected.setSelected(false);
				}
				node.setSelected(true);
				setSelected(node);
				return;
			}
		}
		info("Database " + name + " is not in the tree (Show System?).");
	}

	/** Clears the selection: the detail panel shows the engine. */
	public void showEngine() {
		if (selected != null) {
			selected.setSelected(false);
		}
		setSelected(null);
	}

	/** The OLAP reads of user requests running now (KJUB views, dashboards, the portal, the REST APIs), the longest first. */
	public List<OlapReadRegistry.ReadInfo> getRunningReads() {
		return OlapReadRegistry.getInstance().running().stream().sorted(Comparator.comparing(OlapReadRegistry.ReadInfo::started)).toList();
	}

	/** The last reads stopped by their time limit or a cancel (at most 50, the last hour), newest first. */
	public List<OlapReadRegistry.StoppedRead> getStoppedReads() {
		return OlapReadRegistry.getInstance().stopped();
	}

	/** Cancels a running read; its user sees that an administrator cancelled it. */
	public void cancelRead(long id) {
		if (OlapReadRegistry.getInstance().cancel(id, OlapReadRegistry.BY_ADMINISTRATOR)) {
			info("Read cancelled.");
		} else {
			info("The read had already ended.");
		}
	}

	/** "12:04:31" of an instant, in the server's time zone. */
	// ---- transfer, target side: copies of the source's databases ------------------------------------------------------------

	private static OlapTransferTarget transferTarget() {
		return Arc.container().instance(OlapTransferTarget.class).get();
	}

	/** The source's catalog as last read (on request: reading it is a call to the other installation), null before. */
	private List<TransferClient.CatalogEntry> sourceCatalog;
	private String sourceError;
	private Instant sourceReadAt;

	/** A source database or a copy: what the source offers and what is here. */
	public record TransferRow(String name, boolean offered, Long cells, String here, OlapTransfer copy, boolean pending, String failure) {
	}

	public boolean isTransferConfigured() {
		return transferTarget().isConfigured();
	}

	public String getTransferSourceName() {
		TransferClient c = transferTarget().client();
		return c != null ? c.getSource().name() : null;
	}

	public String getSourceError() {
		return sourceError;
	}

	public Instant getSourceReadAt() {
		return sourceReadAt;
	}

	/** Reads the source's catalog (the shareable databases there). */
	public void readSource() {
		try {
			TransferClient c = transferTarget().client();
			if (c != null) {
				sourceCatalog = c.catalog().databases();
				sourceReadAt = Instant.now();
				sourceError = null;
			}
		} catch (Exception e) {
			sourceError = e.getMessage();
			error("Cannot read the source's databases", e);
		}
	}

	/** The source's databases (once read) and every copy here, by name; the copies' states are read again on every call. */
	public List<TransferRow> getTransferRows() {
		OlapTransferTarget t = transferTarget();
		java.util.Map<String, OlapTransfer> copies = new java.util.TreeMap<>();
		t.copies().forEach(c -> copies.put(c.getDatabaseName(), c));
		java.util.Map<String, TransferRow> rows = new java.util.TreeMap<>();
		if (sourceCatalog != null) {
			for (TransferClient.CatalogEntry e : sourceCatalog) {
				OlapTransfer copy = copies.get(e.name());
				String here = copy != null ? "copy" : connection.getDatabaseByName(e.name()) != null ? "own database" : "";
				rows.put(e.name(), new TransferRow(e.name(), true, e.cells(), here, copy, t.isPending(e.name()), t.lastFailure(e.name())));
			}
		}
		copies.forEach((name, copy) -> rows.computeIfAbsent(name, n -> new TransferRow(n, false, null, "copy", copy, t.isPending(n), null)));
		return new ArrayList<>(rows.values());
	}

	/** What a row's copy is: its state in words. */
	public String transferState(TransferRow row) {
		if (row.pending()) {
			return "transferring";
		}
		OlapTransfer copy = row.copy();
		if (copy == null) {
			return row.failure() != null ? "failed: " + row.failure() : "";
		}
		return switch (copy.getState() == null ? OlapTransfer.State.CURRENT : copy.getState()) {
		case CURRENT -> "current";
		case TRANSFERRING -> "transferring";
		case FAILED -> "failed: " + copy.getError();
		case NOT_SHARED -> "no longer shared by the source";
		case GONE -> "gone at the source";
		};
	}

	public String sourceTime(Long unixSeconds) {
		return unixSeconds == null ? "" : java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault())
				.format(Instant.ofEpochSecond(unixSeconds));
	}

	public String dateTime(Instant instant) {
		return instant == null ? "" : java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault()).format(instant);
	}

	/** Takes a copy of a source database, or refreshes the copy: in the background. */
	public void requestTransfer(String name) {
		try {
			String user = FacesContext.getCurrentInstance().getExternalContext().getRemoteUser();
			if (transferTarget().requestTransfer(name, user)) {
				info("Transfer of " + name + " started; this table shows when it is done.");
			} else {
				info("A transfer of " + name + " is already running.");
			}
		} catch (Exception e) {
			error("Cannot transfer " + name, e);
		}
	}

	/** Makes a copy an own database again (writable, no more checks). */
	public void detachCopy(String name) {
		try {
			transferTarget().detach(name);
			info("Database " + name + " is an own database now: writable, no longer refreshed from the source.");
		} catch (Exception e) {
			error("Cannot detach " + name, e);
		}
	}

	public String time(Instant instant) {
		return java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").withZone(java.time.ZoneId.systemDefault()).format(instant);
	}

	/** A byte count for people: "834 B", "12.4 MB" (powers of 1024). */
	public String bytes(long n) {
		if (n < 1024) {
			return n + " B";
		}
		String[] units = { "KB", "MB", "GB", "TB" };
		double size = n / 1024.0;
		int unit = 0;
		while (size >= 1024 && unit < units.length - 1) {
			size /= 1024;
			unit++;
		}
		return String.format(java.util.Locale.ROOT, "%.1f %s", size, units[unit]);
	}

	/** "3d 4h", "2h 5m", "7m 12s". */
	public String duration(long seconds) {
		long d = seconds / 86_400, h = seconds / 3600 % 24, m = seconds / 60 % 60;
		return d > 0 ? d + "d " + h + "h" : h > 0 ? h + "h " + m + "m" : m + "m " + seconds % 60 + "s";
	}

	// -------------------- locks (embedded engine; planning sessions, ETL cube loads, orphaned ones) --------------------

	private static com.proclos.colibriweb.olap.plan.PlanService planService() {
		return io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.plan.PlanService.class).get();
	}

	/** Locks are listed for a loaded database of the embedded engine and for its cubes. */
	public boolean isLocksShown() {
		if (selected == null || !connection.isEmbedded()) {
			return false;
		}
		if (CUBE.equals(selected.getType())) {
			return selected.getData().getObject() instanceof ICube;
		}
		return isSelectedLoaded();
	}

	/** The locks of the selected database's cubes, or of the selected cube. */
	public List<com.proclos.colibriweb.olap.plan.PlanService.LockInfo> getLocks() {
		if (!isLocksShown()) {
			return List.of();
		}
		try {
			if (selected.getData().getObject() instanceof ICube c) {
				return planService().locks(c.getDatabase()).stream().filter(l -> l.cube().equals(c.getName())).toList();
			}
			return planService().locks((IDatabase) selected.getData().getObject());
		} catch (Exception e) {
			error("Cannot list locks", e);
			return List.of();
		}
	}

	/** Who holds a lock, as the table shows it. */
	public String lockHolder(com.proclos.colibriweb.olap.plan.PlanService.LockInfo lock) {
		if (lock.session() != null) {
			return "planning: " + lock.session().user() + " since "
					+ java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.systemDefault()).format(lock.session().started());
		}
		return lock.whole() ? "an ETL cube load, while it runs (or orphaned)" : "none: orphaned";
	}

	/** Releases a lock: an area lock is rolled back (its writes undone), a whole-cube lock committed. */
	public void releaseLock(String cubeName, int lockId) {
		try {
			IDatabase d = selected.getData().getObject() instanceof ICube c ? c.getDatabase() : (IDatabase) selected.getData().getObject();
			ICube cube = d.getCubeByName(cubeName);
			String user = FacesContext.getCurrentInstance().getExternalContext().getRemoteUser();
			planService().release(cube, lockId, user);
			info("Lock " + lockId + " on " + cubeName + " released.");
		} catch (Exception e) {
			error("Cannot release the lock", e);
		}
	}

	/** An SVG polyline's points for a trend line of the monitoring (240 x 36). */
	public String sparkline(List<Long> series) {
		return OlapEngineMonitor.sparkline(series, 240, 36);
	}

	/** A bar's width in percent of a maximum. */
	public long percent(long value, long max) {
		return max <= 0 ? 0 : Math.round(value * 100.0 / max);
	}

	public String getSelectedDatabase() {
		if (selected != null && DATABASE.equals(selected.getType())) {
			IDatabase d = (IDatabase) selected.getData().getObject();
			return d.getName();
		}
		return null;
	}

	public String getNewName() {
		return newName;
	}

	public void setNewName(String newName) {
		this.newName = newName;
	}

	public void createDatabase() {
		try {
			IDatabase d = connection.addDatabase(getNewName());
			refreshTree();
			selected = treeRoot.getChildren().stream().filter(n -> d.getName().equals(n.getData().getName())).findFirst().get();
			selected.setSelected(true);
		} catch (Exception e) {
			error("Cannot create database " + getNewName(), e);
		} finally {
			setNewName(null);
		}
	}

	public boolean mayCreate() {
		if (getSelected() == null)
			return true;
		return false;
	}

	public boolean mayDelete() {
		if (selected != null) {
			switch (selected.getType()) {
				case DIMENSION: {

					IDatabase d = (IDatabase) selected.getParent().getParent().getData().getObject();
					IDimension dim = (IDimension) selected.getData().getObject();
					ICube[] cubes = d.getCubes(dim);
					boolean mayDelete = true;
					for (ICube c : cubes) {
						if (c.getType().equals(CubeType.CUBE_NORMAL)) {
							mayDelete = false;
						}
					}
					return mayDelete;
				}
				case FOLDER:
					return false;
				default:
					return true;
			}
		}
		return false;
	}

	public boolean mayRename() {
		if (selected != null) {
			switch (selected.getType()) {
				case DATABASE:
					return true;
				case CUBE:
					return true;
				default:
					return false;
			}
		}
		return false;
	}

	public boolean mayExport() {
		return selected != null && DATABASE.equals(selected.getType());
	}

	public boolean mayImport() {
		return selected != null && DATABASE.equals(selected.getType());
	}

	public boolean maySave() {
		return selected != null && DATABASE.equals(selected.getType());
	}

	/**
	 * The children of {@code node} that exist without loading anything: an unloaded database node has none yet (asking it would load
	 * the database).
	 */
	private List<TreeNode<DataPayload>> loadedChildren(TreeNode<DataPayload> node) {
		if (node instanceof DatabaseNode dbNode && !dbNode.isChildrenLoaded()) {
			return List.of();
		}
		return node.getChildren();
	}

	protected void collapseNode(TreeNode<DataPayload> node) {
		node.setExpanded(false);
		for (TreeNode<DataPayload> c : loadedChildren(node)) {
			collapseNode(c);
		}
	}

	public void collapseAll() {
		collapseNode(treeRoot);
	}

	/** Expands everything that is already loaded; databases that are not loaded yet stay collapsed rather than getting loaded. */
	protected void expandNode(TreeNode<DataPayload> node) {
		if (node instanceof DatabaseNode dbNode && !dbNode.isChildrenLoaded()) {
			return;
		}
		node.setExpanded(true);
		for (TreeNode<DataPayload> c : loadedChildren(node)) {
			expandNode(c);
		}
	}

	public void expandAll() {
		expandNode(treeRoot);
	}

}

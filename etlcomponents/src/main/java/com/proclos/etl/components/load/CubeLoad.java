/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.components.load;

import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.util.Errors;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.load.CubeConfigurator;
import com.proclos.etl.components.config.load.CubeConfigurator.DefaultType;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.AliasMapElement;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.AliasProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.TypeConversionUtil;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.SplashMode;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.IRule;
import com.proclos.joc.JocCapability;
import com.proclos.joc.StaleElementException;

import io.opentelemetry.context.Context;

/**
 * Exporter Class for Generating a Palo Cube.
 * 
 * @author Christian Schwarzinger
 *
 */
public class CubeLoad extends AbstractOlapLoad {

	public record CubeChunk(IElement[][] elements, Object[] values, int exportedCount) {
	}

	public class BulkAggregator {
		private final ICube cube;
		private final int bulkSize;
		private final int autoFlush;

		// A fixed-size queue acts as a structural buffer between parsing and network I/O
		private final ArrayBlockingQueue<CubeChunk> pipelineQueue = new ArrayBlockingQueue<>(8);
		private final ExecutorService executor;

		private ArrayList<IElement[]> currentElements;
		private ArrayList<Object> currentValues;
		private int count = 0;
		private int exported = 0;
		private volatile boolean running = true;
		/** A chunk was not written: the cube is incomplete. */
		private volatile boolean failed = false;

		private final Object chunkLock = new Object();
		private final ScheduledExecutorService flushScheduler = Executors.newSingleThreadScheduledExecutor();
		private ScheduledFuture<?> scheduledFlush;
		private final Collection<DimensionNode> dimensionNodes;

		public BulkAggregator(ICube cube, int bulkSize, int autoFlush, Collection<DimensionNode> dimensionNodes) {
			this.cube = cube;
			this.dimensionNodes = dimensionNodes;
			this.bulkSize = bulkSize;
			this.autoFlush = autoFlush;
			this.currentElements = new ArrayList<>(bulkSize);
			this.currentValues = new ArrayList<>(bulkSize);

			// One single long-lived thread dedicated strictly to Olap server streaming
			this.executor = Executors.newSingleThreadExecutor();
			this.executor.submit(Context.current().wrap(this::processQueuePipeline));
		}

		private void addInternal(IElement[] coordinates, Object value) throws ComponentRuntimeException {
			boolean needsFlush;
			synchronized (chunkLock) {
				currentElements.add(coordinates);
				currentValues.add(value);
				count++;

				if (count == 1 && autoFlush > 0) {
					scheduleAutoFlush();
				}

				needsFlush = count >= bulkSize;
			}

			if (needsFlush) {
				flush();
			}
		}

		public void flush() throws ComponentRuntimeException {
			IElement[][] eArray;
			Object[] vArray;
			int exportedCount;

			synchronized (chunkLock) {
				cancelScheduledFlush();
				if (count == 0) {
					return;
				}

				exportedCount = (exported += currentValues.size());

				// Optimization: Convert to flat arrays on the main thread
				// while the CPU cache still has the elements hot!
				eArray = currentElements.toArray(new IElement[currentElements.size()][]);
				vArray = currentValues.toArray(new Object[currentValues.size()]);

				// Instantly rotate buffers without calling .clear() or GC reallocation tracking
				this.currentElements = new ArrayList<>(bulkSize);
				this.currentValues = new ArrayList<>(bulkSize);
				this.count = 0;
			}

			CubeChunk chunk = new CubeChunk(eArray, vArray, exportedCount);

			if (autoFlush > 0) {
				// a streaming load never reaches its end, where the created elements get their parent: do it with every flush
				handler.loadConsolidations();
			}

			try {
				// .put() blocks the main thread ONLY if the network thread falls 8+ batches behind.
				// Otherwise, it returns instantly—zero waiting for the network!
				pipelineQueue.put(chunk);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
				throw new ComponentRuntimeException("Ingestion interrupted while queuing chunk", ie);
			}
		}

		// Must be called while holding chunkLock
		private void scheduleAutoFlush() {
			scheduledFlush = flushScheduler.schedule(() -> {
				try {
					flush();
				} catch (ComponentRuntimeException e) {
					getContext().fail(log, "Auto-flush failed for cube " + getCubeName() + ": " + Errors.describe(e), null);
				}
			}, autoFlush, TimeUnit.SECONDS);
		}

		// Must be called while holding chunkLock
		private void cancelScheduledFlush() {
			if (scheduledFlush != null) {
				scheduledFlush.cancel(false);
				scheduledFlush = null;
			}
		}

		/**
		 * The continuous background worker loop. Takes data out of the queue and streams it out via the network.
		 */
		private void processQueuePipeline() {
			log.debug("Started bulk load pipeline stream.");

			while (running || !pipelineQueue.isEmpty()) {
				try {
					// Gracefully poll the queue for the next available CSV batch
					CubeChunk chunk = pipelineQueue.poll(50, TimeUnit.MILLISECONDS);
					if (chunk == null)
						continue;

					try {
						// Send to the olap server over local network port
						writeChunk(chunk.elements(), chunk.values());
					} catch (Exception ex) {
						failed = true;
						getContext().fail(log, "Failed to load Cube " + getCubeName() + ": " + Errors.describe(ex), Errors.internal(ex));
					} catch (Error ex) { // out of memory, for example: go on taking chunks, else the producer would wait for a free place for good
						failed = true;
						getContext().getState().fail("Failed to load Cube " + getCubeName() + ": " + ex);
						log.fatal("Failed to load Cube " + getCubeName() + ": " + ex, ex);
					}

					if (bulkSize > 1) {
						log.info("Records loaded to Cube: " + chunk.exportedCount());
					}

				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					break;
				}
			}
			log.debug("Finished bulk load pipeline stream.");
		}

		/**
		 * Writes one chunk. When another job deleted an element of a dimension while this load ran (the nightly dimension update under a streaming
		 * load), the backend rejects the first cell that names it: the cells before it are written ({@link StaleElementException}). The dimension
		 * is then reloaded and every remaining cell of the chunk looks its element of that dimension up again by name. A cell whose element is gone gets
		 * the configured handling of missing elements, as a new row does: created again below the default element, or mapped to it; without
		 * such a default it is skipped with a warning. The rest is written. Rows read after the reload resolve against the reloaded dimension.
		 */
		private void writeChunk(IElement[][] paths, Object[] values) throws ComponentRuntimeException {
			for (int attempt = 0;; attempt++) {
				try {
					cube.loadCells(paths, values, cube.getCellLoadContext(splashMode, bulkSize, aggregate, useEventProcessor), null);
					return;
				} catch (StaleElementException e) {
					if (attempt >= MAX_STALE_ELEMENT_RETRIES) {
						throw e;
					}
					int d = e.getDimensionIndex();
					IDimension dimension = refreshDimension(d, e.getDimensionName(), e.getElementName());
					List<IElement[]> keptPaths = new ArrayList<>(paths.length - e.getFailedIndex());
					List<Object> keptValues = new ArrayList<>(paths.length - e.getFailedIndex());
					boolean replaced = false;
					for (int i = e.getFailedIndex(); i < paths.length; i++) {
						IElement stale = paths[i][d];
						if (stale == null) {
							keptPaths.add(paths[i]);
							keptValues.add(values[i]);
							continue;
						}
						IElement fresh = dimension.getElementByName(stale.getName());
						if (fresh == null) {
							fresh = replaceDeleted(e.getDimensionName(), stale.getName());
							replaced |= fresh != null;
						}
						// the failed cell's element is gone in the backend: one the reload still knows by its old id is not usable either
						if (fresh == null || (i == e.getFailedIndex() && fresh.getId().equals(stale.getId()))) {
							log.warn("Cell " + printCoordinates(paths[i]) + " not written to Cube " + getCubeName() + ": element " + stale.getName()
									+ " was deleted from dimension " + e.getDimensionName() + " while this load ran.");
							continue;
						}
						paths[i][d] = fresh;
						keptPaths.add(paths[i]);
						keptValues.add(values[i]);
					}
					if (keptPaths.isEmpty()) {
						return;
					}
					if (replaced && autoFlush > 0) {
						// as in flush(): a streaming load has no end where the created elements get their parent
						handler.loadConsolidations();
					}
					paths = keptPaths.toArray(new IElement[keptPaths.size()][]);
					values = keptValues.toArray();
				}
			}
		}

		/**
		 * Reloads the cube's dimension at index {@code d} and every dimension object of this load with its name, and drops their cached elements --
		 * holding off the coordinate lookup of new rows meanwhile ({@link CubeLoad#dimensionRefresh}).
		 */
		private IDimension refreshDimension(int d, String dimensionName, String elementName) {
			dimensionRefresh.writeLock().lock();
			try {
				log.warn("Element " + elementName + " of dimension " + dimensionName + " was deleted while Cube " + getCubeName()
						+ " was loading: dimension reloaded.");
				IDimension cubeDimension = cube.getDimensions()[d];
				reload(cubeDimension);
				for (DimensionNode node : dimensionNodes) {
					IDimension nodeDimension = node.getDimension();
					if (nodeDimension.getName().equalsIgnoreCase(dimensionName)) {
						if (nodeDimension != cubeDimension) {
							reload(nodeDimension);
						}
						node.invalidateElementCache();
					}
				}
				return cube.getDimensions()[d];
			} finally {
				dimensionRefresh.writeLock().unlock();
			}
		}

		/**
		 * The element to write a deleted element's cell to ({@link DimensionNode#replaceDeleted}), {@code null} to skip the cell. Under the write
		 * lock: a new row naming the same element must not create it at the same time.
		 */
		private IElement replaceDeleted(String dimensionName, String elementName) {
			dimensionRefresh.writeLock().lock();
			try {
				for (DimensionNode node : dimensionNodes) {
					if (node.getDimension().getName().equalsIgnoreCase(dimensionName)) {
						IElement element = node.replaceDeleted(elementName);
						// a consolidated default element can't be written without splashing, for a new row neither
						return element != null && splashMode == SplashMode.SPLASH_NOSPLASHING && element.getChildCount() > 0 ? null : element;
					}
				}
				return null;
			} finally {
				dimensionRefresh.writeLock().unlock();
			}
		}

		private void reload(IDimension dimension) {
			dimension.unload();
			dimension.load();
		}

		private String printCoordinates(IElement[] coordinates) {
			StringBuilder result = new StringBuilder("(");
			for (IElement e : coordinates)
				result.append(e.getName() + ",");
			result.deleteCharAt(result.length() - 1);
			result.append(")");
			return result.toString();
		}

		public boolean isFailed() {
			return failed;
		}

		public void close() throws ComponentRuntimeException {
			try {
				// first the auto flush: one that runs right now has taken its cells already and still has to queue them
				synchronized (chunkLock) {
					cancelScheduledFlush();
				}
				flushScheduler.shutdown();
				while (!flushScheduler.awaitTermination(30, TimeUnit.SECONDS)) {
					log.debug("Waiting for the auto flush of cube " + getCubeName());
				}
				flush(); // Push final remnant
				this.running = false; // Tell background thread to wind down once queue is dry
				executor.shutdown();
				// However long the server takes for the chunks still queued: they are part of the load. Only a stopped load gives up.
				while (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
					if (!isExecutable()) {
						failed = true;
						log.warn("Load " + getName() + " was stopped: the last cells read are not written to Cube " + getCubeName() + ".");
						break;
					}
					log.info("Waiting for the OLAP server to write the last cells to Cube " + getCubeName());
				}
			} catch (InterruptedException e) {
				failed = true;
				Thread.currentThread().interrupt();
			} finally {
				this.running = false;
				flushScheduler.shutdownNow();
				executor.shutdownNow();
			}
		}

		public void add(IElement[] coordinates, Object value, boolean numeric, boolean consolidated) throws ComponentRuntimeException {
			if (coordinates == null || value == null) {
				return;
			}

			if (numeric && !consolidated) {
				// Optimization 1: Avoid .toString() if the value is already a primitive Number wrapper
				double doubleVal;
				if (value instanceof Number num) {
					doubleVal = num.doubleValue();
				} else {
					// Only fall back to string parsing if it's a raw String or custom object
					String strVal = value.toString();
					try {
						doubleVal = Double.parseDouble(strVal);
					} catch (NumberFormatException e) {
						logValidationFailure(coordinates, strVal);
						return;
					}
				}

				if (aggregate && doubleVal == 0.0) {
					return; // Only write a vector when not aggregating zeros
				}

				// Optimization 2: Fast bit check for Infinite/NaN instead of object method lookups
				if (Double.isInfinite(doubleVal) || Double.isNaN(doubleVal)) {
					logValidationFailure(coordinates, value.toString());
					return;
				}
			}

			addInternal(coordinates, value);
		}

		private void logValidationFailure(IElement[] coordinates, String valStr) {
			log.warn("Could not insert value " + valStr + " at path " + printCoordinates(coordinates) + " in cube " + getCubeName()
					+ ": Value must be numeric.");
		}

	}

	/**
	 * Default type createUnderDefault: the elements the load created, consolidated below their dimension's default element.
	 * {@link #loadConsolidations} adds those created since its last call (IDimension.addConsolidations: the rest of the
	 * structure stays). A load ends with it; a streaming load
	 * (autoflush) also calls it at every flush, as its end never comes: without that, the created elements stayed outside
	 * every total while the stream ran (Live, 2026-11-19). An element deleted since it was created is left out.
	 */
	protected class ConsoldiateDefaultHandler implements IConsolidationHandler {

		/** Per dimension: the default element's name and the elements created since the last write. */
		private final Map<String, String> defaultNames = new HashMap<>();
		private final Map<String, Set<String>> pending = new HashMap<>();

		@Override
		public synchronized void addElement(IDimension dim, IElement defaultElement, IElement newlyBuiltElement) {
			defaultNames.putIfAbsent(dim.getName(), defaultElement.getName());
			pending.computeIfAbsent(dim.getName(), name -> new LinkedHashSet<>()).add(newlyBuiltElement.getName());
		}

		public synchronized void loadConsolidations() throws ComponentRuntimeException {
			int count = 0;
			for (Map.Entry<String, Set<String>> entry : pending.entrySet()) {
				if (entry.getValue().isEmpty()) {
					continue;
				}
				IDimension dim = getConnection().getDatabase(false, true).getDimensionByName(entry.getKey());
				IElement defaultElement = dim != null ? dim.getElementByName(defaultNames.get(entry.getKey())) : null;
				if (defaultElement == null) {
					log.warn("Default element " + defaultNames.get(entry.getKey()) + " no longer in dimension " + entry.getKey() + ": " + entry.getValue().size()
							+ " new element(s) not consolidated");
					entry.getValue().clear();
					continue;
				}
				// added, not replaced: updateConsolidations replaces the dimension's whole structure on fluxolap (Palo: only that
				// of the parents given); called with just the default element's children it emptied every other consolidation of
				// the dimension (2026-11-19)
				Set<String> children = new HashSet<>();
				for (IElement child : defaultElement.getChildren()) {
					children.add(child.getName());
				}
				List<IConsolidation> consolidations = new ArrayList<>();
				for (String name : entry.getValue()) {
					IElement child = dim.getElementByName(name);
					// only an element without a parent: a dimension load that ran since it was created (a streaming load
					// consolidates up to autoflush seconds later) may have placed it already, below the default element's own
					// parent; a second link below the default element would count it twice in that parent's total
					if (child != null && child.getParentCount() == 0 && children.add(name)) {
						consolidations.add(dim.newConsolidation(defaultElement, child, 1.0));
					}
				}
				if (!consolidations.isEmpty()) {
					dim.addConsolidations(consolidations.toArray(new IConsolidation[consolidations.size()]));
					count += consolidations.size();
				}
				entry.getValue().clear();
			}
			if (count != 0) {
				log.info("New elements consolidated under default element " + defaultValue + ": " + count);
			}
		}

		public synchronized void clear() {
			pending.clear();
			defaultNames.clear();
		}
	}

	private static final Logger log = LogManager.getLogger(CubeLoad.class);
	/** Reloads of a changed dimension per chunk before its write fails (each reload handles one deleted element). */
	private static final int MAX_STALE_ELEMENT_RETRIES = 100;
	/** Coordinate lookups of new rows hold the read lock, a reload of a dimension another job changed the write lock. */
	private final ReentrantReadWriteLock dimensionRefresh = new ReentrantReadWriteLock();
	private SplashMode splashMode = SplashMode.SPLASH_NOSPLASHING;
	private LinkedHashMap<String, Integer> coordinateMap;
	private LinkedHashMap<String, Integer> coordinateToRowMap;
	private int bulkSize;
	private int autoFlush;
	private String cubeName;
	private boolean aggregate = false;
	private BigInteger cellsFilled;
	private int countCleared = 0;
	private CubeProcessorBuilder cubeProcessorBuilder = new CubeProcessorBuilder();
	private DefaultType defaultType;
	private String defaultValue;
	private boolean doDeactivateRules;
	private boolean useEventProcessor;
	private boolean useCompleteLocking;
	private List<IDimension> dimensionList = new ArrayList<IDimension>();
	private ConsoldiateDefaultHandler handler = new ConsoldiateDefaultHandler();
	private boolean failSave;

	public CubeLoad() {
		setConfigurator(new CubeConfigurator());
	}

	public CubeConfigurator getConfigurator() {
		return (CubeConfigurator) super.getConfigurator();
	}

	protected String getCubeName() {
		return failSave ? "__" + cubeName + "__" : cubeName;
	}

	/**
	 * maps the Names of the columns of the result set to dimensions
	 * 
	 * @param database the database, where the dimensions are stored
	 * @param meta     the MetaData describing the columns
	 * @return the Array of Dimensions
	 */
	private IDimension[] getDimensions(IDatabase database, Row meta) throws InitializationException {
		LinkedList<IDimension> dimensions = new LinkedList<IDimension>();
		if (meta.size() > 0) {
			coordinateToRowMap = new LinkedHashMap<String, Integer>();
			Collection<String> dimensionNames = getConfigurator().getDimensions().isEmpty() ? meta.getColumnNames().subList(0, meta.getColumnNames().size() - 1)
					: getConfigurator().getDimensions().values();
			for (String name : dimensionNames) {
				IDimension dim = null;
				IDimension[] dims = database.getDimensions();
				for (IDimension adim : dims) {
					if (adim.getName().equalsIgnoreCase(name)) {
						dim = adim;
						break;
					}
				}
				if (dim == null) {
					throw new InitializationException("Dimension " + name + " does not exist.");
				}
				if (!dimensions.contains(dim)) {
					dimensions.add(dim);
					coordinateToRowMap.put(dim.getName().toLowerCase(), meta.indexOf(meta.getColumn(name)));
				}
			}
		}
		return dimensions.toArray(new IDimension[dimensions.size()]);
	}

	private ICube addCube(IDatabase d, IDimension[] dims, String cubename) throws InitializationException {
		ICube c = null;
		// add new cube
		if (dims == null)
			throw new InitializationException("Dimensions needed for load not found in database.");
		else {
			log.info("Creating cube " + cubename);
			c = d.addCube(cubename, dims);
		}
		return c;
	}

	protected void buildCoordinateMap(ICube c, IDimension[] etldims) throws InitializationException {
		coordinateMap = new LinkedHashMap<String, Integer>();
		IDimension[] cubedims = c.getDimensions();
		// check for correct number of dimensions
		if (getMode().equals(Modes.DELETE)) {
			if (cubedims.length < etldims.length)
				throw new InitializationException("Number of Source Columns must not exceed number of Cube Dimensions!");
			if (etldims.length == 0)
				throw new InitializationException("At least one Source column necessary!");
		}
		for (int i = 0; i < cubedims.length; i++) {
			IDimension dim = cubedims[i];
			String dimName = dim.getName().toLowerCase();
			if (!getMode().equals(Modes.DELETE) || getMode().equals(Modes.DELETE) && coordinateToRowMap.get(dimName) != null) {
				// in case of delete, we don't need to get the elements there for the dimension that are not coming in the source ('*' will be used)
				dim.getElements();
				dimensionList.add(dim);
			}
			coordinateMap.put(dimName, i);
		}
		// check if dimensions match
		for (IDimension dim : etldims) {
			if (!coordinateMap.containsKey(dim.getName().toLowerCase()))
				throw new InitializationException(
						"Dimension " + dim.getName() + " is not part of existing cube " + c.getName() + ". Please use CREATE to recreate cube!");
		}
	}

	private void removeCube(IDatabase d, String cubeName) {
		ICube c = d.getCubeByName(getCubeName());
		// remove cube if present
		if (c != null) {
			log.info("Deleting cube " + c.getName());
			d.removeCube(c);
		}
	}

	/**
	 * Internal initialization
	 *
	 */
	/** The position of the cube's plan dimension (OLAP planning), or -1. */
	private int planDimIndex = -1;
	/** Plan elements whose slice this load cleared already: each is cleared once, when its first row comes. */
	private final Set<String> clearedPlanSlices = new HashSet<>();
	/** Clear a plan element's slice before loading it, instead of clearing the whole cube (modes CREATE and UPDATE). */
	private boolean clearPlanSlices;

	/** The position of the dimension of type plan among {@code dims}, or -1. */
	private static int planDimension(IDatabase d, IDimension[] dims) {
		for (int i = 0; i < dims.length; i++) {
			try {
				if (new DimensionMetadataUtil(d, dims[i].getName()).getDimensionType() == DimensionMetadataUtil.DimensionTypes.PLAN) {
					return i;
				}
			} catch (Exception e) {
				// no metadata: not a plan dimension
			}
		}
		return -1;
	}

	/**
	 * A cube with a plan dimension holds plan variants that users write (OLAP planning): a load must not drop them. It is never
	 * recreated, and CREATE and UPDATE clear only the slices of the plan elements the load brings, each when its first row
	 * comes ({@link #clearPlanSlice}); the fail-safe mode (a temporary cube swapped in) is off for it.
	 */
	private void protectPlans(IDatabase d, IDimension[] dims) throws InitializationException {
		planDimIndex = planDimension(d, dims);
		if (planDimIndex < 0) {
			return;
		}
		if (failSave) {
			log.warn("Cube " + cubeName + " has a plan dimension: the fail-safe mode is off, a swapped-in cube would drop the plan variants");
			failSave = false;
		}
		ICube existing = d.getCubeByName(cubeName);
		if (existing != null && existing.getDimensions().length != dims.length) {
			throw new InitializationException("Cube " + cubeName
					+ " has a plan dimension and its dimensions changed: it is not recreated, that would drop the plan variants. Delete it explicitly first.");
		}
		if (getMode().equals(Modes.CREATE) && existing != null) {
			log.info("Cube " + cubeName + " has a plan dimension: CREATE keeps the cube and clears only the plan elements this load brings");
			setMode(Modes.UPDATE);
		}
		clearPlanSlices = getMode().equals(Modes.UPDATE) || getMode().equals(Modes.CREATE);
	}

	/** Clears the slice of the row's plan element the first time it comes (see {@link #protectPlans}). */
	private void clearPlanSlice(ICube c, IElement[] coordinates) {
		if (!clearPlanSlices || coordinates == null || planDimIndex < 0 || planDimIndex >= coordinates.length || coordinates[planDimIndex] == null) {
			return;
		}
		IElement plan = coordinates[planDimIndex];
		if (clearedPlanSlices.add(plan.getName())) {
			IElement[][] area = new IElement[coordinates.length][];
			area[planDimIndex] = new IElement[] { plan };
			c.clearCells(area);
			log.info("Cube " + getCubeName() + ": plan element " + plan.getName() + " cleared before loading it; the other plan elements are kept");
		}
	}

	protected ICube initInternal(Row row) throws InitializationException {
		ICube c = null;
		try {
			IDatabase d = getConnection().getDatabase(false, true);
			IDimension[] dims = getDimensions(d, row);
			protectPlans(d, dims);
			if (failSave) {
				removeCube(d, getCubeName()); // remove any leftover temp cube
			}
			switch (getMode()) {
			case CREATE: {
				removeCube(d, getCubeName());
				c = addCube(d, dims, getCubeName());
				break;
			}
			case ADD:
			case UPDATE:
			case INSERT: {
				// get cube and create if not present
				c = d.getCubeByName(getCubeName());
				if (c != null) {
					if (c.getDimensions().length != dims.length) {
						log.warn("Number of Dimensions has changed. Using mode CREATE to recreate cube!");
						setMode(Modes.CREATE);
						return initInternal(row);
					}
				} else {
					c = addCube(d, dims, getCubeName());
				}
				break;
			}
			case DELETE: {
				// just get cube
				c = d.getCubeByName(getCubeName());
				if (c == null)
					throw new InitializationException("Cube does not exist.");
				break;
			}
			default: {
				getContext().fail(log, "Unsupported mode in load " + getName(), null);
			}
			}
			cellsFilled = c.getNumberOfFilledCells();
			if (planDimIndex >= 0) {
				planDimIndex = planDimension(d, c.getDimensions()); // the coordinates come in the cube's dimension order
			}
			buildCoordinateMap(c, dims);
			// clear cells if in mode update (a cube with a plan dimension: only the loaded plan elements, see protectPlans)
			if (getMode().equals(Modes.UPDATE) && cellsFilled.intValue() > 0 && !clearPlanSlices)
				c.clear();
		} catch (Exception e) {
			throw new InitializationException("Failed to initialize cube " + getCubeName() + ": " + Errors.describe(e), e);
		}
		return c;
	}

	/** The elements of one source row, or null when a value resolves to none: called once per row, it also counts the row for that value. */
	protected static IElement[] getCoordinateElements(Row row) {
		// row.getColumns(DimensionNode.class) rebuilds a fresh filtered list by
		// scanning every column of the row -- called once per source row from
		// exportData's main loop, so doing that scan again for every single index
		// j (only to keep the j-th entry and discard the rest) made this whole
		// method O(dimensions^2) instead of O(dimensions). dimensionRow (the only
		// caller's argument) is built once, before that loop, and never changes
		// shape across iterations, so computing this list once here is exactly
		// equivalent -- just without the redundant O(dimensions) rescans.
		// Confirmed live as the dominant cost of a real cube load: this method
		// alone accounted for the large majority of one load's total CPU time.
		List<DimensionNode> dimensionNodes = row.getColumns(DimensionNode.class);
		int size = dimensionNodes.size();
		IElement[] elements = new IElement[size];
		boolean allFound = true;
		for (int j = 0; j < size; j++) {
			elements[j] = dimensionNodes.get(j).getValue();
			if (elements[j] == null) {
				dimensionNodes.get(j).countUnresolved();
				allFound = false;
			}
		}
		if (allFound)
			return elements;
		else
			return null;
	}

	protected String getValue(Row row, Modes mode, boolean numeric) {
		if (numeric) {
			if (mode.equals(Modes.DELETE))
				return "0";
			else {
				Object value = row.getColumn(row.size() - 1).getValue();
				if (value instanceof Number) {
					return value.toString();
				} else {
					return value == null ? "0" : TypeConversionUtil.convertToNumericString(value.toString());
				}
			}
		} else {
			if (mode.equals(Modes.DELETE))
				return "";
			else {
				String value = row.getColumn(row.size() - 1).getValueAsString();
				return value;
			}
		}
	}

	protected boolean isNumericCell(IElement[] coordinates) {
		if (coordinates == null)
			return false;
		for (IElement e : coordinates)
			if (e.getType() == ElementType.ELEMENT_STRING) {
				return false;
			}
		return true;
	}

	protected boolean isConsolidatedCell(IElement[] coordinates) {
		if (coordinates == null)
			return false;
		for (IElement e : coordinates)
			if (e == null || e.getChildCount() > 0) {
				return true;
			}
		return false;
	}

	protected int getFirstConsolidatedIndex(IElement[] coordinates) {
		for (int i = 0; i < coordinates.length; i++) {
			if (coordinates[i] == null || coordinates[i].getChildCount() > 0) {
				return i;
			}
		}
		return -1;
	}

	private void clearConsolidatedCell(ICube c, IElement[] coordinates) {
		IElement[][] area = new IElement[coordinates.length][];
		int index = 0;
		for (IElement coord : coordinates) {
			IElement[] elements = { coord };
			if (coord != null) {
				area[index] = elements;
			}
			index++;
		}
		try {
			c.clearCells(area);
		} catch (Exception ex) {
			log.warn("Failed to delete cell in Cube " + getCubeName() + ": " + Errors.describe(ex), Errors.internal(ex));
		}
		countCleared++;
	}

	protected boolean exportData(ICube c, IProcessor processor, Modes mode, Map<String, DimensionNode> dimensionNodeLookup) throws ComponentRuntimeException {
		// do we have to persist for a drillthrough?
		long coordinateTime = 0;
		long rowsRead = 0;
		long rowsUnresolved = 0;
		boolean failed = false;

		Row row = processor.next();
		if (row != null) {
			// build dimension Row, which holds columns in order of the dimensions of the cube
			Row dimensionRow = new Row();
			for (String coordinate : coordinateMap.keySet()) {
				// For Deletion columns may be missing in the source. The whole cube slice will be cleared in this case
				if (!(getMode().equals(Modes.DELETE) && coordinateToRowMap.get(coordinate) == null)) {
					IColumn column = dimensionNodeLookup.values().stream().filter(n -> n.getDimension().getName().toLowerCase().equals(coordinate)).findFirst()
							.get();
					dimensionRow.addColumn(column);
				}
			}
			BulkAggregator aggregator = new BulkAggregator(c, bulkSize, autoFlush, dimensionNodeLookup.values());
			try {
				while ((row != null) && (isExecutable())) {
					long start = System.currentTimeMillis();
					IElement[] coordinates;
					dimensionRefresh.readLock().lock();
					try {
						coordinates = getCoordinateElements(dimensionRow);
					} finally {
						dimensionRefresh.readLock().unlock();
					}
					coordinateTime += System.currentTimeMillis() - start;
					rowsRead++;
					if (coordinates == null) { // an unknown element: counted per value, summed up after the loop
						rowsUnresolved++;
						if (DefaultType.ERROR.equals(defaultType)) { // logged by the dimension's node
							getContext().getState().fail("Rows not written to Cube " + getCubeName() + ": an element is not in its dimension");
						}
						row = processor.next();
						continue;
					}
					clearPlanSlice(c, coordinates);
					boolean numeric = isNumericCell(coordinates);
					boolean consolidated = isConsolidatedCell(coordinates);

					if (splashMode == SplashMode.SPLASH_NOSPLASHING && numeric && consolidated) {
						int index = getFirstConsolidatedIndex(coordinates);
						log.warn("Could not write cube cell: Element " + coordinates[index].getName() + " in dimension "
								+ dimensionRow.getColumn(index).getName() + " is consolidated and Splashing is disabled.");
					} else if (mode.equals(Modes.DELETE) && (dimensionList.size() < coordinateMap.size() || consolidated)) {
						if (dimensionList.size() < coordinateMap.size()) { // expand to full coordinates including null values.
							IElement[] fullCoordinates = new IElement[coordinateMap.size()];
							for (int i = 0; i < dimensionList.size(); i++) {
								IDimension dim = dimensionList.get(i);
								fullCoordinates[coordinateMap.get(dim.getName().toLowerCase())] = coordinates[i];
							}
							coordinates = fullCoordinates;
						}
						clearConsolidatedCell(c, coordinates);
					} else {
						String value = getValue(row, mode, numeric);
						aggregator.add(coordinates, value, numeric, consolidated);
					}
					row = processor.next();
				}
			} finally {
				aggregator.close();
				failed = aggregator.isFailed();
				log.debug("Coordinate resulution took ms: " + coordinateTime);
				if (log.isDebugEnabled()) {
					for (DimensionNode dimNode : dimensionNodeLookup.values()) {
						DimensionNode.LruCache<?> elementCache = dimNode.getElementCache();
						if (elementCache == null) {
							continue;
						}
						long hits = elementCache.getHits();
						long misses = elementCache.getMisses();
						long total = hits + misses;
						if (total > 0) {
							log.debug("Dimension '" + dimNode.getDimension().getName() + "' element cache: " + hits + " hits, " + misses + " misses ("
									+ String.format("%.1f", 100.0 * hits / total) + "% hit rate, cached=" + elementCache.size() + ")");
						}
					}
				}
				if (countCleared > 0) {
					log.info("Consolidated cells cleared in Cube: " + countCleared);
				}
				if (rowsUnresolved > 0) {
					log.warn(unresolvedSummary(getCubeName(), rowsUnresolved, rowsRead, dimensionNodeLookup.values()));
				}
			}
		}
		if (failSave) {// error save load mode. we only swap to temp cube if no error happened.
			IDatabase d = getDatabase();
			StateManager.getInstance().flushLog(); // errors reach the execution's state with its log, which is written in batches
			if (!failed && getContext().isExecutable()) {
				ICube origCube = d.getCubeByName(cubeName);
				// remove orig cube if present
				IRule[] rules = null;
				if (origCube != null) {
					// the rules are kept across the cube swap below, where the backend has rules at all
					if (origCube.supports(JocCapability.RULES)) {
						rules = origCube.getRules();
					}
					d.removeCube(origCube);
				}
				d.renameCube(c.getName(), cubeName);
				log.info("Replaced cube " + cubeName + " with loaded data.");
				if (rules != null) {// re-add rules if there where any
					for (IRule r : rules) {
						c.addRule(r.getDefinition(), r.isActive(), r.getExternalIdentifier(), r.getComment());
					}
				}
			} else {
				log.info("Errors occured. No modification on original target cube done.");
				d.removeCube(c);
				return false;
			}
		}
		return true;
	}

	/** At most this many values per dimension are named in {@link #unresolvedSummary}, the most frequent first. */
	static final int UNRESOLVED_VALUES_NAMED = 20;

	/**
	 * The one warning of a load about its rows that were not written because a value is not an element of its
	 * dimension: how many rows of how many, and per dimension the values with their row counts, the most frequent first.
	 * The log names each value only once per execution, without a count; this message is what tells how much data is
	 * missing. A row with two unknown values counts in both dimensions.
	 */
	static String unresolvedSummary(String cube, long rowsUnresolved, long rowsRead, Collection<DimensionNode> dimensions) {
		StringBuilder message = new StringBuilder("Rows not written to Cube ").append(cube).append(": ").append(rowsUnresolved).append(" of ")
				.append(rowsRead).append(", their element is not in the dimension.");
		for (DimensionNode node : dimensions) {
			Map<String, Long> unresolved = node.getUnresolved();
			if (unresolved.isEmpty()) {
				continue;
			}
			List<Map.Entry<String, Long>> values = new ArrayList<>(unresolved.entrySet());
			values.sort(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
			long rows = values.stream().mapToLong(Map.Entry::getValue).sum();
			message.append(" Dimension ").append(node.getDimension().getName()).append(" (").append(rows).append(rows == 1 ? " row, " : " rows, ").append(values.size())
					.append(values.size() == 1 ? " value): " : " values): ");
			message.append(values.stream().limit(UNRESOLVED_VALUES_NAMED).map(e -> (e.getKey().isEmpty() ? "(empty)" : e.getKey()) + " " + e.getValue())
					.collect(Collectors.joining(", ")));
			if (values.size() > UNRESOLVED_VALUES_NAMED) {
				message.append(", … (").append(values.size() - UNRESOLVED_VALUES_NAMED).append(" more)");
			}
			message.append('.');
		}
		return message.toString();
	}

	protected IProcessor applyDimensionAliases(IProcessor processor) throws ComponentRuntimeException {
		if (!getConfigurator().getDimensions().isEmpty()) {
			AliasMap map = new AliasMap();
			Map<String, String> dimMap = getConfigurator().getDimensions();
			for (String input : dimMap.keySet()) {
				IColumn c = processor.current().getColumn(input);
				if (c != null) {
					AliasMapElement me = new AliasMapElement(dimMap.get(input), processor.current().indexOf(c) + 1);
					map.map(me);
				} else {
					log.warn("Column " + input + " does not exist in source. Dimension mapping is ignored.");
				}
			}
			return initProcessor(new AliasProcessor(processor, map), Facets.HIDDEN);
		} else {
			return processor;
		}
	}

	private void cleanUp() {
		handler.clear();
	}

	public void executeLoad() {
		log.info("Starting load " + getName() + " of Cube " + getCubeName());
		int lockId = -1;
		ICube c = null;
		ArrayList<IRule> deactivatedRules = new ArrayList<IRule>();

		try {
			IProcessor rows = getProcessor();
			if (rows.current() == null) {
				log.info("No data loaded to cube " + getCubeName() + ". Source " + getCubeName() + " is empty.");
				return;
			}
			rows = applyDimensionAliases(rows);
			c = initInternal(rows.current());

			Map<String, DimensionNode> dimensionNodeLookup = new LinkedHashMap<>();
			for (String dimName : coordinateMap.keySet()) {
				Integer dimPos = coordinateMap.get(dimName);
				Integer colPos = coordinateToRowMap.get(dimName);
				if (colPos == null) { // mode DELETE: not in the source, all its elements are meant
					continue;
				}
				String colName = rows.current().getColumn(colPos).getName();
				DimensionNode dimNode = new DimensionNode(colName, colPos, c.getDimensions()[dimPos], defaultType, defaultValue, handler, log);
				dimensionNodeLookup.put(colName.toLowerCase(), dimNode);
			}

			IProcessor elementProcessor = cubeProcessorBuilder.getProcessor(rows, getDatabaseName(), cubeName, getMode(), failSave, getMode(),
					dimensionNodeLookup);

			if (doDeactivateRules)
				deactivatedRules = deactivateRules(c);

			// lock if the cube if needed
			if (useCompleteLocking == true) {
				// this should change the lockId
				lockId = tryToLock(c);
			}

			if (exportData(c, elementProcessor, getMode(), dimensionNodeLookup)) {

				// try to unlock the cube, only works when lockId does not equals -1
				lockId = tryToUnlock(lockId, c);

				// consolidate the new element under the default element (if needed)
				handler.loadConsolidations();

				// reactivate rules after cube load
				ArrayList<IRule> toActivate = deactivatedRules;
				deactivatedRules = new ArrayList<IRule>();
				reactivateRules(c, toActivate);

				// No-op on legacy Palo; on backends whose cell storage benefits from
				// it, folds this cube's newly-written cells into their compressed
				// storage now that the load is finished -- see ICube.compact()'s doc
				// comment for why this is never triggered automatically by the write
				// path itself.
				c.compact();
				try {
					log.info("Finished load " + getName() + " of Cube " + cubeName + ". Filled cells changed from " + cellsFilled + " to "
							+ c.getNumberOfFilledCells());
				} catch (Exception e) {
					log.info("Filled cells changed from " + cellsFilled + " to " + c.getNumberOfFilledCells());
					throw e;
				}
			}
			cleanUp();
		} catch (Exception e) {
			getContext().fail(log, "Cannot import Data into Cube " + getCubeName() + ": " + e.getMessage(), e);
			log.debug("", e);
		} finally {
			// try to again to unlock the cube, only works when lockId does not equals -1
			// this important in case an exception occured after locking and before unlocking
			if (c != null) {
				tryToUnlock(lockId, c);
				try { // after a failure too: the rules belong to the cube, not to this load
					reactivateRules(c, deactivatedRules);
				} catch (Exception e) {
					getContext().fail(log, "Rules of cube " + getCubeName() + " are still deactivated: " + Errors.describe(e), Errors.internal(e));
				}
			}
		}
	}

	/**
	 * @param c
	 * @return
	 */
	private int tryToLock(ICube c) {
		log.info("Locking cube " + getCubeName() + " for write access.");
		int lockId = -1;
		try {
			lockId = c.lockComplete();
		} catch (Exception e) {
			getContext().fail(log, "Error while trying to lock the cube: " + Errors.describe(e), Errors.internal(e));
		}
		return lockId;
	}

	/**
	 * @param lockId
	 * @param c
	 * @return
	 */
	private int tryToUnlock(int lockId, ICube c) {
		if (lockId != -1) {
			log.info("Releasing lock for cube " + getCubeName() + ".");
			try {
				c.commitLock(lockId);
			} catch (Exception e) {
				getContext().fail(log, "Error while trying to commit the cube and free it's lock:" + Errors.describe(e), Errors.internal(e));
			}
		}
		return -1;// always
	}

	/**
	 * needs properties: connection, database, root, mode
	 */
	public void init() throws InitializationException {
		try {
			super.init();
			switch (getConfigurator().getSplashMode()) {
			case DEFAULT:
				splashMode = SplashMode.SPLASH_DEFAULT;
				break;
			case ADD:
				splashMode = SplashMode.SPLASH_ADD;
				break;
			case SET:
				splashMode = SplashMode.SPLASH_SET;
				break;
			case DISABLED:
				splashMode = SplashMode.SPLASH_NOSPLASHING;
				break;
			default:
				splashMode = SplashMode.SPLASH_DEFAULT;
			}
			bulkSize = getConfigurator().getBulkSize();
			autoFlush = getConfigurator().getAutoFlush();
			cubeName = getConfigurator().getCubeName();
			aggregate = !(getMode().equals(Modes.INSERT) || getMode().equals(Modes.DELETE));
			if ((splashMode.equals(SplashMode.SPLASH_SET) || splashMode.equals(SplashMode.SPLASH_ADD)) && aggregate)
				throw new InitializationException(
						"SplashMode " + (splashMode.equals(SplashMode.SPLASH_SET) ? "Set" : "Add") + " can only be used with Mode INSERT or DELETE");

			defaultType = getConfigurator().getDefaultType();
			defaultValue = getConfigurator().getDefaultValue();

			cubeProcessorBuilder.init(getConfigurator().getDrillthroughDescription());

			if (getConfigurator().getDrillthroughDescription() != null) {
				if (splashMode != SplashMode.SPLASH_NOSPLASHING)
					throw new InitializationException("Cube Load with Drillthrough should only be used with SplashMode DISABLED.");
			}

			doDeactivateRules = getConfigurator().getDeactivateRules();
			useEventProcessor = getConfigurator().useEventProcessor();
			useCompleteLocking = getConfigurator().getCompleteLocking();

			if (getConfigurator().getDrillthroughDescription() != null && !getConfigurator().getDrillthroughDescription().connection.getLocator().isRoot()) { // do not register internal connections
				getManager(ITypes.Connections).add(getConfigurator().getDrillthroughDescription().connection);
			}

			failSave = getConfigurator().isFailSave();
			if (failSave && !Arrays.asList(Modes.CREATE, Modes.UPDATE).contains(getMode())) {
				throw new Exception("FailSave loading is only supported for modes CREATE and UPDATE.");
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}
}
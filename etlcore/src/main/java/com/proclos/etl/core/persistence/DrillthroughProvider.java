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

package com.proclos.etl.core.persistence;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ListProcessorsProvider;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.UnionProcessor;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class DrillthroughProvider {

	private static final Logger log = LogManager.getLogger(DrillthroughProvider.class);

	public final Integer TIMEOUT = 60;

	private class ShardingProcessor extends Processor {

		private IElement shardingElement;
		private String shardingDimension;
		private Row row;

		public ShardingProcessor(IElement shardingElement, IProcessor drillthrough, String shardingDimension) {
			setSourceProcessor(drillthrough);
			this.shardingElement = shardingElement;
			this.shardingDimension = shardingDimension;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			return getSourceProcessor().next() != null;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			IColumn shardingColumn = new Column(shardingDimension);
			shardingColumn.setValue(shardingElement.getName());
			row = new Row();
			row.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(shardingDimension, shardingColumn));
			for (IColumn c : getSourceProcessor().current().getColumns()) {
				row.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c));
			}
		}

		@Override
		protected void cleanUp() {
		}

	}

	private class DrillthroughInfo {
		private List<String> names = new ArrayList<>();
		private List<String> values = new ArrayList<>();
		private List<Integer> lengths = new ArrayList<>();
		private boolean valid = true;
		private String sourceIdAttribute = "ID";

		private Set<String> getBaseElementNames(Iterable<IElement> elements, boolean idDim) {
			Set<String> result = new HashSet<>();
			for (IElement e : getBaseElements(elements)) {
				result.add(idDim ? String.valueOf(e.getId()) : e.getName());
			}
			return result;
		}

		public void addDrillthroughElementsForDimension(IDimension w, IElement[] selected, Map<String, IDimension> localDims, boolean idDim) {
			if (localDims != null && !localDims.containsKey(w.getName())) {
				return; // ignore central only dimensions
			}
			try {
				IDimension paloDimension = localDims == null ? w : localDims.get(w.getName());
				IAttribute idAttr = localDims == null ? null : w.getAttributeByName(sourceIdAttribute);
				IElement[] rootElements = paloDimension.getRootElements();
				if (selected != null && !(rootElements.length == 1 && selected.length == 1 && rootElements[0].getName().equals(selected[0].getName()))) { // no restriction needed or if we are single root element. return all
					Set<String> allNameSet = getBaseElementNames(Arrays.asList(rootElements), idDim);
					int total = allNameSet.size();
					List<IElement> requested = new ArrayList<>(selected.length);
					for (IElement e : selected) {
						requested.add(resolve(paloDimension, e, idAttr));
					}
					Set<String> nameSet = getBaseElementNames(requested, idDim);
					if (nameSet.size() == 0) {
						throw new ComponentRuntimeException("Element not present in shard."); // force invalid
					} else if (nameSet.size() == allNameSet.size()) {
						return; // all elements requested - no condition
					} else if (nameSet.size() > total * 0.66) {
						allNameSet.removeAll(nameSet);
						nameSet = allNameSet; // complement
						lengths.add(-nameSet.size());
					} else {
						lengths.add(nameSet.size());
					}
					values.addAll(nameSet);
					names.add(w.getName());
				}
			} catch (ComponentRuntimeException e) {
				valid = false;
			}
		}

		public int[] getLenghtAsInt() {
			int[] lengthAsInt = new int[lengths.size()];
			for (int i = 0; i < lengths.size(); i++) {
				lengthAsInt[i] = lengths.get(i);
			}
			return lengthAsInt;
		}

		public String[] getNames() {
			return names.toArray(new String[names.size()]);
		}

		public String[] getValues() {
			return values.toArray(new String[values.size()]);
		}

		public boolean isValid() {
			return valid;
		}

		public void setSourceIdAttribute(String sourceIdAttribute) {
			this.sourceIdAttribute = sourceIdAttribute;
		}
	}

	public enum DrillthroughStatusCode {
		RUNNING, OK, WARN, ERROR
	}

	public class DrillthroughStatus {
		private DrillthroughStatusCode code = DrillthroughStatusCode.RUNNING;
		private String message;
		private Future<IProcessor> processor;

		public DrillthroughStatusCode getCode() {
			return code;
		}

		public void setCode(DrillthroughStatusCode code) {
			this.code = code;
		}

		public String getMessage() {
			return message;
		}

		public void setMessage(String message) {
			this.message = message;
		}

		public Future<IProcessor> getProcessor() {
			return processor;
		}

		public void setProcessor(Future<IProcessor> processor) {
			this.processor = processor;
		}
	}

	private class Ids2NameDrillthroughProcessor extends Processor {

		private Map<String, IDimension> dimensions = new HashMap<>();
		private Map<String, String> mapping;
		private Row row;

		public Ids2NameDrillthroughProcessor(IProcessor processor, IDimension[] dimensions, Map<String, String> mapping) {
			setSourceProcessor(processor);
			for (IDimension d : dimensions) {
				this.dimensions.put(d.getName(), d);
			}
			this.mapping = mapping;
		}

		/**
		 * What to do with one source column, worked out once instead of per cell: its target column, and for a column of a
		 * dimension with a mapping the dimension, whether the element name is wanted and otherwise the attribute.
		 */
		private final class ColumnPlan {
			private final IColumn target;
			private final IDimension dim; // null: the value is copied as it is
			private final boolean name;
			private final IAttribute attribute; // with !name; null: the value is copied as it is

			private ColumnPlan(IColumn source) {
				target = row.getColumn(source.getName());
				IDimension d = dimensions.get(source.getName().trim());
				String mapped = null;
				if (d != null && mapping != null) {
					mapped = mapping.get(d.getName());
					if (mapped == null && mapping.containsKey("*")) { // special case wildcard mapping
						mapped = mapping.get("*");
					}
				}
				boolean asName = mapped != null && NamingUtil.getElementnameElement().equals(mapped);
				IAttribute a = null;
				if (mapped != null && !asName) { // consider as attribute
					try {
						a = d.getAttributeByName(mapped);
					} catch (Exception e) {
						a = null;
					}
				}
				dim = asName || a != null ? d : null;
				name = asName;
				attribute = a;
			}
		}

		private Row plannedFor;
		private ColumnPlan[] plans;

		private IElement getElement(IColumn c, IDimension d) {
			if (Integer.class.equals(c.getValueType())) {
				Object v = c.getValue();
				if (v instanceof Integer || v instanceof Long || v instanceof Short) { // the id itself, without a round trip through text
					return d.getElementById(((Number) v).intValue());
				}
				return d.getElementById(Integer.parseInt(c.getValueAsString()));
			} else {
				return d.getElementByName(c.getValueAsString());
			}
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			Row sourceRow = getSourceProcessor().next();
			if (sourceRow != null) {
				if (sourceRow != plannedFor || plans.length != sourceRow.size()) {
					plans = new ColumnPlan[sourceRow.size()];
					for (int i = 0; i < plans.length; i++) {
						plans[i] = new ColumnPlan(sourceRow.getColumn(i));
					}
					plannedFor = sourceRow;
				}
				for (int i = 0; i < plans.length; i++) {
					IColumn c = sourceRow.getColumn(i);
					ColumnPlan plan = plans[i];
					boolean done = false;
					if (plan.dim != null) {
						try {
							IElement element = getElement(c, plan.dim);
							if (element != null) {
								if (plan.name) {
									plan.target.setValue(element.getName());
								} else {
									Object value = plan.attribute.evaluate(element, false);
									String result = (value != null && !value.toString().isEmpty()) ? element.getName() + " [" + value.toString() + "]"
											: element.getName();
									plan.target.setValue(result);
								}
								done = true;
							}
						} catch (Exception e) {
							done = false;
						}
					}
					if (!done) {
						plan.target.setValue(c.getValue());
					}
				}
				return true;
			}
			return false;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			row = getSourceProcessor().current().clone();
			// value type correction
			for (IColumn c : row.getColumns()) {
				IDimension dim = dimensions.get(c.getName().trim());
				if (dim != null && mapping != null && (mapping.containsKey(dim.getName()) || mapping.containsKey("*"))) {
					c.setValueType(String.class);
				}
			}
		}

		@Override
		protected void cleanUp() {
			dimensions.clear();
		}

	}

	private IConnection connection;
	private DrillthroughStatus status = new DrillthroughStatus();
	private Map<String, String> mapping;
	private Integer timeout = TIMEOUT;
	private boolean allShardsRequired = false;
	private DistributedDrillthroughDescriptor distributedDrillthroughDescriptor;

	public DrillthroughProvider(IConnection connection, Map<String, String> mapping) {
		this.connection = connection;
		this.mapping = mapping;
	}

	private IElement resolve(IDimension localDimension, IElement element, IAttribute idAttr) throws ComponentRuntimeException {
		if (idAttr != null) {
			String id = idAttr.evaluate(element, true).toString();
			IElement localElement = localDimension.getElementByName(id);
			return localElement;
		} else {
			return localDimension.getElementByName(element.getName());
		}
	}

	private Map<String, Class<?>> getDimensionsTypes(IStore store) {
		Map<String, Class<?>> result = new HashMap<String, Class<?>>();
		try (IProcessor processor = store.getProcessor(1)) {
			Row row = processor.current();
			for (IColumn c : row.getColumns()) {
				result.put(c.getName(), c.getValueType());
			}
		} catch (Exception e) {
			log.debug("Column types of the store not read: " + Errors.describe(e));
		}
		return result;
	}

	private DrillthroughInfo calculateInfo(DrillthroughInfo info, Map<String, Class<?>> dimTypes, Map<String, IDimension> localDims, IDimension[] globalDims,
			IElement[][] elements) {
		for (int i = 0; i < globalDims.length && info.valid; i++) {
			IDimension w = globalDims[i];
			boolean isIdDim = Integer.class.equals(dimTypes.get(w.getName()));
			info.addDrillthroughElementsForDimension(w, elements[i], localDims, isIdDim);
		}
		return info;
	}

	/**
	 * The elements without children at or below the given ones (null: none), each once. Every element is visited once, not
	 * once per path: where elements have several parents, there are many more paths than elements.
	 */
	static Set<IElement> getBaseElements(Iterable<IElement> elements) {
		Set<IElement> result = new HashSet<>();
		Set<IElement> seen = new HashSet<>();
		Deque<IElement> open = new ArrayDeque<>();
		for (IElement e : elements) {
			if (e != null && seen.add(e)) {
				open.push(e);
			}
		}
		while (!open.isEmpty()) {
			IElement element = open.pop();
			if (element.getChildCount() == 0) {
				result.add(element);
			} else {
				for (IElement c : element.getChildren()) {
					if (seen.add(c)) {
						open.push(c);
					}
				}
			}
		}
		return result;
	}

	protected Set<IElement> getLeaves(IDimension dimension, IElement element) {
		Set<IElement> result = new HashSet<>();
		for (IElement e : dimension.getDescendants(element, true)) {
			if (e.getChildCount() == 0) { // is an end element and contains sharding information
				result.add(e);
			}
		}
		return result;
	}

	public List<IElement> calculateShardingElements(String shardingDimension, IDimension[] globalDimensions, IElement[][] elements) throws ComponentRuntimeException {
		Set<IElement> shards = new HashSet<>();
		for (int i = 0; i < globalDimensions.length; i++) {
			if (globalDimensions[i].getName().equalsIgnoreCase(shardingDimension)) { // first look in rows
				if (elements[i] != null) {
					for (IElement element : elements[i]) {
						shards.addAll(getLeaves(globalDimensions[i], element));
					}
				} else {
					for (IElement element : globalDimensions[i].getRootElements()) {
						shards.addAll(getLeaves(globalDimensions[i], element));
					}
				}
			}
		}
		if (shards.isEmpty()) {
			throw new ComponentRuntimeException("Sharding dimension " + shardingDimension + " not found in available dimensions.");
		}
		List<IElement> orderedShards = shards.stream().sorted(Comparator.comparing(e -> -e.getPosition())).collect(Collectors.toList()); // sort reverse order by using negative position info
		return orderedShards;
	}

	protected DistributedDrillthroughDescriptor getDistributedDescriptor(IStore drillthroughStore) throws ComponentRuntimeException {
		if (distributedDrillthroughDescriptor == null && Boolean.TRUE.equals(drillthroughStore.getDistributed())) {
			distributedDrillthroughDescriptor = new DistributedDrillthroughDescriptor();
			distributedDrillthroughDescriptor.fromXMLString(drillthroughStore.getSqlQuery());
		}
		return distributedDrillthroughDescriptor;
	}

	/**
	 * The columns a distributed drill-through returns: the sharding dimension first, then the columns of the first
	 * shard store that can be read (all shards share one layout). Used for an empty result, when the filter selects
	 * no elements. Empty if no shard store can be read.
	 */
	public Map<String, Class<?>> getDistributedColumnTypes(IStore drillthroughStore, IDimension[] dimensions) throws ComponentRuntimeException {
		Map<String, Class<?>> result = new LinkedHashMap<>();
		DistributedDrillthroughDescriptor d = getDistributedDescriptor(drillthroughStore);
		if (d == null) {
			return result;
		}
		IAttribute sourceIdAttr = new Attribute(d.getSourceIdAttribute(), IElement.ElementType.ELEMENT_STRING);
		for (IElement shard : calculateShardingElements(d.getShardingDimension(), dimensions, new IElement[dimensions.length][])) {
			Object key = shard.getAttributeValue(sourceIdAttr);
			IStore store = key == null ? null : DatastoreManager.getInstance().get(key.toString());
			if (store != null) {
				try (IProcessor processor = store.getProcessor(1)) {
					Map<String, Class<?>> columns = new LinkedHashMap<>();
					columns.put(d.getShardingDimension(), String.class);
					for (IColumn c : processor.current().getColumns()) {
						columns.put(c.getName(), c.getValueType());
					}
					return columns;
				} catch (Exception e) {
					log.debug("Column types of shard " + shard.getName() + " not read: " + Errors.describe(e));
				}
			}
		}
		return result;
	}

	private Future<IProcessor> executeDistributed(IStore drillthroughStore, IDimension[] dimensions, IElement[][] elements, Integer sampleSize) {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(getTimeout()); // one for the request, not one per shard
		ExecutorService service = null;
		List<IProcessor> processors = new ArrayList<>();
		try {
			DistributedDrillthroughDescriptor d = getDistributedDescriptor(drillthroughStore);
			String sourceIdAttribute = d.getSourceIdAttribute();
			List<Future<IProcessor>> futures = new ArrayList<>();
			List<String> names = new ArrayList<>(); // the shards of the futures
			Map<String, Map<String, IDimension>> shardDimLookup = new HashMap<>();
			Map<String, Map<String, Class<?>>> shardDimTypes = new HashMap<>();
			List<IElement> shardingElements = calculateShardingElements(d.getShardingDimension(), dimensions, elements);
			service = Executor.getIoPool();
			IAttribute sourceIdAttr = new Attribute(sourceIdAttribute, IElement.ElementType.ELEMENT_STRING);
			for (IElement shard : shardingElements) {
				Object key = shard.getAttributeValue(sourceIdAttr);
				if (key != null) {
					log.debug("Drill-through shard " + shard.getName());
					IStore store = DatastoreManager.getInstance().get(key.toString());
					if (store != null) {
						String[] keyParts = key.toString().split("\\.");
						String olapDB = keyParts[0];
						String cubeName = keyParts[1];
						IDatabase localDB = connection.getDatabaseByName(olapDB);
						if (localDB != null) {
							ICube localCube = localDB.getCubeByName(cubeName);
							if (localCube != null) {
								Map<String, Class<?>> dimTypes = getDimensionsTypes(store);
								IDimension[] cubeDims = localCube.getDimensions();
								Map<String, IDimension> localDimLookup = new HashMap<>();
								for (IDimension dim : cubeDims) {
									localDimLookup.put(dim.getName(), dim);
								}
								DrillthroughInfo info = new DrillthroughInfo();
								info.setSourceIdAttribute(sourceIdAttribute);
								calculateInfo(info, dimTypes, localDimLookup, dimensions, elements);
								if (info.isValid()) {
									shardDimLookup.put(shard.getName(), localDimLookup);
									shardDimTypes.put(shard.getName(), dimTypes);
									Future<IProcessor> future = service.submit(() -> {
										IProcessor p = store.getFilteredProcessor(info.getNames(), info.getValues(), info.getLenghtAsInt(), sampleSize);
										IComponent initializer = p.getSourceProcessor().getOwner();
										p = initializer.initProcessor(new ShardingProcessor(shard, p, d.getShardingDimension()), Facets.CONNECTION);
										if (mapping != null) {
											p = initializer.initProcessor(new Ids2NameDrillthroughProcessor(p, cubeDims, mapping), Facets.CONNECTION);
										}
										return p;
									});
									futures.add(future);
									names.add(shard.getName());
								}
							}
						}

					}
				}
			}
			Future<IProcessor> result = service.submit(() -> { // wait for processors to complete and calculate union
				List<Future<IProcessor>> notTaken = new ArrayList<>(futures);
				try {
					List<String> missing = new ArrayList<>();
					for (int i = 0; i < futures.size(); i++) {
						Future<IProcessor> f = futures.get(i);
						try {
							// a shard that is ready is taken also after the deadline
							IProcessor p = f.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
							processors.add(p); // init Sharding processor with connection of source processor
							notTaken.remove(f);
						} catch (TimeoutException e) {
							missing.add(names.get(i));
						} catch (Exception e) {
							throw new ComponentRuntimeException("Failed to init shard processor: " + Errors.describe(e), e);
						}
					}
					if (!missing.isEmpty() && allShardsRequired) {
						throw new ComponentRuntimeException("not ready within " + getTimeout() + " s: " + String.join(", ", missing));
					}
					if (!processors.isEmpty()) {
						IProcessor processor = UnionProcessor.getInstance(new ListProcessorsProvider(processors));
						processor.setLastRow(sampleSize);
						processor.initialize();
						if (!missing.isEmpty()) {
							status.setCode(DrillthroughStatusCode.WARN);
							status.setMessage("Timeout reading shard processor. Data is missing of: " + String.join(", ", missing));
						} else {
							status.setCode(DrillthroughStatusCode.OK);
						}
						return processor;
					} else {
						status.setCode(DrillthroughStatusCode.ERROR);
						status.setMessage("No shards available.");
					}
				} catch (Exception e) {
					status.setCode(DrillthroughStatusCode.ERROR);
					status.setMessage("Failed to execute distributed drillthrough: " + e.getMessage());
					processors.stream().forEach(p -> p.close());// force closing of processors in case something went wrong
				} finally {
					notTaken.forEach(DrillthroughProvider::closeWhenReady); // too late, or after a shard that failed
				}
				return null;
			});
			return result;
		} catch (Exception e) {
			log.warn("Distributed drill-through failed: " + Errors.describe(e), e);
			status.setCode(DrillthroughStatusCode.ERROR);
			status.setMessage("Failed to execute distributed drillthrough: " + Errors.describe(e));
			return null;
		}
	}

	/** Closes a result nobody waits for any more as soon as it is there, with its database connection. */
	private static void closeWhenReady(Future<IProcessor> late) {
		Executor.getIoPool().execute(() -> {
			try {
				IProcessor processor = late.get();
				if (processor != null) {
					processor.close();
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (java.util.concurrent.ExecutionException e) {
				log.debug("Late drill-through result failed: " + Errors.describe(e));
			}
		});
	}

	private Future<IProcessor> execute(IStore drillthroughStore, IDimension[] dimensions, IElement[][] elements, Integer sampleSize) {
		ExecutorService service = Executor.getIoPool();
		Map<String, Class<?>> dimTypes = getDimensionsTypes(drillthroughStore);
		try {
			DrillthroughInfo info = calculateInfo(new DrillthroughInfo(), dimTypes, null, dimensions, elements);
			if (!info.isValid()) { // a condition is missing: without it the result would have rows nobody asked for
				throw new ComponentRuntimeException("The selected elements are not in the dimensions of the cube.");
			}
			Future<IProcessor> future = service.submit(() -> {
				IProcessor p = drillthroughStore.getFilteredProcessor(info.getNames(), info.getValues(), info.getLenghtAsInt(), sampleSize);
				if (mapping != null) {
					p = p.getOwner().initProcessor(new Ids2NameDrillthroughProcessor(p, dimensions, mapping), Facets.CONNECTION);
				}
				return p;
			});
			Future<IProcessor> result = service.submit(() -> {
				try {
					IProcessor processor = future.get(getTimeout(), TimeUnit.SECONDS);
					status.setCode(DrillthroughStatusCode.OK);
					return processor;
				} catch (TimeoutException e) {
					status.setCode(DrillthroughStatusCode.ERROR);
					status.setMessage("Timeout for drillthrough exeeded. Use a smaller dataset.");
					closeWhenReady(future);
				} catch (ExecutionException e) {
					status.setCode(DrillthroughStatusCode.ERROR);
					status.setMessage("Failed to init shard processor: " + e.getMessage());
				} catch (InterruptedException ie) {
					status.setCode(DrillthroughStatusCode.ERROR);
					status.setMessage("The drill-through was interrupted.");
					closeWhenReady(future);
					Thread.currentThread().interrupt();
				}
				return null;
			});
			return result;
		} catch (Exception e) {
			log.warn("Drill-through failed: " + Errors.describe(e), e);
			status.setCode(DrillthroughStatusCode.ERROR);
			status.setMessage("Drill-through failed: " + Errors.describe(e));
		}
		return null;
	}

	public DrillthroughStatus executeDrillthrough(IStore drillthroughStore, IDimension[] dimensions, IElement[][] elements, Integer sampleSize) {
		if (drillthroughStore != null) {
			if (Boolean.TRUE.equals(drillthroughStore.getDistributed())) {
				status.setProcessor(executeDistributed(drillthroughStore, dimensions, elements, sampleSize));
			} else { // normal Drillthrough
				status.setProcessor(execute(drillthroughStore, dimensions, elements, sampleSize));
			}
		} else {
			status.setCode(DrillthroughStatusCode.ERROR);
			status.setMessage("Internal server error. ");
		}
		return status;
	}

	public DrillthroughStatus getStatus() {
		return status;
	}

	public Integer getTimeout() {
		return timeout;
	}

	public void setTimeout(Integer timeout) {
		this.timeout = timeout;
	}

	public boolean isAllShardsRequired() {
		return allShardsRequired;
	}

	/** Whether a shard that isn't ready in time fails the request (a load, which would lose its rows), or is left out with a warning. */
	public void setAllShardsRequired(boolean allShardsRequired) {
		this.allShardsRequired = allShardsRequired;
	}

	public Map<String, String> getMapping() {
		return mapping;
	}

	public void setMapping(Map<String, String> mapping) {
		this.mapping = mapping;
	}

}

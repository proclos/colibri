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

package com.proclos.colibriweb.olap;

import com.proclos.etl.core.util.Errors;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.proclos.colibriweb.olap.transfer.OlapTransferTarget;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.joc.JocCapability;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.core.CellExportContext;
import com.proclos.joc.core.PathKey;
import com.proclos.joc.ReadControl;
import com.proclos.joc.VirtualElement;

public class OlapUtil {

	private class CellAggregator {

		private Double getWeight(Collection<SyntheticDescriptor> aggregates, ICell cell) {
			double result = 1.0;
			for (SyntheticDescriptor d : aggregates) {
				Double localWeight = d.getChildWeight(cell.getPathIds().get(d.getDimPos()));
				if (localWeight != null) {
					result *= localWeight;
				}
			}
			return result;
		}

		private Map<ElementOperation, List<SyntheticDescriptor>> getDescriptorsPerOperation(Collection<SyntheticDescriptor> aggregates) {
			Map<ElementOperation, List<SyntheticDescriptor>> result = new HashMap<>();
			for (SyntheticDescriptor d : aggregates) {
				ElementOperation op = d.getElement().getAggOperation();
				List<SyntheticDescriptor> list = result.get(op);
				if (list == null) {
					list = new ArrayList<>();
					result.put(op, list);
				}
				list.add(d);
			}
			return result;
		}

		private Double getValue(AggregateCell agg, ICell cell) {
			Object value = cell.getValue();
			if (value instanceof Number) {
				return (((Number) value).doubleValue() * getWeight(agg.aggregates, cell));
			}
			return 0.0; // should never happen
		}

		private Double getSum(AggregateCell agg) {
			double result = 0;
			for (ICell cell : agg.cellList) {
				result += getValue(agg, cell);
			}
			return result;
		}

		private Double getAvg(AggregateCell agg) {
			return getSum(agg) / agg.cellList.size();
		}

		private Double getStd(AggregateCell agg) {
			double avg = getAvg(agg);
			double result = 0;
			for (ICell cell : agg.cellList) {
				result += Math.pow(getValue(agg, cell) - avg, 2);
			}
			return Math.sqrt(result / agg.cellList.size());
		}

		private Double getMin(AggregateCell agg) {
			double result = Double.MAX_VALUE;
			for (ICell cell : agg.cellList) {
				result = Math.min(getValue(agg, cell), result);
			}
			return result;
		}

		private Double getMax(AggregateCell agg) {
			double result = -Double.MAX_VALUE; // the lowest number; Double.MIN_VALUE is the smallest positive one
			for (ICell cell : agg.cellList) {
				result = Math.max(getValue(agg, cell), result);
			}
			return result;
		}

		private List<ICell> getScriptBaseCells(AggregateCell agg) {
			List<ICell> result = new LinkedList<>();
			for (ICell c : agg.cellList) {
				if (c instanceof AggregateCell) {
					AggregateCell aggc = (AggregateCell) c;
					List<ICell> bases = getScriptBaseCells(aggc);
					SyntheticDescriptor d = agg.getAgregates().iterator().next();
					LinkedList<ICell> weightedBases = new LinkedList<>();
					for (ICell base : bases) {
						Integer id = base.getPathIds().get(d.getDimPos());
						Double childWeight = d.getChildWeight(id);
						if (childWeight != null && childWeight != 1.0) {
							weightedBases.add(new OverlayCell(base, CellsUtil.getNumericValue(base.getValue()) * childWeight));
						} else {
							weightedBases.add(base);
						}
					}
					result.addAll(weightedBases);
				} else {
					result.add(c);
				}
			}
			return result;
		}

		private Map<String, Double> projectScriptCells(AggregateCell agg, SyntheticDescriptor d) {
			List<ICell> baseCells = getScriptBaseCells(agg);
			Map<Integer, List<Double>> aggregator = new HashMap<>();
			Map<Integer, String> nameMap = new HashMap<>();
			for (Integer i : d.getChildIds()) {
				aggregator.put(i, new LinkedList<Double>());
			}
			for (ICell c : baseCells) {
				Integer id = c.getPathIds().get(d.getDimPos());
				List<Double> values = aggregator.get(id);
				if (values != null) {
					if (!nameMap.containsKey(id)) {
						nameMap.put(id, c.getPathNameAt(d.getDimPos()));
					}
					values.add(CellsUtil.getNumericValue(c.getValue()));
				}
			}
			Map<String, Double> result = new HashMap<>();
			for (Integer i : aggregator.keySet()) {
				String namedKey = nameMap.get(i);
				if (namedKey != null) {
					result.put(nameMap.get(i), aggregator.get(i).stream().mapToDouble(v -> v.doubleValue()).sum());
				}
			}
			return result;
		}

		private Double evalScript(AggregateCell agg, Collection<SyntheticDescriptor> aggregates) {
			if (aggregates.size() == 1) {
				// only a single descriptor (measure dimension) may be of type script
				SyntheticDescriptor d = aggregates.iterator().next();
				String script = d.getElement().getScript();
				if (script == null || script.isBlank()) {
					return 0.0;
				}
				Map<String, Double> inputAggregates = projectScriptCells(agg, d);
				try {
					Map<String, Double> values = new HashMap<>();
					for (IElement c : d.getElement().getChildren()) {
						values.put(Formula.variable(c.getName()), CellsUtil.getNumericValue(inputAggregates.get(c.getName())));
					}
					return formulas.computeIfAbsent(script, Formula::parse).value(values);
				} catch (Formula.FormulaException e) {
					log.warn("Failed to evaluate synthetic script element " + d.getElement().getName() + ": " + Errors.describe(e), Errors.internal(e));
				}
			} else {
				log.warn("Script evaluation requires exactly one script decriptor, but is: " + aggregates.size());
			}
			return 0.0;
		}

		private Double calcPerOp(AggregateCell agg, ElementOperation op, Collection<SyntheticDescriptor> aggregates) {
			switch (op) {
			case LEAVES: // fallthrough
			case SUM:
				return getSum(agg);
			case AVG:
				return getAvg(agg);
			case STD:
				return getStd(agg);
			case MIN:
				return getMin(agg);
			case MAX:
				return getMax(agg);
			case SCRIPT:
				return evalScript(agg, aggregates);
			default:
				return 0.0; // should never happen
			}
		}

		private List<ICell> aggregatePerOp(Collection<SyntheticDescriptor> aggregates, List<ICell> cells, ElementOperation op) {
			Map<List<Integer>, AggregateCell> map = new HashMap<>();
			for (ICell c : cells) {
				List<Integer> key = new ArrayList<>(c.getPathIds());
				for (SyntheticDescriptor d : aggregates) {
					key.set(d.dimPos, -1);
				}
				AggregateCell agg = map.get(key);
				if (agg == null) {
					agg = new AggregateCell(aggregates, c);
					map.put(key, agg);
				} else {
					agg.addCell(c);
				}
			}
			List<ICell> results = new ArrayList<>(map.size());
			for (AggregateCell agg : map.values()) { // explicitly set calculated value
				agg.value = calcPerOp(agg, op, aggregates);
				results.add(agg);
			}
			return results;
		}

		public Object aggregate(AggregateCell cell) {
			Map<ElementOperation, List<SyntheticDescriptor>> opMap = getDescriptorsPerOperation(cell.aggregates);
			if (opMap.size() > 1) { // heterogenious operations
				List<ICell> cells = cell.cellList;
				for (ElementOperation op : ElementOperation.values()) {
					List<SyntheticDescriptor> opDesc = opMap.get(op);
					if (opDesc != null) {
						cells = aggregatePerOp(opDesc, cells, op);
					}
				}
				// finally we should have exactly one cell in the list
				return cells.get(0).getValue();
			} else { // homogenious operations. Performance optimization
				ElementOperation op = opMap.keySet().iterator().next();
				return calcPerOp(cell, op, opMap.get(op));
			}
		}
	}

	private class SyntheticDescriptor {
		private Integer dimPos;
		private IElement element;
		private Map<Integer, Double> childWeights = new HashMap<>();
		private Long elementId;

		public SyntheticDescriptor(Integer dimPos, IElement element) {
			this.dimPos = dimPos;
			this.element = element;
		}

		public Integer getDimPos() {
			return dimPos;
		}

		public IElement getElement() {
			return element;
		}

		public void addChildInfo(Integer id, Double weight) {
			childWeights.put(id, weight);
		}

		/** Adds {@code weight} to the child's weight: a leaf reached by several paths of a consolidating tree counts on each. */
		public void addChildWeight(Integer id, double weight) {
			childWeights.merge(id, weight, (a, b) -> (a != null ? a : 1.0) + b);
		}

		public Set<Integer> getChildIds() {
			return childWeights.keySet();
		}

		public Double getChildWeight(Integer paloId) {
			return childWeights.get(paloId);
		}

		public int hashCode() {
			return element.hashCode();
		}

		public boolean equals(Object other) {
			if (!(other instanceof SyntheticDescriptor)) {
				return false;
			}
			SyntheticDescriptor d = (SyntheticDescriptor) other;
			return Objects.equals(this.element, d.element) && Objects.equals(this.dimPos, d.dimPos);
		}

		public Long getElementId() {
			return elementId != null ? elementId : element.getId();
		}

		public void setElementId(Long elementId) {
			this.elementId = elementId;
		}
	}

	public class AggregateCell implements ICell {

		private Collection<SyntheticDescriptor> aggregates;
		private List<ICell> cellList = new ArrayList<>();
		private Object value = null;
		/** The path, made once: read for every weight, key and grid path (a copy per call was millions per large widget). Not to be changed. */
		private List<Integer> pathIds;

		public AggregateCell(Collection<SyntheticDescriptor> aggregates, ICell cell) {
			this.aggregates = aggregates;
			if (cell != null) {
				cellList.add(cell);
			}
		}

		@Override
		public String[] getPathNames() throws OlapException, JocException {
			String[] pathNames = cellList.get(0).getPathNames();
			pathNames = Arrays.copyOf(pathNames, pathNames.length);
			for (SyntheticDescriptor t : aggregates) {
				pathNames[t.getDimPos()] = t.getElement().getName();
			}
			return pathNames;
		}

		@Override
		public String getPathNameAt(int index) throws OlapException, JocException {
			return getPathNames()[index];
		}

		@Override
		public Object getValue() {
			if (value == null) {
				value = new CellAggregator().aggregate(this);
			}
			return value;
		}

		@Override
		public CellType getType() {
			return CellType.CELL_NUMERIC;
		}

		public void addCell(ICell cell) {
			cellList.add(cell);
		}

		@Override
		public List<Integer> getPathIds() {
			if (pathIds == null) {
				int[] ids = PathKey.toArray(cellList.get(0).getPathIds());
				for (SyntheticDescriptor t : aggregates) {
					ids[t.getDimPos()] = t.getElementId().intValue();
				}
				pathIds = new PathKey(ids);
			}
			return pathIds;
		}

		@Override
		public Integer getCalculationType() {
			return 1;
		}

		@Override
		public String toString() {
			return Arrays.asList(getPathNames()).stream().collect(Collectors.joining(";"));
		}

		public Collection<SyntheticDescriptor> getAgregates() {
			return aggregates;
		}

		public List<ICell> getCellList() {
			return cellList;
		}

		public void setCellList(List<ICell> cellList) {
			this.cellList = cellList;
			this.pathIds = null;
		}

		@Override
		public IDimension[] getDimensions() {
			return cellList.get(0).getDimensions();
		}
	}

	private class GridGenerator {

		private List<DynamicDimension> titleInfoList;
		private int limit;

		public GridGenerator(List<DynamicDimension> titleInfoList, int limit) {
			this.titleInfoList = titleInfoList;
			this.limit = limit;
		}

		/** Per selection (by identity) its wrappers' positions by element id, so a row's present ids find their wrappers directly. */
		private final Map<Collection<ElementWrapper>, Map<Long, int[]>> positionIndex = new IdentityHashMap<>();

		private Map<Long, int[]> positions(Collection<ElementWrapper> base) {
			return positionIndex.computeIfAbsent(base, b -> {
				Map<Long, int[]> index = new HashMap<>();
				int i = 0;
				for (ElementWrapper ew : b) {
					int[] old = index.get(ew.getPaloElementId());
					int[] now = old == null ? new int[] { i } : Arrays.copyOf(old, old.length + 1);
					now[now.length - 1] = i++;
					index.put(ew.getPaloElementId(), now);
				}
				return index;
			});
		}

		/**
		 * The present (non-zero) paths as a tree: from the root, each id of a path leads to the node of its prefix, whose
		 * children are the ids that follow it. Made once per layout, so a row finds the ids of its next dimension with one lookup
		 * per level. Before 2026-11-10 every row searched the sorted list of all present paths and compared sub-lists, a large
		 * part of a large View's layout.
		 */
		private static final class PresentTree {
			private final Map<Long, PresentTree> children = new HashMap<>();

			static PresentTree of(Set<List<Long>> presentPathSet) {
				PresentTree root = new PresentTree();
				for (List<Long> path : presentPathSet) {
					PresentTree node = root;
					for (Long id : path) {
						node = node.children.computeIfAbsent(id, k -> new PresentTree());
					}
				}
				return root;
			}

			Set<Long> next(List<Long> prefix) {
				PresentTree node = this;
				for (Long id : prefix) {
					node = node.children.get(id);
					if (node == null) {
						return Set.of();
					}
				}
				return node.children.keySet();
			}
		}

		private Collection<ElementWrapper> getWrappers(Collection<ElementWrapper> base, PresentTree present, List<Long> key) {
			if (present == null) {
				return base;
			}
			Set<Long> presentInPath = present.next(key);
			List<ElementWrapper> result = new ArrayList<>();
			if (!presentInPath.isEmpty()) { // we found non zero combinations
				// the wrappers of the present ids in the selection's order: by position, not by a pass over the whole selection per row
				// (a row dimension of thousands of elements under 100.000 rows took most of a large widget's layout time)
				List<ElementWrapper> list = base instanceof List<ElementWrapper> l ? l : new ArrayList<>(base);
				Map<Long, int[]> positionsById = positions(base);
				int[] found = new int[presentInPath.size()];
				int n = 0;
				for (Long id : presentInPath) {
					int[] at = positionsById.get(id);
					if (at != null) {
						for (int i : at) {
							if (n == found.length) { // an element more than once in the selection (several parents)
								found = Arrays.copyOf(found, n * 2);
							}
							found[n++] = i;
						}
					}
				}
				Arrays.sort(found, 0, n);
				for (int i = 0; i < n; i++) {
					result.add(list.get(found[i]));
				}
			}
			return result;
		}

		public List<List<ElementInfo>> generate(Set<List<Long>> presentPathSet) {
			PresentTree orderedPath = presentPathSet == null ? null : PresentTree.of(presentPathSet);
			List<List<ElementInfo>> result = new ArrayList<>();
			DynamicDimension titleInfo = titleInfoList.get(0);
			// first dimension
			List<ElementInfo> firstInfo = new ArrayList<>();
			Set<String> parents = new HashSet<String>();
			List<ElementWrapper> selectedRoot = new ArrayList<>(
					getWrappers(titleInfo.getSelectionHandler().getExpandedSelection(), orderedPath, new ArrayList<>()));
			for (int i = 0; i < selectedRoot.size(); i++) {
				ElementWrapper element = selectedRoot.get(i);
				if (element.isArteficial() && !element.getElement().isVisible()) { // invisible artificial element
					continue;
				}
				// treat restricted artificial elements as leaves
				boolean isLeaf = (element.isArteficial()
						&& ElementExpansion.RESTRICTED.equals(titleInfo.getDynamicTree(element.getElement().getName()).getExpansion())) ? true
								: element.getElement().getChildCount() == 0;
				if (firstInfo.size() < limit) { // do not write out of sheet bounds!
					firstInfo.add(new ElementInfo(element, null, isLeaf, false, false, titleInfo));
					parents.add(element.getParentStringPath());
				} else {
					dataOmmitted = true;
				}
			}
			for (ElementInfo ei : firstInfo) {
				if (parents.contains(ei.getPath())) {
					ei.isExpanded = true;
				}
			}
			if (firstInfo.isEmpty()) { // nothing found, no grid
				return result;
			}
			List<List<ElementInfo>> temp = new ArrayList<>();
			temp.add(firstInfo);
			result = transpose(temp);
			// all others
			for (int dim = 1; dim < titleInfoList.size(); dim++) {
				titleInfo = titleInfoList.get(dim);
				List<List<ElementInfo>> nextResult = new ArrayList<>();
				for (int r = 0; r < result.size(); r++) {
					List<ElementInfo> row = result.get(r);
					List<String> path = new ArrayList<>(row.size());
					List<Long> key = new ArrayList<>(row.size());
					for (int i = 0; i < row.size(); i++) {
						path.add(row.get(i).getPath());
						key.add(row.get(i).getPaloId());
					}
					List<ElementInfo> info = new ArrayList<>();
					parents = new HashSet<>();
					List<ElementWrapper> selected = new ArrayList<>(getWrappers(titleInfo.getSelectionHandler().getExpandedSelection(), orderedPath, key));
					for (int i = 0; i < selected.size(); i++) {
						ElementWrapper element = selected.get(i);
						if (element.isArteficial() && !element.getElement().isVisible()) {// invisible artificial element
							continue;
						}
						if (element.getBlockPath().isEmpty() || element.getBlockPath().contains(path)) { // expanded generally or only for specific section
							ElementInfo ei = new ElementInfo(element, null, element.getElement().getChildCount() == 0, false, false, titleInfo);
							info.add(ei);
							parents.add(element.getParentStringPath());
						}
					}
					for (ElementInfo ei : info) {
						if (parents.contains(ei.getPath())) {
							ei.isExpanded = true;
						}
					}
					// do list dimension expand
					temp = new ArrayList<>();
					for (ElementInfo i : row) {
						temp.add(Arrays.asList(i.getSuccessor()));
					}
					if (info.isEmpty()) { // We lost a line due to zero suppression
						continue;
					}
					temp.add(info);
					List<List<ElementInfo>> cartesian = Lists.cartesianProduct(temp); // list is immutable. needs to be transfered to mutable list
					List<ElementInfo> header = new ArrayList<>(cartesian.get(0));
					for (int i = 0; i < header.size() - 1; i++) { // only 1st line is not a placeholder for but the last coordinate
						header.set(i, row.get(i)); // swap with original element
					}
					nextResult.add(header);
					for (int i = 1; i < cartesian.size(); i++) {
						nextResult.add(new ArrayList<>(cartesian.get(i)));
					}
					if (nextResult.size() >= limit) {
						if (r < result.size() - 1) {
							dataOmmitted = true; // rows after this one are left out
						}
						break;
					}
				}
				result = nextResult;
			}
			return result;
		}
	}

	private static final Logger log = LogManager.getLogger(OlapUtil.class);

	public int MAXCOLUMNS = 1000;
	/** The data rows {@link #getData()} lays out (the column header rows come on top); the rest are left out, {@link #isDataOmmitted()}. */
	public int MAXROWS = Integer.MAX_VALUE;
	public int MAXQUERIES = 100;
	private int columns;
	private int rows;
	private ICube cube;
	private List<DynamicDimension> filterDimensions;
	private List<DynamicDimension> columnDimensions;
	private List<DynamicDimension> rowDimensions;
	private Map<String, DynamicDimension> dimensionLookup;
	private Map<String, Integer> dimPosLookup;

	private CellsUtil cells;
	private ZeroSupMode zeroSupMode = ZeroSupMode.BOTH; // new for ZeroSuppression on Rows and Columns
	private CellFormat numberFormat;
	private boolean logging = false;
	private List<Set<Object>> cellCacheKeys;
	private boolean cellsReused = false; // the cells may be more than the selection asks for
	private boolean dataOmmitted = false;
	/** Set when {@link #getData()} failed partway: what the View shows is incomplete. */
	private Throwable calculationFailure;
	/** {@link #getData()} left data rows out ({@link #MAXROWS}); {@link #dataOmmitted} also counts left out columns. */
	private boolean rowsOmmitted = false;
	/** {@link #getData()}: no aggregates for invisible dynamic elements on rows or columns ({@link #dropHiddenAggregates}). */
	private boolean gridOnly = false;
	/** The current query has a time comparison element: then nothing is left out (its prognosis reads hidden history elements too). */
	private boolean timeCompareActive = false;
	private Map<Integer, List<SyntheticDescriptor>> lastSynDef;
	private OlapDataUtil postProcessor;
	private boolean randomize = false;
	private Random random = new Random();
	/** The formulas of the SCRIPT elements calculated here, by their text. */
	private final Map<String, Formula> formulas = new HashMap<>();
	private Double zeroThreshold;
	private Locale locale;
	private ReadControl readControl;
	/** {@code colibri.olap.virtual-elements}: dynamic elements with SUM summed by the OLAP engine ({@link #toVirtualElements}). */
	private final boolean virtualElements;
	/** The cached cells ({@link #cells}) came from a read with virtual elements: then a read without them can't reuse them, nor the other way round. */
	private boolean cachedVirtual;
	/**
	 * Per cube dimension, filled by {@link #getQueryElements}: the elements to read when the dynamic elements are virtual elements -
	 * the real elements of the calculation selection, and the children of the dynamic elements whose aggregate is not calculated
	 * ({@link #dropHiddenAggregates}); not the children of the other dynamic elements.
	 */
	private Collection<ElementWrapper>[] directElements;
	/** Per descriptor of the current query, filled by {@link #resolveArteficialPivotElements}: the children it reads (for a descriptor that stays with the pivot). */
	private Map<SyntheticDescriptor, Collection<ElementWrapper>> descriptorChildren = new IdentityHashMap<>();
	private boolean rankings = true;

	public OlapUtil(ICube cube, List<DynamicDimension> filterDimensions, List<DynamicDimension> columnDimensions, List<DynamicDimension> rowDimensions,
			CellFormat numberFormat, Locale locale, ZeroSupMode zeroSupMode) {
		this.cube = cube;
		this.zeroThreshold = Double.parseDouble(Settings.getInstance().getExternalProperties().getProperty("colibri.olap.threshold.zero", "0.0"));
		this.virtualElements = Boolean.parseBoolean(Settings.getInstance().getExternalProperties().getProperty("colibri.olap.virtual-elements", "true"));
		this.refresh(filterDimensions, columnDimensions, rowDimensions, numberFormat, locale, zeroSupMode);
	}

	public void refresh(List<DynamicDimension> filterDimensions, List<DynamicDimension> columnDimensions, List<DynamicDimension> rowDimensions,
			CellFormat numberFormat, Locale locale, ZeroSupMode zeroSupMode) {
		this.locale = locale;
		this.zeroSupMode = zeroSupMode;
		this.filterDimensions = filterDimensions;
		this.columnDimensions = columnDimensions;
		this.rowDimensions = rowDimensions;
		this.numberFormat = numberFormat;
		prepareSelections();
	}

	/** The selections preprocessed for the query (DynamicDimension.preprocessSelectionForQuery) and the dimensions by name and position. */
	private void prepareSelections() {
		dimensionLookup = new HashMap<>();
		for (DynamicDimension d : filterDimensions) {
			d.preprocessSelectionForQuery(true);
			if (d.getSelectionHandler().getSelectedFilterElement() == null) {
				throw new EmptyDimensionException(d.getName()); // instead of a NullPointerException somewhere in the query
			}
			dimensionLookup.put(d.getName(), d);
		}
		for (DynamicDimension d : columnDimensions) {
			d.preprocessSelectionForQuery(false);
			dimensionLookup.put(d.getName(), d);
		}
		for (DynamicDimension d : rowDimensions) {
			d.preprocessSelectionForQuery(false);
			dimensionLookup.put(d.getName(), d);
		}
		dimPosLookup = new HashMap<>();
		IDimension[] dims = cube.getDimensions();
		for (int i = 0; i < dims.length; i++) {
			dimPosLookup.put(dims[i].getName(), i);
		}
	}

	/**
	 * Time limit and cancel of the cell reads of the next {@link #getData()} or {@link #queryCells()} (every area read of the request
	 * shares it); {@code null} = none (ETL). A stopped read throws {@link com.proclos.joc.OlapReadCancelledException}.
	 */
	public void setReadControl(ReadControl readControl) {
		this.readControl = readControl;
	}

	/** Whether the query resolves its ranking elements first (on by default; off for the read of a ranking itself). */
	void setRankings(boolean rankings) {
		this.rankings = rankings;
	}

	public void resetLimits() {
		MAXCOLUMNS = Integer.MAX_VALUE;
		MAXROWS = Integer.MAX_VALUE;
	}

	/** The column header rows; empty when no column is left (all cells below the zero threshold, an empty selection). */
	private List<List<ElementInfo>> generateColumnLayout(Set<List<Long>> presentPath) {
		List<List<ElementInfo>> grid = new GridGenerator(columnDimensions, MAXCOLUMNS).generate(presentPath);
		return grid.isEmpty() ? grid : transpose(grid);
	}

	private List<List<ElementInfo>> generateRowLayout(Set<List<Long>> presentPath) {
		boolean before = dataOmmitted;
		dataOmmitted = false;
		List<List<ElementInfo>> result = new GridGenerator(rowDimensions, MAXROWS).generate(presentPath);
		rowsOmmitted = dataOmmitted;
		dataOmmitted |= before;
		return result;
	}

	/**
	 * The value of every grid cell, looked up by its path. The path is built as an {@code int[]} (filters once, a row's ids once
	 * per row) and looked up as a {@link PathKey}, whose hash is made once and whose equals compares arrays: before 2026-11-10 a
	 * boxed {@code ArrayList} per grid cell, hashed and compared element by element, was most of the matrix time of a large View.
	 */
	private List<List<CellContent>> getValueMatrix(CellsUtil cells, List<List<ElementInfo>> rowInfo, List<List<ElementInfo>> colInfo,
			Map<Integer, DecimalFormat> measureFormats, int measureDimId, DecimalFormat defaultFormat) {
		int[] base = new int[dimensionLookup.size()];
		for (DynamicDimension w : filterDimensions) {
			ElementWrapper wrapper = w.getSelectionHandler().getSelectedFilterElement();
			if (wrapper.getPaloElementId() != null) {
				base[w.getCurrentIndex()] = wrapper.getPaloElementId().intValue();
			}
		}
		int columnCount = colInfo.get(0).size();
		int[] columnPositions = columnDimensions.stream().mapToInt(DynamicDimension::getCurrentIndex).toArray();
		int[][] columnIds = new int[columnCount][columnPositions.length];
		// an element the cube's dimension no longer has (deleted while the View was open, see getElementArray) has no id:
		// its row or column has no cells
		boolean[] columnGone = new boolean[columnCount];
		for (int x = 0; x < columnCount; x++) {
			for (int i = 0; i < columnPositions.length; i++) {
				Long id = colInfo.get(i).get(x).getPaloId();
				columnGone[x] |= id == null;
				columnIds[x][i] = id != null ? id.intValue() : 0;
			}
		}
		List<List<CellContent>> matrix = new ArrayList<>(rowInfo.size());
		for (int y = 0; y < rowInfo.size(); y++) {
			int[] rowBase = base.clone();
			List<ElementInfo> info = rowInfo.get(y);
			boolean rowGone = false;
			for (int i = 0; i < rowDimensions.size(); i++) {
				Long id = info.get(i).getPaloId();
				rowGone |= id == null;
				rowBase[rowDimensions.get(i).getCurrentIndex()] = id != null ? id.intValue() : 0;
			}
			List<CellContent> row = new ArrayList<>(columnCount);
			matrix.add(row);
			for (int x = 0; x < columnCount; x++) {
				if (rowGone || columnGone[x]) {
					row.add(new CellContent(checkRandomize(CellsUtil.getNumericValue((Object) null)), defaultFormat, null));
					continue;
				}
				int[] ids = rowBase.clone();
				for (int i = 0; i < columnPositions.length; i++) {
					ids[columnPositions[i]] = columnIds[x][i];
				}
				DecimalFormat cellFormat = defaultFormat;
				if (measureDimId >= 0) {
					cellFormat = measureFormats.get(ids[measureDimId]);
				}
				ICell cell = cells.getCell(new PathKey(ids));
				row.add(new CellContent(checkRandomize(CellsUtil.getNumericValue(cell != null ? cell.getValue() : null)), cellFormat,
						cell != null ? cell.getMarkup() : null));
			}
		}
		return matrix;
	}

	private Set<List<Long>> getPresentGridPath(List<DynamicDimension> dims, CellsUtil cells) {
		return getPresentGridPaths(List.of(dims), cells).get(0);
	}

	/**
	 * Per list of dimensions the element id combinations of the non-zero cells, in one pass over the cells (rows and columns
	 * together). Collected by {@link PresentPaths} (packed indexes, nothing allocated per cell) and turned into lists once per
	 * distinct combination: a large widget has millions of cells but only some hundred thousand rows and a few columns.
	 */
	private List<Set<List<Long>>> getPresentGridPaths(List<List<DynamicDimension>> dimLists, CellsUtil cells) {
		List<PresentPaths> collectors = new ArrayList<>();
		for (List<DynamicDimension> dims : dimLists) {
			collectors.add(new PresentPaths(dims.stream().mapToInt(d -> dimPosLookup.get(d.getName())).toArray()));
		}
		Map<Integer, Set<Integer>> selected = cellsReused ? selectedIds() : Map.of();
		for (ICell cell : cells.getLookup().values()) { // no copy of the cell list; the value read directly, not looked up again by its own path
			if (cell != null) {
				if (zeroThreshold != 0.0 && Math.abs(CellsUtil.getNumericValue(cell.getValue())) < zeroThreshold) {
					continue;
				}
				List<Integer> cellPathIds = cell.getPathIds();
				if (cellsReused && selected.entrySet().stream().anyMatch(s -> !s.getValue().contains(cellPathIds.get(s.getKey())))) {
					continue; // of a column or row no longer selected: it must not keep the other axis' entry
				}
				for (PresentPaths collector : collectors) {
					collector.add(cellPathIds);
				}
			}
		}
		List<Set<List<Long>>> result = new ArrayList<>();
		for (PresentPaths collector : collectors) {
			result.add(collector.result());
		}
		return result;
	}

	/** The ids shown on the rows and columns, by the dimension's position in the cube. */
	private Map<Integer, Set<Integer>> selectedIds() {
		Map<Integer, Set<Integer>> result = new HashMap<>();
		for (List<DynamicDimension> axis : List.of(rowDimensions, columnDimensions)) {
			for (DynamicDimension d : axis) {
				Set<Integer> ids = new HashSet<>();
				for (ElementWrapper w : d.getSelectionHandler().getExpandedSelection()) {
					if (w.getPaloElementId() != null) {
						ids.add(w.getPaloElementId().intValue());
					}
				}
				result.put(dimPosLookup.get(d.getName()), ids);
			}
		}
		return result;
	}

	private DynamicDimension getMeasureDimension() {
		for (DynamicDimension w : dimensionLookup.values()) {
			if (w.getManagedDimension().isMeasuresDimension()) {
				return w;
			}
		}
		return null;
	}

	private String evaluateDisplayName(IElement element, IAttribute attribute) {
		if (attribute == null)
			return element.getName();
		else {
			try {
				return attribute.evaluate(element).toString();
			} catch (Exception e) {
				return element.getName();
			}
		}
	}

	public String getDisplayValue(IElement element, IAttribute attribute) {
		return evaluateDisplayName(element, attribute);// replaceAll("\\p{C}", "?"); //replace unprintable unicode characters
	}

	public List<OlapDataRow> getData() {
		OlapTransferTarget.noteAccess(cube); // a transferred copy checks its source for a newer version after its cooldown
		DecimalFormat format = (DecimalFormat) numberFormat.getNumberFormat(locale);
		long start = System.currentTimeMillis();
		List<OlapDataRow> data = new ArrayList<OlapDataRow>();
		calculationFailure = null;
		try {
			gridOnly = true;
			dataOmmitted = false;
			rowsOmmitted = false;
			try {
				cells = queryData(filterDimensions, rowDimensions, columnDimensions);
			} finally {
				gridOnly = false;
			}
			if (cells.isEmpty() && !ZeroSupMode.NONE.equals(zeroSupMode)) {
				return data;
			}
			log.debug("Data query done in " + (System.currentTimeMillis() - start) + "ms");
			cells.setFormat(format);
			List<List<ElementInfo>> colInfo;
			List<List<ElementInfo>> rowInfo;
			switch (zeroSupMode) {
			case BOTH: {
				List<Set<List<Long>>> present = getPresentGridPaths(List.of(columnDimensions, rowDimensions), cells);
				log.debug("Present paths: {} cells, {} columns, {} rows ({} ms)", cells.getLookup().size(), present.get(0).size(), present.get(1).size(),
						System.currentTimeMillis() - start);
				colInfo = generateColumnLayout(present.get(0));
				rowInfo = generateRowLayout(present.get(1));
				break;
			}
			case COLUMNS: {
				colInfo = generateColumnLayout(getPresentGridPath(columnDimensions, cells));
				rowInfo = generateRowLayout(null);
				break;
			}
			case ROWS: {
				colInfo = generateColumnLayout(null);
				rowInfo = generateRowLayout(getPresentGridPath(rowDimensions, cells));
				break;
			}
			default: {
				colInfo = generateColumnLayout(null);
				rowInfo = generateRowLayout(null);
				break;
			}
			}
			if (colInfo.isEmpty()) { // no column left: an empty View, as without cells (before 2026-12-12 an IndexOutOfBoundsException)
				log.debug("No column left after zero suppression");
				return data;
			}
			if (rowInfo.size() > MAXROWS) { // the layout finishes the block of rows it was at
				rowInfo = new ArrayList<>(rowInfo.subList(0, MAXROWS));
				dataOmmitted = true;
				rowsOmmitted = true;
			}
			log.debug("Layout calculated in " + (System.currentTimeMillis() - start) + "ms");
			columns = colInfo.get(0).size() + rowDimensions.size();
			rows = rowInfo.size() + columnDimensions.size();
			// prepare filterDim selected paloIds
			for (DynamicDimension w : filterDimensions) {
				w.setCurrentIndex(dimPosLookup.get(w.getName()));
			}
			// set dim pos for rows and column dimensions
			for (DynamicDimension w : rowDimensions) {
				w.setCurrentIndex(dimPosLookup.get(w.getName()));
			}
			for (DynamicDimension w : columnDimensions) {
				w.setCurrentIndex(dimPosLookup.get(w.getName()));
			}
			// get specific measure formats
			Map<Integer, DecimalFormat> measureFormats = new HashMap<>();
			int measureDimPos = -1;

			DynamicDimension measureDim = getMeasureDimension();
			if (measureDim != null) {
				measureDimPos = dimPosLookup.get(measureDim.getName());
				Map<String, CellFormat> measurePatterns = measureDim.getMeasureFormats(numberFormat);
				for (ElementWrapper ew : measureDim.getSelectionHandler().getExpandedSelection()) {
					if (ew.getPaloElementId() == null) {
						continue; // no longer in the cube
					}
					CellFormat cf = measurePatterns.get(ew.getElement().getName());
					measureFormats.put(ew.getPaloElementId().intValue(),
							cf != null ? (DecimalFormat) cf.getNumberFormat(locale) : (DecimalFormat) ViewFormats.DEFAULTFORMAT.getNumberFormat(locale));
				}
			}

			List<List<CellContent>> matrix = getValueMatrix(cells, rowInfo, colInfo, measureFormats, measureDimPos, format);
			log.debug("Matrix calculated in " + (System.currentTimeMillis() - start) + "ms");
			// MAXROWS counts data rows (the column header rows come on top); the layout stopped there and said if it left rows out
			dataOmmitted = dataOmmitted || columns > MAXCOLUMNS;
			columns = Math.min(columns, MAXCOLUMNS);
			int lineNumber = 0;
			LinkedHashMap<String, HeaderColumn> header = getDataHeader();
			int dataColumns = columns - rowDimensions.size();
			// generate column header
			for (int y = 0; y < columnDimensions.size(); y++) {
				ElementInfo[] infos = new ElementInfo[columns];
				List<ElementInfo> line = colInfo.get(y);
				// row info indent
				for (int x = 0; x < rowDimensions.size(); x++) {
					infos[x] = new ElementInfo(null, null, true, false, y < columnDimensions.size() - 1, rowDimensions.get(x));
				}
				for (int x = 0; x < dataColumns; x++) {
					int index = x + rowDimensions.size();
					ElementInfo info = line.get(x);
					info.setExpandMultiColumn(false);
					infos[index] = info;
				}
				OlapDataRow row = new OlapDataRow();
				row.setId(Long.valueOf(lineNumber));
				row.setHeader(header);
				row.setElementInfo(infos);
				data.add(row);
				lineNumber++;
			}
			// generate data with row header
			for (int y = 0; y < rows - columnDimensions.size(); y++) {
				ElementInfo[] infos = new ElementInfo[rowDimensions.size()];
				List<ElementInfo> line = rowInfo.get(y);
				for (int x = 0; x < rowDimensions.size(); x++) {
					ElementInfo info = line.get(x); // complement writer layout null values
					infos[x] = info;
				}
				OlapDataRow row = new OlapDataRow();
				row.setId(Long.valueOf(lineNumber));
				row.setHeader(header);
				List<CellContent> cellContent = matrix.get(y);
				row.setRawValues(cellContent);
				row.setElementInfo(infos);
				data.add(row);
				lineNumber++;
			}
		} catch (OlapReadCancelledException e) {
			throw e; // the caller shows it in place of the data
		} catch (Exception | OutOfMemoryError e) {
			// the View shows what was computed so far; before, only printStackTrace() (stdout) knew it had failed
			log.error("View data of cube " + (cube != null ? cube.getName() : null) + " not completely calculated: " + e, e);
			calculationFailure = e;
		}

		postProcessor = new OlapDataUtil(data, rowDimensions, columnDimensions, cells);

		log.debug("Calculated view data in " + (System.currentTimeMillis() - start) + "ms");
		return data;
	}

	public OlapDataUtil getPostProcessor() {
		return postProcessor;
	}

	public LinkedHashMap<String, HeaderColumn> getDataHeader() {
		LinkedHashMap<String, HeaderColumn> dataHeader = new LinkedHashMap<>();
		List<String> names = new ArrayList<>();
		int rowColumns = 0;
		for (int i = 0; i < columns; i++) {
			if (i < rowDimensions.size()) {
				IAttribute a = rowDimensions.get(i).getSelectionHandler().getAttribute();
				if (a != null) {
					names.addAll(a.getAttributeDisplayList());
				} else {
					names.add(rowDimensions.get(i).getName());
				}
				rowColumns = names.size();
			} else {
				names.add("Data");
			}
		}
		for (int i = 0; i < names.size(); i++) {
			HeaderColumn c = new HeaderColumn();
			c.setId(i);
			c.setName(names.get(i) + i);
			c.setRole(i < rowColumns ? ColumnRole.ROW : ColumnRole.COLUMN);
			c.setStyle(i < rowColumns ? "rowDimension" : "columnDimension");
			dataHeader.put(c.getName(), c);
		}
		return dataHeader;
	}

	/**
	 * The cube's elements of the selection, by name. One the cube's dimension no longer has is left out: an open View or
	 * dashboard keeps the elements it was loaded with, and a load can delete some (the Live events of the day before, by
	 * the nightly run). Before 2026-11-27 it stayed as null and the whole query was skipped as an incomplete selection:
	 * the Live dashboard open over night showed empty widgets every minute until reloaded. If none is left, the query is
	 * skipped ({@link #hasIncompleteDimensionSelection}).
	 */
	private IElement[] getElementArray(IDimension dimension, Collection<ElementWrapper> wrappers) {
		List<IElement> result = new ArrayList<>(wrappers.size());
		List<String> missing = new ArrayList<>();
		for (ElementWrapper w : wrappers) {
			IElement mapped = dimension.getElementByName(w.getCalcElement().getName());
			if (mapped != null) {
				result.add(mapped);
			} else {
				missing.add(w.getCalcElement().getName());
			}
		}
		if (!missing.isEmpty()) {
			log.info("Query left out {} element(s) dimension '{}' no longer has: {}", missing.size(), dimension.getName(),
					String.join(", ", missing.size() > 10 ? missing.subList(0, 10) : missing) + (missing.size() > 10 ? ", ..." : ""));
		}
		return result.toArray(IElement[]::new);
	}

	private AggregateCell appendAggCell(Collection<SyntheticDescriptor> aggDefines, ICell exCell, Map<List<Integer>, ICell> cells) {
		// the key first, the cell only if there is none yet (most calls add to an existing one)
		int[] ids = PathKey.toArray(exCell.getPathIds());
		for (SyntheticDescriptor t : aggDefines) {
			ids[t.getDimPos()] = t.getElementId().intValue();
		}
		PathKey key = new PathKey(ids);
		ICell existing = cells.get(key);
		if (existing != null) {
			AggregateCell cell = (AggregateCell) existing;
			cell.addCell(exCell);
			return cell;
		} else {
			AggregateCell ag = new AggregateCell(aggDefines, exCell);
			ag.pathIds = key;
			cells.put(key, ag);
			return ag;
		}
	}

	public <T> List<List<T>> transpose(List<List<T>> table) {
		List<List<T>> ret = new ArrayList<List<T>>();
		final int N = table.get(0).size();
		for (int i = 0; i < N; i++) {
			List<T> col = new ArrayList<T>();
			for (List<T> row : table) {
				col.add(row.get(i));
			}
			ret.add(col);
		}
		return ret;
	}

	private void calculateSynteticPivot(IDimension[] dimensions, Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions,
			Map<List<Integer>, ICell> cells, Integer rootSynDim) {
		// now consider synthetic combination references to other dimension synthetics
		int hits = 0;
		int fails = 0;
		if (syntheticPivotDimensions.keySet().size() > 0) {
			List<Integer> keySet = new LinkedList<>(syntheticPivotDimensions.keySet());
			if (rootSynDim != null && keySet.contains(rootSynDim)) { // ensure root syn dim is processed first. Only rootSynDim has direct aggregate children access - needed for prognosis time elements
				keySet.remove(rootSynDim);
				keySet.add(0, rootSynDim);
			}
			// all Synelement IDs affected by native (child) element ids per syn dim pos
			Map<Integer, Map<Integer, Set<Integer>>> allSynElementChildIdLookup = new HashMap<>();
			for (Integer i : keySet) {
				List<SyntheticDescriptor> list = syntheticPivotDimensions.get(i);
				Map<Integer, Set<Integer>> synElementChildLookup = new HashMap<>();
				allSynElementChildIdLookup.put(i, synElementChildLookup);
				for (int j = 0; j < list.size(); j++) {
					SyntheticDescriptor d = list.get(j);
					for (Integer childId : d.getChildIds()) {
						Set<Integer> synElementIds = synElementChildLookup.get(childId);
						if (synElementIds == null) {
							synElementIds = new HashSet<>();
							synElementChildLookup.put(childId, synElementIds);
						}
						synElementIds.add(d.getElementId().intValue());
					}
				}
			}

			// build effective foreground combinations present in data per single synElement to aggregate
			Map<Integer, Map<Integer, List<List<Integer>>>> contextForegroundLookup = new HashMap<>(); // for each synthetic dimension, for each synthetic element the map (per dimPos) of relevant foreground id sets
			List<List<SyntheticDescriptor>> syntheticPivotLists = new ArrayList<>();
			Map<Integer, Map<Integer, SyntheticDescriptor>> dimDescriptorLookup = new HashMap<>();
			for (Integer i : keySet) { // init helper structures
				contextForegroundLookup.put(i, new HashMap<>());
				List<SyntheticDescriptor> descriptors = syntheticPivotDimensions.get(i);
				syntheticPivotLists.add(descriptors);
				Map<Integer, SyntheticDescriptor> descriptorLookup = new HashMap<>();
				dimDescriptorLookup.put(i, descriptorLookup);
				for (SyntheticDescriptor d : descriptors) {
					descriptorLookup.put(d.getElementId().intValue(), d);
				}

			}
			// calculate base aggregates for single descriptor (step 1)
			Map<List<Integer>, ICell> aggCells = new HashMap<>();
			for (List<Integer> keys : cells.keySet()) {
				for (Integer i : keySet) {
					Integer id = keys.get(i);
					Map<Integer, Set<Integer>> synElementChildLookup = allSynElementChildIdLookup.get(i);
					Set<Integer> synElementIds = synElementChildLookup.get(id); // if null, this is no child id to process
					if (synElementIds != null)
						for (Integer synElementId : synElementIds) {
							Map<Integer, List<List<Integer>>> dim = contextForegroundLookup.get(i);
							List<List<Integer>> foregroundPerId = dim.get(synElementId);
							if (foregroundPerId == null) {
								foregroundPerId = new ArrayList<>();
								dim.put(synElementId, foregroundPerId);
							}
							foregroundPerId.add(keys);
							SyntheticDescriptor d = dimDescriptorLookup.get(i).get(synElementId);
							appendAggCell(Arrays.asList(d), cells.get(keys), aggCells);
						}
				}
			}

			cells.putAll(aggCells); // add step 0 aggregate cells
			aggCells.clear(); // not needed any more. free space...
			for (int step = 2; step <= syntheticPivotLists.size(); step++) {// step 1 is single element, step 2 is combi of 2, etc. Now we add step 2+ here
				// build all possible combinations of size step
				Set<Set<List<SyntheticDescriptor>>> kCombinations = Sets.combinations(new LinkedHashSet<>(syntheticPivotLists), step);
				for (Set<List<SyntheticDescriptor>> kCombi : kCombinations) {
					List<List<SyntheticDescriptor>> subList = new ArrayList<>(kCombi);
					List<List<SyntheticDescriptor>> possibleSyntheticPivotCombinations = Lists.cartesianProduct(subList);
					for (List<SyntheticDescriptor> combi : possibleSyntheticPivotCombinations) {
						SyntheticDescriptor source = combi.get(0); // to be resolved
						Map<Integer, SyntheticDescriptor> target = new HashMap<>();
						for (int k = 1; k < combi.size(); k++) { // already resolved
							SyntheticDescriptor d = combi.get(k);
							target.put(d.getDimPos(), d);
						}
						Set<List<Integer>> aggVector = new HashSet<>(); // TODO: if we do any aggregate where order is relevant, this has to be a LinkedHashset
						List<List<Integer>> coordsList = contextForegroundLookup.get(source.getDimPos()).get(source.getElementId().intValue()); // get all base vectors for source syn element
						if (coordsList != null) {
							for (List<Integer> coords : coordsList) {
								int[] aggCoords = null;
								boolean add = true;
								for (Integer dimPos : target.keySet()) {
									SyntheticDescriptor d = target.get(dimPos);
									if (!d.getChildIds().contains(coords.get(dimPos))) {// not relevant for this syn element -> skip row
										add = false;
										break;
									} else { // alter to aggregate id
										if (aggCoords == null) {
											aggCoords = PathKey.toArray(coords);
										}
										aggCoords[dimPos] = d.getElementId().intValue();
									}
								}
								if (add) {
									aggVector.add(aggCoords != null ? new PathKey(aggCoords) : coords);
								}
							}
						}
						for (List<Integer> coordinates : aggVector) {// build all data vectors for this variety present in foreground
							ICell sourceCell = cells.get(coordinates);
							if (sourceCell == null) {
								fails++;
								continue;// we are accessing a (absent) base cell with value of zero. ignore but log, since this should not normally happen
							}
							hits++;
							ICell aggCell = appendAggCell(combi, sourceCell, cells);
							if (logging) {// logging can be set statically for debugging purposes only for now
								StringBuilder b = new StringBuilder();
								for (int d = 0; d < coordinates.size(); d++) {
									IDimension dim = dimensions[d];
									String name = coordinates.get(d) < 0 ? String.valueOf(coordinates.get(d))
											: dim.getElementById(coordinates.get(d)).getName();
									b.append("(" + dim.getName() + ":" + name + ");");
								}
								log.info("Created aggCell: " + aggCell.toString() + " - " + sourceCell.getValue());
							}
						}
					}
				}
			}
		}
		log.debug(hits + "/" + fails);
	}

	public void resetCellCache() {
		cellCacheKeys = null;
		cells = null;
	}

	private boolean isCellCached(IElement[][] elems, VirtualElement[][] virtuals) {
		if (cellCacheKeys != null && cells != null && cachedVirtual == (virtuals != null)) {
			for (int i = 0; i < elems.length; i++) {
				if (!cellCacheKeys.get(i).containsAll(cacheKeys(elems, virtuals, i))) {
					return false;
				}
			}
			return true;
		}
		return false;
	}

	private void updateCellCacheKeys(IElement[][] elems, VirtualElement[][] virtuals) {
		cellCacheKeys = new ArrayList<>();
		for (int i = 0; i < elems.length; i++) {
			cellCacheKeys.add(new HashSet<>(cacheKeys(elems, virtuals, i)));
		}
		cachedVirtual = virtuals != null;
	}

	/** The elements read for dimension {@code i}: real ones, and virtual ones (equal by their definition). */
	private static List<Object> cacheKeys(IElement[][] elems, VirtualElement[][] virtuals, int i) {
		List<Object> keys = new ArrayList<>(Arrays.asList(elems[i]));
		if (virtuals != null && virtuals[i] != null) {
			keys.addAll(Arrays.asList(virtuals[i]));
		}
		return keys;
	}

	private void checkTimeComparisonGlobal(IDimension dynamicTree, IElement e, SyntheticDescriptor d) {
		// time comparison: substitute local time element id with global one
		if (dynamicTree != null && ElementType.ELEMENT_DYNAMIC_TIME_COMPARISON.equals(e.getType())) {
			d.setElementId(dynamicTree.getElementByName(e.getName()).getId());
		}
	}

	private Collection<ElementWrapper> addChildInfo(SyntheticDescriptor d, ElementWrapper w, IElement[] children, IDimension paloDim, IDimension dynamicTree,
			boolean syntheticConsolidates) {
		Set<ElementWrapper> toConsider = new LinkedHashSet<>();
		for (IElement c : children) {
			if (c.getType() != null && c.getType().isDynamic() && c.getChildCount() == 0) {
				// an empty dynamic element (a ranking's class without members) adds nothing; taken for a leaf, it was looked
				// up in the cube's dimension, not found, and the whole query skipped as "incomplete"
				continue;
			}
			ElementWrapper cw = new ElementWrapper();
			cw.setElement(c);
			cw.setParentPath(w.getPath());
			if (!cw.isArteficial() || syntheticConsolidates) {
				if (c.getChildCount() == 0 || !syntheticConsolidates) {
					toConsider.add(cw);
					// add real palo child id to synthetic descriptor
					IElement paloElement = paloDim.getElementByName(c.getName());
					if (paloElement != null) {
						if (syntheticConsolidates) { // the leaf may also be under a consolidated child: both count
							Double weight = c.getWeight(w.getCalcElement());
							d.addChildWeight(paloElement.getId().intValue(), weight != null ? weight : 1.0);
						} else {
							d.addChildInfo(paloElement.getId().intValue(), c.getWeight(w.getCalcElement()));
						}
					}
				} else {
					// a consolidated child: its leaves, each with the product of the weights along its path, a leaf reached twice
					// (under two branches, or also as a child of its own) counted twice - as any consolidation and as fluxolap's
					// expand_to_base. Before 2026-11-10 every leaf got the weight of the first level only, and a leaf reached
					// twice kept one weight (plan olap-virtual-elements.md §12).
					Map<IElement, Double> leaves = new LinkedHashMap<>();
					collectLeaves(c, c.getWeight(w.getCalcElement()), leaves);
					for (Map.Entry<IElement, Double> leaf : leaves.entrySet()) {
						IElement l = leaf.getKey();
						IElement paloLeaf = paloDim.getElementByName(l.getName());
						if (paloLeaf == null) {
							continue; // no longer in the cube's dimension: nothing to add (getElementArray leaves it out as well)
						}
						d.addChildWeight(paloLeaf.getId().intValue(), leaf.getValue());
						ElementWrapper lw = new ElementWrapper();
						lw.setElement(l);
						toConsider.add(lw);
					}
				}
			}
		}
		return toConsider;
	}

	/** The leaves below {@code element} in its dynamic tree with their weight: {@code weight} times the weights along the path, summed per leaf. */
	static void collectLeaves(IElement element, Double weight, Map<IElement, Double> leaves) {
		double factor = weight != null ? weight : 1.0;
		for (IElement child : element.getChildren()) {
			Double childWeight = child.getWeight(element);
			double w = factor * (childWeight != null ? childWeight : 1.0);
			if (child.getChildCount() == 0) {
				if (child.getType() == null || !child.getType().isDynamic()) { // an empty dynamic element below is no leaf of the cube
					leaves.merge(child, w, Double::sum);
				}
			} else {
				collectLeaves(child, w, leaves);
			}
		}
	}

	private boolean isSyntheticConsolidates(IDimension dynamicTree) {
		return (dynamicTree != null && DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES.equals(dynamicTree.getType()));
	}

	private Collection<ElementWrapper> resolveArteficialPivotElements(ElementWrapper w, IDimension paloDim, Integer paloDimPos,
			Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions, IDimension dynamicTree) {
		boolean syntheticConsolidates = isSyntheticConsolidates(dynamicTree);
		Set<ElementWrapper> toConsider = new LinkedHashSet<>();
		if (!w.isArteficialCalc()) {
			toConsider.add(w);
		} else {
			SyntheticDescriptor d = new SyntheticDescriptor(paloDimPos, w.getCalcElement());
			checkTimeComparisonGlobal(dynamicTree, w.getElement(), d);
			List<SyntheticDescriptor> listPerDim = syntheticPivotDimensions.get(paloDimPos);
			if (listPerDim == null) {
				listPerDim = new ArrayList<>();
				syntheticPivotDimensions.put(paloDimPos, listPerDim);
			}
			if (!listPerDim.contains(d)) { // shown below two parents: counted once
				listPerDim.add(d);
			}
			toConsider.addAll(addChildInfo(d, w, w.getCalcElement().getChildren(), paloDim, dynamicTree, syntheticConsolidates));
			// force creation of synthetic descriptors for consolidated dynamics
			if (syntheticConsolidates)
				for (ElementWrapper cw : new ArrayList<>(toConsider)) {
					if (cw.getCalcElement().getChildCount() > 0) {
						resolveArteficialPivotElements(cw, paloDim, paloDimPos, syntheticPivotDimensions, dynamicTree);
					}
				}
			descriptorChildren.put(d, toConsider);
		}
		return toConsider;
	}

	private void getPaloElementsToConsider(IElement[][] elems, List<DynamicDimension> targetDimensions, IDimension[] dimensions,
			Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions, boolean axis) {
		for (int l = 0; l < targetDimensions.size(); l++) {
			String name = targetDimensions.get(l).getName();
			int k = dimPosLookup.get(name);
			IDimension paloDim = dimensions[k];
			DynamicDimension targetDimension = targetDimensions.get(l);
			Collection<ElementWrapper> calculationSelection = targetDimension.getSelectionHandler().getCalculationSelection();
			Set<ElementWrapper> toConsider = new HashSet<>();
			Set<ElementWrapper> direct = new LinkedHashSet<>();
			for (ElementWrapper w : calculationSelection) {
				IDimension dynamicTree = w.isArteficialCalc() ? targetDimension.getDynamicTree(w.getPath()[0]) : null;
				Collection<ElementWrapper> resolved = resolveArteficialPivotElements(w, paloDim, k, syntheticPivotDimensions, dynamicTree);
				toConsider.addAll(resolved);
				if (!w.isArteficialCalc() || (axis && gridOnly && !w.getCalcElement().isVisible())) {
					direct.addAll(resolved); // a real element, or the children of a dynamic element whose aggregate is dropped
				}
			}
			elems[k] = getElementArray(paloDim, toConsider);
			directElements[k] = direct;
		}
	}

	private IElement[][] getQueryElements(IDimension[] dimensions, List<DynamicDimension> filterDimensions, List<DynamicDimension> rowDimensions,
			List<DynamicDimension> columnDimensions, Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions) {
		IElement[][] elems = new IElement[dimensions.length][];
		@SuppressWarnings("unchecked")
		Collection<ElementWrapper>[] direct = new Collection[dimensions.length];
		directElements = direct;
		descriptorChildren = new IdentityHashMap<>();
		getPaloElementsToConsider(elems, filterDimensions, dimensions, syntheticPivotDimensions, false);
		getPaloElementsToConsider(elems, rowDimensions, dimensions, syntheticPivotDimensions, true);
		getPaloElementsToConsider(elems, columnDimensions, dimensions, syntheticPivotDimensions, true);
		if (gridOnly && !timeCompareActive) {
			dropHiddenAggregates(rowDimensions, columnDimensions, syntheticPivotDimensions);
		}
		return elems;
	}

	/**
	 * An invisible dynamic element on rows or columns (one that only opens its children, e.g. the days of a date dimension) has
	 * no row or column of its own: the layout skips it (GridGenerator), so its aggregate cells, and every combination of them
	 * with the other dimensions' dynamic elements, are never shown. They are not calculated; the children are queried as before.
	 * Kept: filters (there the element is the value), and everything in a query with a time comparison element (its prognosis
	 * reads the cells of the whole calculation selection, hidden history elements included). Before 2026-11-09 they were calculated: 0.4M of 4.2M cells
	 * and about a third of the synthetic pivot's time in the largest widget of a large production dashboard.
	 */
	private void dropHiddenAggregates(List<DynamicDimension> rowDimensions, List<DynamicDimension> columnDimensions,
			Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions) {
		List<DynamicDimension> axes = new ArrayList<>(rowDimensions);
		axes.addAll(columnDimensions);
		for (DynamicDimension dim : axes) {
			Integer pos = dimPosLookup.get(dim.getName());
			List<SyntheticDescriptor> list = syntheticPivotDimensions.get(pos);
			if (list == null) {
				continue;
			}
			list.removeIf(d -> !d.getElement().isVisible());
			if (list.isEmpty()) {
				syntheticPivotDimensions.remove(pos);
			}
		}
	}

	/**
	 * The dynamic elements of a query that sum (SUM, LEAVES) as virtual elements, summed by the OLAP engine in the read itself
	 * instead of by {@link #calculateSynteticPivot} over their children's cells (plan {@code olap-virtual-elements.md}): per cube
	 * dimension the descriptors, each with its child weights as they are (nested dynamic elements already flattened by
	 * {@link #addChildInfo}), so the values are those of the pivot. The other descriptors (AVG, STD, MIN, MAX, SCRIPT) go to
	 * {@code rest}: the pivot calculates them as before, on the cells the read returns - their children read as real elements,
	 * the summing dimensions already summed. The pivot applies the operations in {@link ElementOperation} order, SUM first, so
	 * summing first in the read is the same order. Null (the pivot calculates everything) unless the switch is on, the cube can
	 * read virtual elements ({@link JocCapability#VIRTUAL_ELEMENTS}), there is no time comparison and at least one descriptor sums.
	 */
	private VirtualElement[][] toVirtualElements(Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions, int dimensionCount,
			Map<Integer, List<SyntheticDescriptor>> rest) {
		if (!virtualElements || syntheticPivotDimensions.isEmpty() || timeCompareActive || !cube.supports(JocCapability.VIRTUAL_ELEMENTS)) {
			return null;
		}
		VirtualElement[][] result = new VirtualElement[dimensionCount][];
		boolean any = false;
		for (Map.Entry<Integer, List<SyntheticDescriptor>> entry : syntheticPivotDimensions.entrySet()) {
			List<VirtualElement> list = new ArrayList<>();
			for (SyntheticDescriptor d : entry.getValue()) {
				IElement e = d.getElement();
				ElementOperation op = e.getAggOperation();
				if ((op != ElementOperation.SUM && op != ElementOperation.LEAVES) || ElementType.ELEMENT_DYNAMIC_TIME_COMPARISON.equals(e.getType())) {
					rest.computeIfAbsent(entry.getKey(), k -> new ArrayList<>()).add(d);
					continue;
				}
				int[] children = new int[d.childWeights.size()];
				double[] weights = new double[children.length];
				int i = 0;
				for (Map.Entry<Integer, Double> c : d.childWeights.entrySet()) {
					children[i] = c.getKey();
					weights[i++] = c.getValue() != null ? c.getValue() : 1.0;
				}
				list.add(new VirtualElement(d.getElementId().intValue(), e.getName(), children, weights));
			}
			if (!list.isEmpty()) {
				result[entry.getKey()] = list.toArray(VirtualElement[]::new);
				any = true;
			}
		}
		if (!any) {
			rest.clear();
			return null;
		}
		return result;
	}

	private boolean checkSynReuse(Map<Integer, List<SyntheticDescriptor>> current) {
		boolean match = Objects.equals(current, lastSynDef);
		lastSynDef = current;
		log.debug("Filter match:" + match);
		return match;
	}

	private boolean hasIncompleteDimensionSelection(IElement[][] elems, IDimension[] dimensions) {
		for (int i = 0; i < elems.length; i++) {
			IElement[] selected = elems[i];
			if (selected == null || selected.length == 0) {
				IDimension dim = dimensions != null && i < dimensions.length ? dimensions[i] : null;
				String dimName = dim != null ? dim.getName() : String.valueOf(i);
				String message = "No element selected for dimension '" + dimName + "'. Query skipped.";
				log.warn(message);
				return true;
			}
			for (IElement element : selected) {
				if (element == null) {
					IDimension dim = dimensions != null && i < dimensions.length ? dimensions[i] : null;
					String dimName = dim != null ? dim.getName() : String.valueOf(i);
					String message = "Incomplete selection for dimension '" + dimName + "'. Query skipped.";
					log.warn(message);
					return true;
				}
			}
		}
		return false;
	}

	private boolean queryData(List<DynamicDimension> filterDimensions, List<DynamicDimension> rowDimensions, List<DynamicDimension> columnDimensions,
			CellsUtil target, IDimension[] dimensions, boolean checkChache, Integer rootSynDim) {
		Map<Integer, List<SyntheticDescriptor>> syntheticPivotDimensions = new LinkedHashMap<>();
		IElement[][] elems = getQueryElements(dimensions, filterDimensions, rowDimensions, columnDimensions, syntheticPivotDimensions);
		if (hasIncompleteDimensionSelection(elems, dimensions)) {
			cellCacheKeys = null; // the result is empty
			cellsReused = false;
			return false;
		}
		Map<Integer, List<SyntheticDescriptor>> pivot = new LinkedHashMap<>(); // what the pivot still calculates besides virtual elements
		VirtualElement[][] virtuals = rootSynDim == null ? toVirtualElements(syntheticPivotDimensions, dimensions.length, pivot) : null;
		if (virtuals != null) {
			IElement[][] direct = new IElement[dimensions.length][];
			for (int k = 0; k < dimensions.length; k++) {
				Collection<ElementWrapper> read = directElements[k];
				if (read != null && pivot.containsKey(k)) {
					read = new LinkedHashSet<>(read);
					for (SyntheticDescriptor d : pivot.get(k)) {
						read.addAll(descriptorChildren.getOrDefault(d, List.of())); // the pivot needs their children's cells
					}
				}
				direct[k] = read == null ? elems[k] : getElementArray(dimensions[k], read);
				if (direct[k].length == 0 && virtuals[k] == null) {
					virtuals = null; // nothing to read in a dimension: an empty area would mean all its elements
					break;
				}
			}
			if (virtuals != null) {
				elems = direct;
				log.debug("Virtual elements: {}, with the pivot: {}", Arrays.stream(virtuals).mapToInt(v -> v == null ? 0 : v.length).sum(),
						pivot.values().stream().mapToInt(List::size).sum());
			}
		}
		if (checkChache && checkSynReuse(syntheticPivotDimensions) && isCellCached(elems, virtuals)) {
			log.info("reusing cached data.");
			cellsReused = true;
			return true; // reuse last data from server
		} else {
			log.debug("asking olap for data.");
			cellCacheKeys = null; // until the cells are there: a stopped or failed read must not vouch for the former ones
			cellsReused = false;
			// do cell export
			CellExportContext exContext = new CellExportContext(ICube.CellsExportType.BOTH, 10000, true, false, true);
			exContext.setReadControl(readControl);
			exContext.setVirtualElements(virtuals);
			if (readControl != null) {
				readControl.check(); // between the reads of a time comparison, and for backends that can't stop a read themselves
			}
			ICellsExporter result = cube.getCellsExporter(elems, exContext);
			// sized once for the export's cells where the backend knows their number (17.7 million entries grown step by step)
			Map<List<Integer>, ICell> cells = target.lookupFor(result.getCellCountHint());
			ICell exCell;
			Double zero = Double.valueOf(0);
			int seen = 0;
			while (result.hasNext()) {
				if (readControl != null && (++seen & 0xFFFF) == 0) {
					readControl.check(); // a cancel after the engine's scan: millions of cells take seconds here too
				}
				exCell = result.next();
				if (zero.equals(exCell.getValue())) {
					continue;
				}
				List<Integer> cellPathAsList = exCell.getPathIds();
				cells.put(cellPathAsList, exCell);
			}
			if (readControl != null) {
				readControl.check();
			}
			calculateSynteticPivot(dimensions, virtuals == null ? syntheticPivotDimensions : pivot, cells, rootSynDim);
			if (checkChache) { // one of several reads of a time comparison is only a part
				updateCellCacheKeys(elems, virtuals);
			}
			return false;
		}
	}

	private CellsUtil queryTimeCompareData(List<TimeCompareElement> timeCompares, CellsUtil cellsResult, IDimension[] cubeDimensions,
			List<DynamicDimension> filterDimensions, List<DynamicDimension> rowDimensions, List<DynamicDimension> columnDimensions) {
		DynamicDimension refDim = dimensionLookup.get(timeCompares.get(0).getReferenceDimension());
		if (refDim != null) {
			List<TimeCompareElement> tcs = timeCompares.stream().filter(t -> t.getReferenceDimension().equals(refDim.getName())).collect(Collectors.toList());
			Integer timeDimPos = dimPosLookup.get(tcs.get(0).getDynamicDimension().getName());
			int rowIndex = rowDimensions.indexOf(refDim);
			int colIndex = columnDimensions.indexOf(refDim);
			if (rowIndex >= 0 || colIndex >= 0) {
				List<DynamicDimension> parallelSelection = refDim.splitSelection(MAXQUERIES);
				if (parallelSelection.stream().mapToInt(d -> d.getSelectionHandler().getSelectedElementObjects().size()).sum() < refDim.getSelectionHandler()
						.getSelectedElementObjects().size()) {
					dataOmmitted = true; // the user is told
				}
				tcs.forEach(t -> t.calculateDaysOffset(parallelSelection.stream()
						.map(d -> d.getSelectionHandler().getSelectedElementObjects().iterator().next()).collect(Collectors.toList())));
				if (rowIndex >= 0) {// we go parallel on row dim
					List<DynamicDimension> rowDimensionsParallel = new ArrayList<>(rowDimensions);
					for (DynamicDimension parallelRow : parallelSelection) {
						ElementWrapper w = parallelRow.getSelectionHandler().getSelectedElementObjects().iterator().next();
						tcs.forEach(t -> t.setReferenceElement(w.getElement()));
						rowDimensionsParallel.set(rowIndex, parallelRow);
						CellsUtil local = new CellsUtil(new HashMap<>());
						queryData(filterDimensions, rowDimensionsParallel, columnDimensions, local, cubeDimensions, false, timeDimPos);
						Map<List<Integer>, ICell> localCells = local.getLookup();
						localCells.values().stream().filter(c -> c.getCalculationType() > 0).forEach(c -> c.getValue()); // force calculation of local aggregate cells
						cellsResult.getLookup().putAll(localCells);
					}
					if (readControl != null) {
						readControl.check(); // before the prognosis, which reads no cells itself
					}
					tcs.stream().filter(t -> t.isPrognosis()).forEach(t -> t.doPrognosis(dimensionLookup.values(), cellsResult.getLookup(), dimPosLookup));
					return cellsResult;
				}

				if (colIndex >= 0) {// we go parallel on col dim
					List<DynamicDimension> columnDimensionsParallel = new ArrayList<>(columnDimensions);
					for (DynamicDimension parallelCol : parallelSelection) {
						ElementWrapper w = parallelCol.getSelectionHandler().getSelectedElementObjects().iterator().next();
						tcs.forEach(t -> t.setReferenceElement(w.getElement()));
						columnDimensionsParallel.set(colIndex, parallelCol);
						CellsUtil local = new CellsUtil(new HashMap<>());
						queryData(filterDimensions, rowDimensions, columnDimensionsParallel, local, cubeDimensions, false, timeDimPos);
						Map<List<Integer>, ICell> localCells = local.getLookup();
						localCells.values().stream().filter(c -> c.getCalculationType() > 0).forEach(c -> c.getValue()); // force calculation of local aggregate cells
						cellsResult.getLookup().putAll(localCells);
					}
					if (readControl != null) {
						readControl.check(); // before the prognosis, which reads no cells itself
					}
					tcs.stream().filter(t -> t.isPrognosis()).forEach(t -> t.doPrognosis(dimensionLookup.values(), cellsResult.getLookup(), dimPosLookup));
					return cellsResult;
				}
			} else {
				int filterIndex = filterDimensions.indexOf(refDim);
				if (filterIndex >= 0) { // we have single filter element to handle
					ElementWrapper w = refDim.getSelectionHandler().getSelectedFilterElement();
					tcs.forEach(t -> {
						t.calculateDaysOffset(Arrays.asList(w));
						t.setReferenceElement(w.getElement());
					});
					queryData(filterDimensions, rowDimensions, columnDimensions, cellsResult, cubeDimensions, false, timeDimPos);
					if (readControl != null) {
						readControl.check(); // before the prognosis, which reads no cells itself
					}
					tcs.stream().filter(t -> t.isPrognosis()).forEach(t -> t.doPrognosis(dimensionLookup.values(), cellsResult.getLookup(), dimPosLookup));
					return cellsResult;
				}
			}
		}
		// not present in either rows or columns: we do normal processing
		return null;
	}

	private CellsUtil queryData(List<DynamicDimension> filterDimensions, List<DynamicDimension> rowDimensions, List<DynamicDimension> columnDimensions) {
		// ranking elements first: their members come from a read of their own (plan olap-abc-analysis.md)
		long rankingStart = System.nanoTime();
		if (rankings && new RankingResolver(cube, numberFormat, locale, readControl).resolve(filterDimensions, rowDimensions, columnDimensions)) {
			long resolved = System.nanoTime();
			prepareSelections(); // the selections now hold the calculated trees
			log.debug("Rankings resolved in {} ms, selections prepared again in {} ms", (resolved - rankingStart) / 1_000_000,
					(System.nanoTime() - resolved) / 1_000_000);
		}
		CellsUtil cellsResult = new CellsUtil(new HashMap<List<Integer>, ICell>()); // lookup will be filled below...
		IDimension[] dimensions = cube.getDimensions();

		// special cases
		List<TimeCompareElement> timeCompares = checkTimeCompareElement(dimensionLookup.values());
		timeCompareActive = !timeCompares.isEmpty();
		if (!timeCompares.isEmpty()) {
			CellsUtil result = queryTimeCompareData(timeCompares, cellsResult, dimensions, filterDimensions, rowDimensions, columnDimensions);
			if (result != null) {
				return result;
			}
			// conditions don't apply -> do normal processing
		}
		// normal case
		return queryData(filterDimensions, rowDimensions, columnDimensions, cellsResult, dimensions, true, null) ? this.cells : cellsResult;
	}

	/**
	 * The cells of the current selection without building the grid, for callers that look single cells up: the client
	 * API's cell reads. The keys are the element ids per cube dimension that the selected wrappers carry after
	 * {@link #refresh} ({@code ElementWrapper.getPaloElementId()}), dynamic elements included; empty and zero cells
	 * are absent.
	 */
	public CellsUtil queryCells() {
		OlapTransferTarget.noteAccess(cube);
		cells = queryData(filterDimensions, rowDimensions, columnDimensions);
		return cells;
	}

	private List<TimeCompareElement> checkTimeCompareElement(Collection<DynamicDimension> dimensions) {
		List<TimeCompareElement> result = new ArrayList<TimeCompareElement>();
		for (DynamicDimension d : dimensions) {
			if (d.getManagedDimension().isTimeDimension()) {
				for (ElementWrapper w : d.getSelectionHandler().getCalculationSelection()) {
					if (ElementType.ELEMENT_DYNAMIC_TIME_COMPARISON.equals(w.getElement().getType()) && w.getElement().getScript() != null) { // time compare element
						TimeCompareElement comp = new TimeCompareElement(d, w.getElement().getScript(), w.getElement().getOperation());
						comp.setMasterId(w.getElement().getId());
						w.setSubstitueCalc(comp);
						result.add(comp);
					}
				}
			}
		}
		return result;
	}

	public boolean isDataOmmitted() {
		return dataOmmitted;
	}

	/** What stopped the last {@link #getData()} before it was complete (the rows so far are returned), or null. */
	public Throwable getCalculationFailure() {
		return calculationFailure;
	}

	/** The last {@link #getData()} left data rows out: more than {@link #MAXROWS}. */
	public boolean isRowsOmmitted() {
		return rowsOmmitted;
	}

	public ZeroSupMode getZeroSupMode() {
		return zeroSupMode;
	}

	public void setZeroSupMode(ZeroSupMode zeroSupMode) {
		this.zeroSupMode = zeroSupMode;
	}

	public boolean isRandomize() {
		return randomize;
	}

	public void setRandomize(boolean randomize) {
		this.randomize = randomize;
	}

	private Double checkRandomize(Double value) {
		if (value != null && randomize) {
			value = value * random.nextDouble() * 2; // scale beetween 0 and 2
		}
		return value;
	}
}

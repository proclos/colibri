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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;

import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.etl.HeaderColumn.ColumnRole;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class OlapDataUtil {

	private static final Logger log = LogManager.getLogger(OlapDataUtil.class);

	private class SortInfo {
		Integer index;
		Integer subindex;
		Integer type;

		public SortInfo(Integer index, Integer subindex, Integer type) {
			this.index = index;
			this.subindex = subindex;
			this.type = type;
		}
	}

	private class SortCriterion {
		SortInfo sortInfo;
		boolean reverseOrder;

		public SortCriterion(SortInfo sortInfo, boolean reverseOrder) {
			this.sortInfo = sortInfo;
			this.reverseOrder = reverseOrder;
		}
	}

	private List<OlapDataRow> data;
	private List<DynamicDimension> rowDimensions;
	private List<DynamicDimension> columnDimensions;
	private String filter;
	private List<OpenedNode> openedNodes = new ArrayList<>();

	/**
	 * A row element opened while searching: the rows below it are shown whatever the search text. {@code dimension} is the
	 * index of its row dimension, {@code block} the paths of the outer row dimensions' elements of the row it was opened in.
	 */
	public record OpenedNode(int dimension, List<String> block, List<String> path) {

		boolean contains(OlapDataRow r, boolean orSelf) {
			ElementInfo[] infos = r.getDimensionElementInfos();
			if (infos == null || infos.length <= dimension || infos[dimension] == null || infos[dimension].getElementWrapper() == null) {
				return false;
			}
			for (int k = 0; k < dimension; k++) {
				if (infos[k] == null || !Objects.equals(infos[k].getPath(), block.get(k))) {
					return false;
				}
			}
			String[] p = infos[dimension].getElementWrapper().getPath();
			if (p.length < path.size() || (p.length == path.size() && !orSelf)) {
				return false;
			}
			for (int k = 0; k < path.size(); k++) {
				if (!p[k].equals(path.get(k))) {
					return false;
				}
			}
			return true;
		}

		/** the node of a row's row-dimension element */
		public static OpenedNode of(OlapDataRow r, int dimension) {
			ElementInfo[] infos = r.getDimensionElementInfos();
			List<String> block = new ArrayList<>();
			for (int k = 0; k < dimension; k++) {
				block.add(infos[k].getPath());
			}
			return new OpenedNode(dimension, block, Arrays.asList(infos[dimension].getElementWrapper().getPath()));
		}

		/** true if {@code other} is this node or lies below it */
		public boolean covers(OpenedNode other) {
			if (other.dimension != dimension || !other.block.equals(block) || other.path.size() < path.size()) {
				return false;
			}
			return other.path.subList(0, path.size()).equals(path);
		}
	}
	private Map<String, Boolean> sortMap;
	private boolean enabled = true;
	private int maxRows = 0;
	/** The rows the last {@link #getData()} left out at {@link #maxRows}, in the order shown (see {@link #getCutRows()}). */
	private List<OlapDataRow> cutRows = new ArrayList<>();
	private CellsUtil cells;
	private OlapDataRow sumRow = null;

	public OlapDataUtil(List<OlapDataRow> data, List<DynamicDimension> rowDimensions, List<DynamicDimension> columnDimensions, CellsUtil cells) {
		this.data = data;
		this.rowDimensions = rowDimensions;
		this.columnDimensions = columnDimensions;
		this.cells = cells;
	}

	private Object getSortValue(SortInfo sortInfo, OlapDataRow row) {
		switch (sortInfo.type) {
			case 0: {
				return row.getRawValue(sortInfo.index);
			}
			case 1: {
				IElement e = row.getDimensionElementInfos()[sortInfo.index].getElement();
				if (e != null) {
					IAttribute a = rowDimensions.get(sortInfo.index).getSelectionHandler().getAttribute();
					if (a != null) {
						List<String> attList = a instanceof SyntheticAttribute ? ((SyntheticAttribute) a).evaluateSortList(e) : a.evaluateList(e);
						if (sortInfo.subindex < attList.size()) {
							return attList.get(sortInfo.subindex);
						}
					}
					return e.getName();
				}
			}
			default:
				break;
		}
		return null;
	}

	private SortInfo getSortColumn(JSONObject sortKey) {
		int type = sortKey.getInt("type");
		JSONObject dimInfo = sortKey.optJSONObject("dim");
		switch (type) {
			case 0: {
				int k = rowDimensions.size();
				for (int i = 0; i < columnDimensions.size(); i++) {
					String dimName = columnDimensions.get(i).getManagedDimension().getName();
					String colPart = dimInfo.optString(dimName);
					if (!StringUtils.isEmpty(colPart)) {
						for (int j = k; j < data.get(i).getDimensionElementInfos().length; j++) {
							if (data.get(i).getDimensionElementInfos()[j].getPath().equals(colPart)) {
								k = j;
								break;
							}
						}
					}
				}
				return new SortInfo(k - rowDimensions.size(), 0, type);
			}
			case 1: {
				for (int i = 0; i < rowDimensions.size(); i++) {
					DynamicDimension d = rowDimensions.get(i);
					if (dimInfo.has(d.getManagedDimension().getName())) {
						Integer rowPart = dimInfo.getInt(d.getManagedDimension().getName());
						return new SortInfo(i, rowPart, type);
					}
				}
			}
			default:
				break;
		}
		return null;
	}

	private void blockSort(int i, String lastKey, List<OlapDataRow> toBeSorted, List<OlapDataRow> handledByDimension, Map<String, List<OlapDataRow>> sorted,
			List<SortCriterion> sortCriteria) {
		TreeManager sortTree = new TreeManager("sorter");
		IAttribute rowAttribute = new Attribute("rowField", ElementType.ELEMENT_STRING);
		for (int k = 0; k < sortCriteria.size(); k++) {
			sortTree.addAttribute("sortField" + k, ElementType.ELEMENT_NUMERIC);
		}
		sortTree.addAttribute(rowAttribute.getName(), rowAttribute.getType());
		sortTree.setAutoCommit(false);
		List<Tuple<String, String>> toConsoldate = new ArrayList<>();
		for (OlapDataRow r : toBeSorted) {
			String[] elementPath = PaloLibUtil.stringPathToStringArray(r.getDimensionElementInfos()[i].getPath());
			String elementName = r.getDimensionElementInfos()[i].getPath();
			String parentName = elementPath.length > 1 ? PaloLibUtil.pathArrayToString(Arrays.copyOfRange(elementPath, 0, elementPath.length - 1)) : null;
			IElement e = sortTree.addBaseElement(elementName, ElementType.ELEMENT_STRING);
			for (int k = 0; k < sortCriteria.size(); k++) {
				sortTree.addAttributeValue(sortTree.getAttributeByName("sortField" + k), e, getSortValue(sortCriteria.get(k).sortInfo, r));
			}
			sortTree.addAttributeValue(rowAttribute, e, r);
			if (!StringUtils.isEmpty(parentName)) {
				toConsoldate.add(new Tuple<String, String>(parentName, elementName));
			}
		}
		for (Tuple<String, String> c : toConsoldate) {
			sortTree.addConsolidation(sortTree.getElement(c.getFirst()), sortTree.getElement(c.getSecond()), 1.0);
		}
		sortTree.commitAttributeValues();
		sortTree.commitConsolidations();
		Map<String, Boolean> sortDefinition = new LinkedHashMap<>();
		for (int k = 0; k < sortCriteria.size(); k++) {
			sortDefinition.put("sortField" + k, sortCriteria.get(k).reverseOrder);
		}
		sortTree.sort(sortDefinition, true, false);
		List<OlapDataRow> blockSorted = new ArrayList<>();
		for (IElement e : sortTree.getRootElements()) {
			List<ITreeElement> descendants = sortTree.getDescendants(e, true);
			for (IElement d : descendants) {
				OlapDataRow r = (OlapDataRow) d.getAttributeValue(rowAttribute);
				blockSorted.add(r);
			}
		}
		if (i != 0) { // do not handle top line on dependent dimension. top line is handled always by parent preceding dimension
			List<OlapDataRow> subList = blockSorted.subList(1, blockSorted.size());
			if (subList.size() > 0) {
				sorted.put(lastKey, subList);
				handledByDimension.addAll(subList);
			}
		} else {
			sorted.put(lastKey, blockSorted);
		}
	}

	private String getKey(String name, String path) {
		return name + ":" + path + ";";
	}

	private String getBlockKey(int i, OlapDataRow r) {
		StringBuilder b = new StringBuilder();
		for (int j = 0; j < i; j++) {
			b.append(getKey(rowDimensions.get(j).getName(), r.getDimensionElementInfos()[j].getPath()));
		}
		return b.toString();
	}

	/**
	 * The sort settings as criteria. Settings that cannot be read (a stored sort column that is no valid key) are
	 * dropped with a warning: the data is shown unsorted instead of not at all.
	 */
	private List<SortCriterion> getSortCriteria(Map<String, Boolean> sortMap) {
		List<SortCriterion> sortCriteria = new ArrayList<>();
		try {
			for (Map.Entry<String, Boolean> entry : sortMap.entrySet()) {
				SortInfo sortInfo = getSortColumn(new JSONObject(entry.getKey()));
				if (sortInfo != null) {
					sortCriteria.add(new SortCriterion(sortInfo, Boolean.TRUE.equals(entry.getValue())));
				}
			}
		} catch (RuntimeException e) {
			log.warn("Sort settings " + sortMap.keySet() + " cannot be read, showing the data unsorted: " + Errors.describe(e), Errors.internal(e));
			sortMap.clear(); // warn once, not with every read of the data
			return new ArrayList<>();
		}
		return sortCriteria;
	}

	private List<OlapDataRow> sortByColumn(List<SortCriterion> sortCriteria, List<OlapDataRow> dataCopy) {
		if (!sortCriteria.isEmpty() && dataCopy.size() > columnDimensions.size() && rowDimensions.size() > 0) { // we actually have data to be sorted
			Map<String, List<OlapDataRow>> sorted = new HashMap<>();
			for (int i = rowDimensions.size() - 1; i >= 0; i--) {
				int yOffset = columnDimensions.size();
				String lastParentKey = null;
				String lastKey = null;
				List<OlapDataRow> toBeSorted = new ArrayList<>();
				List<OlapDataRow> handledByDimension = new ArrayList<>();
				for (int y = yOffset; y < dataCopy.size(); y++) {
					String parentKey = getBlockKey(i, dataCopy.get(y));
					String key = getKey(rowDimensions.get(i).getName(), dataCopy.get(y).getDimensionElementInfos()[i].getPath());
					if (!parentKey.equals(lastParentKey)) {
						if (toBeSorted.size() > 1) {
							blockSort(i, lastParentKey, toBeSorted, handledByDimension, sorted, sortCriteria);
						}
						toBeSorted.clear();
						lastParentKey = parentKey;
						lastKey = null;
					}
					if (!key.equals(lastKey)) {
						toBeSorted.add(dataCopy.get(y));
					}
					lastKey = key;
				}
				if (toBeSorted.size() > 1) { // final block
					blockSort(i, lastParentKey, toBeSorted, handledByDimension, sorted, sortCriteria);
				} else if (i == 0) { // do not loose single line of first dimension
					sorted.put(lastParentKey, toBeSorted);
				}
				dataCopy.removeAll(new HashSet<>(handledByDimension)); // a list would be searched once per row
			}
			List<OlapDataRow> result = new ArrayList<>();
			for (int i = 0; i < columnDimensions.size(); i++) {
				result.add(dataCopy.get(i));
			}
			List<OlapDataRow> rows = sorted.get(""); // root
			if (rowDimensions.size() > 1) {
				for (OlapDataRow row : rows) {
					List<OlapDataRow> block = new ArrayList<>();
					block.add(row);
					for (int i = 1; i < rowDimensions.size(); i++) {
						List<OlapDataRow> newBlock = new ArrayList<>();
						for (OlapDataRow r : block) {
							newBlock.add(r);
							String key = getBlockKey(i, r);
							List<OlapDataRow> insertBlock = sorted.get(key);
							if (insertBlock != null) {
								newBlock.addAll(insertBlock);
							}
						}
						block = newBlock;
					}
					result.addAll(block);
				}
			} else {
				result.addAll(rows);
			}
			return result;
		}
		return dataCopy;
	}

	/**
	 * Per outer row dimension, whether the row only repeats the label of the row before: it and all dimensions before it are the
	 * same. An equal label in another block is shown again.
	 */
	static boolean[] repeats(String[] before, String[] row) {
		boolean[] result = new boolean[row.length];
		boolean same = before != null;
		for (int i = 0; i < row.length; i++) {
			same = same && before[i] != null && before[i].equals(row[i]);
			result[i] = same;
		}
		return result;
	}

	public List<OlapDataRow> fixRowPlaceholders(List<OlapDataRow> data) {
		if (rowDimensions.size() > 1) {
			String[] before = null;
			for (OlapDataRow r : data.subList(Math.min(columnDimensions.size(), data.size()), data.size())) {
				String[] paths = new String[rowDimensions.size() - 1];
				for (int i = 0; i < paths.length; i++) {
					paths[i] = r.getDimensionElementInfos()[i].getPath();
				}
				boolean[] repeats = repeats(before, paths);
				for (int i = 0; i < paths.length; i++) {
					r.getDimensionElementInfos()[i].setPlaceholder(repeats[i]);
				}
				before = paths;
				r.resetInfo(); // a row shown before has its labels already
			}
		}
		return data;
	}

	private List<OlapDataRow> getSubList(List<OlapDataRow> fullList) {
		if (maxRows <= 0 || (maxRows + columnDimensions.size()) > fullList.size()) {
			return fullList;
		} else {
			return fullList.subList(0, maxRows + columnDimensions.size());
		}
	}

	public boolean isFiltering() {
		return getFilter() != null && getFilter().length() >= 2;
	}

	private List<OlapDataRow> filter(List<OlapDataRow> toFilter) {
		if (isFiltering()) {
			List<OlapDataRow> result = new ArrayList<OlapDataRow>();
			for (int y = 0; y < columnDimensions.size(); y++) { // header take always
				result.add(toFilter.get(y).copyOf());
			}
			// --- combine space-seperated seach Values (AND) ---
			String searchValues[] = getFilter().split(" ");

			for (int y = columnDimensions.size(); y < toFilter.size(); y++) {
				OlapDataRow r = toFilter.get(y);
				boolean match = openedNodes.stream().anyMatch(n -> n.contains(r, false)); // below a node opened while searching
				for (int i = 0; i < rowDimensions.size() && !match; i++) {
					DynamicDimension w = rowDimensions.get(i);
					IAttribute a = w.getSelectionHandler().getAttribute();
					Object value = a != null ? a.evaluate(r.getDimensionElementInfos()[i].getElement()) : r.getDimensionElementInfos()[i];

					// --- combine space-seperated seach Values (AND) ---
					int N_matches = 0;
					for (String s : searchValues) {
						if (value != null && value.toString().toLowerCase().contains(s.toLowerCase())) {
							N_matches++;
						}
					}
					if (N_matches == searchValues.length) {
						match = true;
						break;
					}
				}
				if (match) {
					OlapDataRow copy = r.copyOf();
					result.add(copy);
				}
			}
			return result;
		}
		return toFilter;
	}

	private Set<String> buildSelectionLookup(DynamicDimension cd) {
		Set<String> selectionLookup = new HashSet<>();
		// through the dimension: it expands again when a recalculation of its managed dimension reset the expanded selection
		// (null), which a table search on such a widget hit with a NullPointerException
		for (ElementWrapper w : cd.getExpandedSelection().getSelectedElementObjects()) {
			if (w.getElement().isVisible()) {
				selectionLookup.add(w.getElement().getName());
			}
		}
		return selectionLookup;
	}

	private Integer calculateLevel(ElementWrapper w, Set<String> selectionLookup) {
		int level = 0;
		if (w != null) {
			String[] path = w.getParentPath();
			for (int i = path.length - 1; i >= 0; i--) {
				if (selectionLookup.contains(path[i])) {
					level++;
				} else {
					break;
				}
			}
		}
		return level;
	}

	private List<OlapDataRow> fixLevels(List<OlapDataRow> data) {
		for (int y = 0; y < columnDimensions.size(); y++) {
			DynamicDimension cd = columnDimensions.get(y);
			Set<String> selectionLookup = buildSelectionLookup(cd);
			for (ElementInfo info : data.get(y).getDimensionElementInfos()) {
				if (info.getElementWrapper() != null) {
					info.setLevel(calculateLevel(info.getElementWrapper(), selectionLookup));
				}
			}
		}
		for (int x = 0; x < rowDimensions.size(); x++) {
			DynamicDimension cd = rowDimensions.get(x);
			Set<String> selectionLookup = new HashSet<>();
			if (!isFiltering()) { // in case of filtering we do not want to adjust levels based on selection, because selection is not relevant for filtered result
				selectionLookup = buildSelectionLookup(cd);
			} else {
				selectionLookup = new HashSet<>();
				for (int i = columnDimensions.size(); i < data.size(); i++) {
					ElementInfo info = data.get(i).getDimensionElementInfos()[x];
					selectionLookup.add(info.getElementWrapper().getElement().getName());
				}
			}
			for (int i = columnDimensions.size(); i < data.size(); i++) {
				ElementInfo info = data.get(i).getDimensionElementInfos()[x];
				info.setLevel(calculateLevel(info.getElementWrapper(), selectionLookup));
			}
		}
		return data;
	}

	public OlapDataRow getSumRow(List<OlapDataRow> data) {
		if (sumRow == null) {
			// build sum row if not on top level
			if (data.size() > columnDimensions.size()) { // we actually have data
				data = new ArrayList<>(data); // do not modify original list
				Collection<HeaderColumn> columns = data.get(0).getHeader().values();
				Long rowColumns = columns.stream().filter(c -> ColumnRole.ROW.equals(c.getRole())).count();
				int dataColumns = columns.size() - rowColumns.intValue();
				List<CellContent> numberList = new ArrayList<>(dataColumns);
				for (int x = 0; x < dataColumns; x++) {
					numberList.add(new CellContent(0.0, cells.getFormat(), null));
				}
				boolean[] hasAction = new boolean[rowDimensions.size()];
				Arrays.fill(hasAction, false);
				for (int i = columnDimensions.size(); i < data.size(); i++) {
					OlapDataRow r = data.get(i);
					boolean isSumable = true;
					for (int j = 0; j < rowDimensions.size(); j++) {
						if (r.getLevel(j) > 0) {
							isSumable = false;
							break;
						}
					}
					if (isSumable) {
						if (sumRow == null) {
							sumRow = new OlapDataRow();
							sumRow.setData(Arrays.copyOf(r.getData(), r.getData().length));
						}
						for (int j = rowColumns.intValue(); j < columns.size(); j++) {
							if (r.isData(j)) {
								int index = j - rowColumns.intValue();
								CellContent t = r.getCellContent(index);
								CellContent existing = numberList.get(index);
								existing.setValue(existing.getValue() + CellsUtil.getNumericValue(t.getValue()));
								existing.setFormat(t.getFormat());
							}
						}
					}
				}
				if (sumRow != null) {
					for (int j = 0; j < rowColumns.intValue(); j++) {
						sumRow.getData()[j] = null;
					}
					for (int j = rowColumns.intValue(); j < columns.size(); j++) {
						int index = j - rowColumns.intValue();
						CellContent t = numberList.get(index);
						sumRow.getData()[j] = CellsUtil.getFormattedValue(t.getValue(), t.getFormat());
					}
					sumRow.setRawValues(numberList);
					sumRow.setId(Long.valueOf(this.data.size())); // use global data here
					sumRow.setHeader(this.data.get(0).getHeader());
					sumRow.getData()[0] = "Σ";
				}
			}
		}
		return sumRow;
	}

	public List<OlapDataRow> getData() {
		List<OlapDataRow> result = data;
		if (enabled) {
			result = filter(data);
			if (!sortMap.isEmpty() && data.size() > columnDimensions.size()) {
				List<SortCriterion> sortCriteria = getSortCriteria(sortMap);
				if (!sortCriteria.isEmpty()) {
					result = sortByColumn(sortCriteria, new ArrayList<>(result));
				}
			}
			List<OlapDataRow> full = result;
			result = getSubList(result); // after the sorting: the first rows in the order shown
			cutRows = result.size() < full.size() ? new ArrayList<>(full.subList(result.size(), full.size())) : new ArrayList<>();
			if (!cutRows.isEmpty() && columnDimensions.size() <= result.size()) {
				// their levels as for the rows shown, for a widget's row level (Chart: the "Rest", the bottom rows)
				List<OlapDataRow> withHeader = new ArrayList<>(result.subList(0, columnDimensions.size()));
				withHeader.addAll(cutRows);
				fixLevels(withHeader);
			}
			for (int i = 0; i < result.size(); i++) { // the UI finds a row by its position, also after a sorting was taken back
				result.get(i).setId(Long.valueOf(i));
			}
			return fixLevels(fixRowPlaceholders(result));
		} else {
			return data;
		}
	}

	public String getFilter() {
		return filter;
	}

	public void setFilter(String filter) {
		this.filter = filter;
	}

	/** the row elements opened while searching (see {@link OpenedNode}) */
	public List<OpenedNode> getOpenedNodes() {
		return openedNodes;
	}

	public void setOpenedNodes(List<OpenedNode> openedNodes) {
		this.openedNodes = openedNodes != null ? openedNodes : new ArrayList<>();
	}

	public Map<String, Boolean> getSortMap() {
		return sortMap;
	}

	public void setSortMap(Map<String, Boolean> sortMap) {
		this.sortMap = sortMap;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public void setMaxRows(int maxRows) {
		this.maxRows = maxRows;
	}

	/**
	 * The data rows the View's row limit (maxRows) left out of the last {@link #getData()}, sorted and filtered as the
	 * rows shown; empty without a cut. A dashboard widget draws on them: a chart that sums its rows adds them as its
	 * "Rest", a bottom list ("lowest n") looks for its rows among all of them (Chart).
	 */
	public List<OlapDataRow> getCutRows() {
		return cutRows;
	}

}

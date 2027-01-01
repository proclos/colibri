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

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.modules.StoreHelper;
import com.proclos.colibriweb.olap.transfer.OlapTransferTarget;
import com.proclos.colibriweb.olap.transfer.TransferClient;
import com.proclos.colibriweb.olap.transfer.TransferDrillthrough;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.persistence.DrillthroughProvider;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;

import io.quarkus.arc.Arc;

public class DrillthroughUtil extends DrillthroughProvider {

	private StoreHelper storeHelper;
	private DynamicDimension measureDimension;
	private Map<String, CellFormat> patternMap;
	private Map<String, DecimalFormat> formatMap = new HashMap<>();

	/** A transferred copy's database and cube: the drill-through runs at the source (null: here). */
	private String relayDatabase;
	private String relayCube;
	private String relayShardingDimension;

	public DrillthroughUtil(StoreHelper storeHelper, IConnection connection) {
		super(connection, null);
		this.storeHelper = storeHelper;
		storeHelper.setCellValueFunction(this::eval);
	}

	/** The elements of the cube a selected one stands for, as the View's number counts them. */
	static Set<IElement> resolveArteficial(ElementWrapper wrapper, DynamicDimension dimension) {
		IElement selected = wrapper.getElement();
		Set<IElement> toConsider = new HashSet<>();
		if (wrapper.isArteficial()) {
			ITreeManager tree = dimension.getDynamicTree(wrapper.getPath()[0]);
			if (tree != null && DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES.equals(tree.getType())) { // groups with members of their own (an ABC class)
				Map<IElement, Double> leaves = new LinkedHashMap<>();
				OlapUtil.collectLeaves(selected, 1.0, leaves);
				toConsider.addAll(leaves.keySet());
			} else {
				toConsider.addAll(Arrays.asList(selected.getChildren()));
			}
		} else {
			toConsider.add(selected);
		}
		return toConsider;
	}

	private Tuple<IDimension[], IElement[][]> getElements(Tuple<Integer, Integer> activeCell, List<OlapDataRow> olapData, List<DynamicDimension> rowDims,
			List<DynamicDimension> columnDims, List<DynamicDimension> filterDims) {
		Map<String, String> attributeMapping = new HashMap<>();
		List<IDimension> wrappers = new ArrayList<>();
		wrappers.addAll(filterDims.stream().map(w -> w.getPaloDimension()).collect(Collectors.toList()));
		wrappers.addAll(rowDims.stream().map(w -> w.getPaloDimension()).collect(Collectors.toList()));
		wrappers.addAll(columnDims.stream().map(w -> w.getPaloDimension()).collect(Collectors.toList()));
		IElement[][] result = new IElement[wrappers.size()][];
		List<Set<IElement>> resultSet = new ArrayList<>();
		for (int i = 0; i < filterDims.size(); i++) {
			DynamicDimension w = filterDims.get(i);
			attributeMapping.put(w.getName(),
					w.getSelectionHandler().getAttribute() != null ? w.getSelectionHandler().getAttribute().getName() : NamingUtil.getElementnameElement());
			resultSet.add(resolveArteficial(w.getSelectionHandler().getSelectedFilterElement(), w));
		}
		List<ElementWrapper> activeRowElements = new ArrayList<>(rowDims.size());
		for (int i = 0; i < rowDims.size(); i++) {
			activeRowElements.add(olapData.get(activeCell.getFirst()).getDimensionElementInfos()[i].getElementWrapper()); // by dimension: an attribute may take several columns
		}
		// calculate columns dimensions active cells
		List<ElementWrapper> activeColumnElements = new ArrayList<>(columnDims.size());
		for (int i = 0; i < columnDims.size(); i++) {
			activeColumnElements.add(olapData.get(i).getElementInfo(activeCell.getSecond()).getElementWrapper());
		}
		for (int i = 0; i < rowDims.size(); i++) {
			DynamicDimension w = rowDims.get(i);
			attributeMapping.put(w.getName(),
					w.getSelectionHandler().getAttribute() != null ? w.getSelectionHandler().getAttribute().getName() : NamingUtil.getElementnameElement());
			resultSet.add(resolveArteficial(activeRowElements.get(i), w));
		}
		for (int i = 0; i < columnDims.size(); i++) {
			DynamicDimension w = columnDims.get(i);
			attributeMapping.put(w.getName(),
					w.getSelectionHandler().getAttribute() != null ? w.getSelectionHandler().getAttribute().getName() : NamingUtil.getElementnameElement());
			resultSet.add(resolveArteficial(activeColumnElements.get(i), w));
		}
		for (int i = 0; i < resultSet.size(); i++) {
			result[i] = resultSet.get(i).toArray(new IElement[resultSet.get(i).size()]);
		}
		attributeMapping.put("*", NamingUtil.getElementnameElement()); // all local dimensions map to element name
		setMapping(attributeMapping); // map ids to attributes or names
		return new Tuple<>(wrappers.toArray(new IDimension[wrappers.size()]), result);
	}

	/** Runs the drill-through at the source installation of a transferred copy (OLAP transfer) instead of here. */
	public void relayTo(String database, String cube) {
		this.relayDatabase = database;
		this.relayCube = cube;
	}

	private DrillthroughStatus relay(Tuple<IDimension[], IElement[][]> elements, Integer sampleSize) {
		List<String> dimensions = new ArrayList<>();
		List<List<String>> names = new ArrayList<>();
		for (int i = 0; i < elements.getFirst().length; i++) {
			dimensions.add(elements.getFirst()[i].getName());
			names.add(Arrays.stream(elements.getSecond()[i]).map(IElement::getName).toList());
		}
		TransferDrillthrough.Request request = new TransferDrillthrough.Request(relayDatabase, relayCube, dimensions, names, getMapping(), sampleSize);
		TransferClient client = Arc.container().instance(OlapTransferTarget.class).get().client();
		getStatus().setProcessor(CompletableFuture.supplyAsync(() -> {
			try {
				if (client == null) {
					throw new IllegalStateException("No transfer source is configured");
				}
				TransferDrillthrough.Result result = client.drillthrough(request);
				relayShardingDimension = result.shardingDimension();
				getStatus().setMessage(result.message());
				if (DrillthroughStatusCode.ERROR.name().equals(result.code())) {
					getStatus().setCode(DrillthroughStatusCode.ERROR);
					return null;
				}
				IProcessor processor = TransferDrillthrough.processor(result);
				getStatus().setCode(DrillthroughStatusCode.WARN.name().equals(result.code()) ? DrillthroughStatusCode.WARN : DrillthroughStatusCode.OK);
				return processor;
			} catch (Exception e) {
				getStatus().setCode(DrillthroughStatusCode.ERROR);
				getStatus().setMessage("Drill-through at " + (client != null ? client.getSource().name() : "the source") + " failed: " + e.getMessage());
				return null;
			}
		}));
		return getStatus();
	}

	public DrillthroughStatus executeDrillthrough(Tuple<Integer, Integer> activeCell, List<OlapDataRow> olapData, List<DynamicDimension> rowDims,
			List<DynamicDimension> columnDims, List<DynamicDimension> filterDims, Integer sampleSize) {
		if (relayDatabase != null) {
			return relay(getElements(activeCell, olapData, rowDims, columnDims, filterDims), sampleSize);
		}
		if (storeHelper != null) {
			StoreInfo drillthroughStore = storeHelper.getStore();
			Tuple<IDimension[], IElement[][]> elements = getElements(activeCell, olapData, rowDims, columnDims, filterDims);
			return executeDrillthrough(drillthroughStore, elements.getFirst(), elements.getSecond(), sampleSize);
		} else {
			getStatus().setCode(DrillthroughStatusCode.ERROR);
			getStatus().setMessage("Internal server error. ");
		}
		return getStatus();
	}

	private void setColumnInfo(List<DynamicDimension> dims, Map<String, HeaderColumn> lookup, HeaderColumn.ColumnRole role) {
		for (DynamicDimension w : dims) {
			HeaderColumn c = lookup.get(w.getName());
			if (c != null) {
				c.setDynamicDimension(w);
				c.setRole(role);
				if (HeaderColumn.ColumnRole.UNUSED.equals(role)) { // set visibility of columns from unused dimensions to false
					c.setVisible(false);
				}
				if (HeaderColumn.ColumnRole.FILTER.equals(role) && w.getSelectionHandler().getSelectedFilterElement().getElement().getChildCount() == 0) { // set visibility of columns from filter dimensions with leaf element selected to false (only single value
					// would be in column)
					c.setVisible(false);
				}
			}
		}
	}

	public DrillthroughStatus finalizeDrillthrough(List<DynamicDimension> rowDims, List<DynamicDimension> columnDims, List<DynamicDimension> filterDims,
			List<DynamicDimension> unusedDims, Map<String, Boolean> visibilityOverride) {
		if (storeHelper != null) {
			try {
				if (getStatus().getProcessor() != null && getStatus().getProcessor().get() == null) {
					return getStatus(); // it failed, the status says why
				}
				if (!DrillthroughStatusCode.ERROR.equals(getStatus().getCode()) && getStatus().getProcessor() != null) {
					IProcessor processor = getStatus().getProcessor().get();
					String valueColumnName = processor.current().size() > 0
							? processor.current().getColumnNames().get(processor.current().getColumnNames().size() - 1)
							: null;
					storeHelper.executeInternal(getStatus().getProcessor().get());
					String shardingDim = relayDatabase != null ? relayShardingDimension
							: getDistributedDescriptor(storeHelper.getStore()) != null ? getDistributedDescriptor(storeHelper.getStore()).getShardingDimension() : null;
					Map<String, HeaderColumn> lookup = new HashMap<>();
					for (HeaderColumn c : storeHelper.getDataHeader()) {
						lookup.put(c.getName(), c);
					}
					setColumnInfo(rowDims, lookup, HeaderColumn.ColumnRole.ROW);
					setColumnInfo(columnDims, lookup, HeaderColumn.ColumnRole.COLUMN);
					setColumnInfo(filterDims, lookup, HeaderColumn.ColumnRole.FILTER);
					setColumnInfo(unusedDims, lookup, HeaderColumn.ColumnRole.UNUSED);
					if (shardingDim != null) {
						HeaderColumn c = lookup.get(shardingDim);
						if (c != null) {
							c.setRole(HeaderColumn.ColumnRole.SHARDING);
							c.setVisible(true);
						}
					} else if (!rowDims.isEmpty()) {
						HeaderColumn c = lookup.get(rowDims.get(0).getName());
						if (c != null) {
							c.setRole(HeaderColumn.ColumnRole.SHARDING);
							c.setVisible(true);
						}
					}
					if (valueColumnName != null) {
						HeaderColumn c = lookup.get(valueColumnName);
						if (c != null) {
							c.setRole(HeaderColumn.ColumnRole.VALUE);
							c.setVisible(true);
						}
					}
					for (HeaderColumn c : lookup.values()) {
						if (c.getDynamicDimension() != null && c.getDynamicDimension().getManagedDimension().isMeasuresDimension()) {
							measureDimension = c.getDynamicDimension();
							c.setRole(HeaderColumn.ColumnRole.MEASURE);
							c.setVisible(true);
						}
						c.setVisibilityOverride(visibilityOverride);
					}
				}
			} catch (Exception e) {
				getStatus().setCode(DrillthroughStatusCode.ERROR);
				getStatus().setMessage(e.getMessage());
			}
		}
		return getStatus();
	}

	protected String eval(DataRow row, HeaderColumn col) {
		if (HeaderColumn.ColumnRole.VALUE.equals(col.getRole()) && Number.class.isAssignableFrom(col.getType()) && measureDimension != null) {
			String measureName = row.get(measureDimension.getName());
			if (measureName != null) {
				DecimalFormat f = formatMap.get(measureName);
				if (f == null) {
					if (patternMap == null) {
						patternMap = measureDimension.getMeasureFormats(ViewFormats.DEFAULTFORMAT);
					}
					CellFormat cf = patternMap.get(measureName);
					f = new DecimalFormat(LocaleUtil.getInstance().checkPattern(cf != null ? (DecimalFormat) cf.getNumberFormat(storeHelper.getLocale())
							: (DecimalFormat) ViewFormats.DEFAULTFORMAT.getNumberFormat(storeHelper.getLocale()), storeHelper.getLocale()));
					formatMap.put(measureName, f);
				}
				String text = row.getData()[col.getId()];
				if (text == null || text.isBlank()) {
					return "";
				}
				String ret = "na";
				try {
					ret = f.format(Double.valueOf(text));
				} catch (Exception e) {
					// --TODO, f bleibt null
				}
				return ret;
			}
		}
		return row.getData()[col.getId()];
	}

}

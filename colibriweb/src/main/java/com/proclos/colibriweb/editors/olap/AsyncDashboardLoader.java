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

package com.proclos.colibriweb.editors.olap;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.Layout;
import com.proclos.colibriweb.entity.olap.NoElementException;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.DynamicForrest;
import com.proclos.colibriweb.olap.ElementSelectionHandler;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.system.PageThemes;
import com.proclos.etl.core.execution.Executor;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ReadControl;

public class AsyncDashboardLoader {

	private static final Logger log = LogManager.getLogger(AsyncDashboardLoader.class);

	/**
	 * Per selection widget the dimensions whose selection filter it ignores: the row dimensions of the selection widgets below
	 * it. A selection widget filters the widgets below it, never one above (2026-11-09).
	 */
	private final Map<DashboardView, Set<String>> ignoredSelections;

	/** The read every widget's cells belong to (a dashboard computed through an API); null: each widget has its own. */
	private ReadControl readControl;

	/** See {@link LayoutDetail#setReadControl}: a stopped read then ends the calculation with its exception. */
	public void setReadControl(ReadControl readControl) {
		this.readControl = readControl;
	}

	public AsyncDashboardLoader() {
		this(Map.of());
	}

	public AsyncDashboardLoader(Map<DashboardView, Set<String>> ignoredSelections) {
		this.ignoredSelections = ignoredSelections != null ? ignoredSelections : Map.of();
	}

	protected boolean needsCalculate(DashboardView cv) {
		return true; // to be overriden for more specific calculation control
	}

	protected Integer getOverrideMode(Collection<ChartDetail> chartsDetails, DynamicDimension commonFilterDim, ElementWrapper filter) {
		if (filter != null && filter.getElement() != null) {
			Optional<ChartDetail> masterSelection = chartsDetails.stream().filter(
					cd -> cd.isMaster() && !cd.getRows().isEmpty() && cd.getRows().get(0).getDimension().getId().equals(commonFilterDim.getDimension().getId()))
					.findFirst();
			if (!masterSelection.isPresent() || !ElementWrapper.FLAG_SELECTED.equals(filter.getFlag()) || !filter.isArteficial()) {
				return 0;
			}
			if (filter.getElement().getOperation().equals(ElementOperation.LEAVES)) {
				return masterSelection.get().getTableSetting().getOlapSelectionMode();
			}
		}
		return 3;
	}

	/**
	 * The common filter's forrest (dynamic trees shared) with a copy of its selection, for one view. Views are calculated in parallel, and the
	 * calculation preprocesses its dimensions' selection in place (DynamicDimension.preprocessSelectionForQuery: expanded/calculation selection,
	 * the wrappers' paloElementId/substitueCalc) - with the common filter's handler shared by all views, they raced on that state, and one view
	 * at random queried an incomplete selection (zero values, e.g. after reselecting an all-elements dynamic filter element).
	 */
	private static DynamicForrest copyWithSelection(DynamicForrest common) {
		DynamicForrest forrest = new DynamicForrest(common);
		ElementSelectionHandler source = common.getSelectionHandler();
		ElementSelectionHandler target = forrest.getSelectionHandler();
		ElementWrapper filter = source.getSelectedFilterElement();
		ElementWrapper filterCopy = null;
		for (ElementWrapper w : source.getSelectedElementObjects()) {
			ElementWrapper copy = new ElementWrapper(w);
			target.getSelectedElementObjects().add(copy);
			if (w == filter) {
				filterCopy = copy;
			}
		}
		if (filterCopy == null && filter != null) {
			filterCopy = new ElementWrapper(filter);
		}
		target.setSelectedFilterElement(filterCopy);
		target.setAttribute(source.getAttribute());
		return forrest;
	}

	/**
	 * {@link #copyWithSelection} without a widget's row selection: the filter is the first other selected element (what the
	 * filter was before the selection). Null if there is none: the view keeps its own selection of the dimension.
	 */
	private static DynamicForrest copyWithoutSelectionFilter(DynamicForrest common) {
		DynamicForrest forrest = new DynamicForrest(common);
		ElementSelectionHandler target = forrest.getSelectionHandler();
		for (ElementWrapper w : common.getSelectionHandler().getSelectedElementObjects()) {
			if (!DashboardEditor.isSelectionFilter(w)) {
				target.getSelectedElementObjects().add(new ElementWrapper(w));
			}
		}
		if (target.getSelectedElementObjects().isEmpty()) {
			return null;
		}
		target.setSelectedFilterElement(target.getSelectedElementObjects().get(0));
		target.setAttribute(common.getSelectionHandler().getAttribute());
		return forrest;
	}

	/** @param portalRole the portal group the widget is calculated for (null: none), see {@link LayoutDetail#getPortalRole()} */
	public ChartDetail prepareDetail(DashboardView cv, Map<DashboardView, ChartDetail> existing, ColibriUser user, IPortalRole portalRole,
			DynamicElementCache dynCache, LayoutDetail<? extends Layout> commonFilters, Boolean detailCalc) {
		return prepareDetail(cv, existing, user, portalRole, dynCache, commonFilters, detailCalc, OlapReadRegistry.currentSessionId(),
				OlapReadRegistry.currentWindowId());
	}

	/**
	 * @param portalRole the portal group, and {@code sessionId}/{@code windowId} the HTTP session and browser tab the widget's reads
	 *            belong to: all taken on the request thread, this may run on a worker
	 */
	private ChartDetail prepareDetail(DashboardView cv, Map<DashboardView, ChartDetail> existing, ColibriUser user, IPortalRole portalRole,
			DynamicElementCache dynCache, LayoutDetail<? extends Layout> commonFilters, Boolean detailCalc, String sessionId, String windowId) {
		try {
			ChartDetail vd = existing.get(cv);
			if (vd == null) {
				vd = new ChartDetail(cv, user, portalRole, dynCache, null);
			}
			vd.setReadSessionId(sessionId);
			vd.setReadWindowId(windowId);
			vd.setReadControl(readControl);
			if (commonFilters != null) {
				for (DynamicDimension dw : vd.getDynamicDimensions()) {
					dw.removeOverlayForrest();
					Optional<DynamicDimension> commonFilterDim = commonFilters.getDynamicDimensionByName(dw.getName());
					if (commonFilterDim.isPresent() && commonFilters.getFilters().contains(commonFilterDim.get())) { // link dynamic forrest (including selection handler)
						if (vd.getRows().contains(dw) || vd.getColumns().contains(dw)) {
							if (!cv.isMaster()) { // ignore common foreground filter for master selections
								// foreground dimension
								ElementWrapper filter = commonFilterDim.get().getSelectionHandler().getSelectedFilterElement();
								DynamicForrest forrest = new DynamicForrest(commonFilterDim.get().getDynamicForrest());
								List<ElementWrapper> targetSelection = new ArrayList<>();
								switch (getOverrideMode(existing.values(), dw, filter)) {
									case 0: {// non selection foreground override - especially used for time dimensions
										int maxOrigDimDepth = dw.getMaxSelectionDepth();
										int filterDepth = filter.getParentPath().length;
										if (maxOrigDimDepth - filterDepth > 0) {
											targetSelection = commonFilterDim.get().getDescendantWrappers(filter.getElement(), Arrays.asList(filter.getPath()),
													maxOrigDimDepth - filterDepth, !dw.getManagedDimension().isTimeDimension());
										}
										break;
									}
									case 1: // fallthrough
									case 2: {// use children of filter (single or multiple selection)
										targetSelection.addAll(Arrays.asList(filter.getElement().getChildren()).stream()
												.map(c -> new ElementWrapper(c, filter.getPath())).toList());
										break;
									}
									case 3: {// use filter element as is and do aggregation
										targetSelection.add(filter);
										break;
									}
									default:
										break;
								}
								if (targetSelection.isEmpty()) {
									targetSelection = Arrays.asList(filter);
								}
								// copies: the calculation preprocesses the wrappers, and the common filter's own ones are shared by all views
								targetSelection = targetSelection.stream().map(ElementWrapper::new).toList();
								forrest.getSelectionHandler().getSelectedElementObjects().addAll(targetSelection);
								forrest.getSelectionHandler().setAttribute(dw.getSelectionHandler().getAttribute());
								dw.setDynamicForrest(forrest, true);
							}
						} else if (ignoredSelections.getOrDefault(cv, Set.of()).contains(dw.getName())
								&& DashboardEditor.isSelectionFilter(commonFilterDim.get().getSelectionHandler().getSelectedFilterElement())) {
							// the selection of a widget below this one: the filter as it is without that selection
							DynamicForrest forrest = copyWithoutSelectionFilter(commonFilterDim.get().getDynamicForrest());
							if (forrest != null) {
								dw.setDynamicForrest(forrest, true);
							}
						} else {
							dw.setDynamicForrest(copyWithSelection(commonFilterDim.get().getDynamicForrest()), true);
						}
					}
				}
			}
			if (detailCalc == null) {
				detailCalc = needsCalculate(cv);
			}

			if (detailCalc) {// do not pre-calculate selection dependant charts, since these dependencies will be set later on)
				vd.setData(null);
				vd.getOlapData();
			}
			return vd;
		} catch (OlapReadCancelledException e) {
			throw e; // only with a control of the caller's
		} catch (Exception e) {
			if (ExceptionUtils.getRootCause(e) instanceof NoElementException) {
				log.warn("Cannot calculate chart " + cv.getName() + ": " + Errors.describe(e), Errors.internal(e));
			} else {
				log.error("Cannot calculate chart " + cv.getName() + ": " + e.getMessage(), e);
			}
			return null;
		}
	}

	public Map<DashboardView, Future<ChartDetail>> calculateParallelAysnc(Collection<DashboardView> charts, Map<DashboardView, ChartDetail> existing,
			ColibriUser user, IPortalRole portalRole, DynamicElementCache dynCache, LayoutDetail<? extends Layout> commonFilters, Boolean forceDetailCalc) {
		Map<DashboardView, Future<ChartDetail>> map = new HashMap<>();
		String sessionId = OlapReadRegistry.currentSessionId();
		String windowId = OlapReadRegistry.currentWindowId();
		boolean hideDynamicMarker = PageThemes.currentHidesDynamicMarker(); // the page's, the workers have none
		for (DashboardView cv : charts) {
			map.put(cv, CompletableFuture.supplyAsync(() -> PageThemes.withHiddenDynamicMarker(hideDynamicMarker,
					() -> prepareDetail(cv, existing, user, portalRole, dynCache, commonFilters, forceDetailCalc, sessionId, windowId)), Executor.getCpuPool()));
		}
		return map;
	}

	public Map<DashboardView, Future<ChartDetail>> calculateParallelAysnc(Set<DashboardView> charts, ColibriUser user, IPortalRole portalRole,
			DynamicElementCache dynCache, LayoutDetail<? extends Layout> commonFilters) {
		return calculateParallelAysnc(charts, new LinkedHashMap<>(), user, portalRole, dynCache, commonFilters, null);
	}
}

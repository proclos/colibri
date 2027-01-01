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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.commons.lang3.math.NumberUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.json.JSONObject;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.PaloLibUtil;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Executor;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class ViewLoader {

	protected static final Logger log = LogManager.getLogger(ViewLoader.class);

	private Connection connection;
	private ColibriUser user;
	/** The portal group the dimensions are restricted for, fixed when the loader is made: they are built on worker threads. */
	private IPortalRole portalRole;
	private Long viewId;
	private Map<String, IDimension> legalDimensions;
	private boolean layout;

	private class DimensionLoadHelper {
		private Future<DynamicDimension> wrapperFuture;
		private List<DynamicDimension> targetList;
	}

	/** @param portalRole the portal group the dimensions are restricted for, null for none (KJUB access rules only) */
	public ViewLoader(Connection connection, IDimension[] legalDimensions, ColibriUser user, IPortalRole portalRole, Long viewId, boolean layout) {
		this.connection = connection;
		this.user = user;
		this.portalRole = portalRole;
		this.viewId = viewId;
		this.legalDimensions = new HashMap<>();
		this.layout = layout;
		for (IDimension d : legalDimensions) {
			this.legalDimensions.put(d.getName(), d);
		}
	}

	public static List<String> getFilterDimNames(Element config) {
		List<String> result = new ArrayList<>();
		Element filters = config.getChild("filters");
		if (filters == null) {
			return result;
		}
		for (Element dim : filters.getChildren("dimension")) {
			result.add(dim.getAttributeValue("name"));
		}
		return result;
	}

	private DynamicDimension getDimensionWrapper(Element dim, boolean foreground, DynamicElementCache dynCache) {
		try {
			String name = dim.getAttributeValue("name");

			// in der ProjectView sind mehrere Views mit ihren Dimension-Configs vorhanden.
			// daher ist ein zentraler DimensionWrapper in der ManagedDimension nicht möglich - neuen initialisieren

			ManagedDimension managedDim = connection.managedDimension(name);
			IDimension paloDim = legalDimensions.get(name); // cschw only accept dimension if it is present in legal dimension
			if (paloDim == null) {
				log.warn("view " + viewId + ": layout dimension " + name + " is not part of the cube (any more) and is skipped");
				managedDim = null;
			}
			if (managedDim != null) {
				DynamicDimension wrapper = managedDim.getDynamicDimension(user, portalRole, foreground, dynCache, viewId);
				wrapper.initFromConfig(dim, "view " + viewId);
				return wrapper;
			}
			return null;
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	private List<DimensionLoadHelper> loadDimension(Element holder, List<DynamicDimension> target, boolean foreground, DynamicElementCache dynCache)
			throws ComponentRuntimeException {
		List<DimensionLoadHelper> result = new ArrayList<>();
		if (holder == null) { // section missing from the layout (e.g. imported XML without empty <columns/>/<rows/>) - same as empty
			return result;
		}
		for (Element dim : holder.getChildren("dimension")) {
			try {
				DimensionLoadHelper helper = new DimensionLoadHelper();
				helper.targetList = target;
				// Keep Hibernate access on the caller thread to avoid async access to transaction-scoped state.
				helper.wrapperFuture = CompletableFuture.supplyAsync(() -> getDimensionWrapper(dim, foreground, dynCache), Executor.getIoPool());
				result.add(helper);
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			}
		}
		return result;
	}

	private void createMissingDimension(IDimension d, DynamicElementCache dynCache, List<DynamicDimension> targetList) throws ComponentRuntimeException {
		Element dim = new Element("dimension");
		dim.setAttribute("name", d.getName()); // no elements: initFromConfig applies the default selection
		try {
			DynamicDimension dw = getDimensionWrapper(dim, false, dynCache);
			if (dw != null && dw.getDimension() != null) {
				targetList.add(dw);
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public ViewLoadResult load(Element config, DynamicElementCache dynCache) throws ComponentRuntimeException {
		ViewLoadResult result = new ViewLoadResult();
		Map<String, DynamicDimension> dimWrapperLookup = new HashMap<String, DynamicDimension>();

		List<DimensionLoadHelper> dimensionHelpers = new ArrayList<>();

		Element filters = config.getChild("filters");
		dimensionHelpers.addAll(loadDimension(filters, result.filterDimensions, false, dynCache));
		Element passive = config.getChild("passive");
		dimensionHelpers.addAll(loadDimension(passive, result.passiveDimensions, false, dynCache));
		Element columns = config.getChild("columns");
		dimensionHelpers.addAll(loadDimension(columns, result.columnDimensions, true, dynCache));
		Element rows = config.getChild("rows");
		dimensionHelpers.addAll(loadDimension(rows, result.rowDimensions, true, dynCache));
		for (DimensionLoadHelper helper : dimensionHelpers) {
			try {
				DynamicDimension dw = helper.wrapperFuture.get(30, TimeUnit.SECONDS);
				if (dw != null && dw.getDimension() != null) {
					dimWrapperLookup.put(dw.getName(), dw);
					helper.targetList.add(dw);
				}
			} catch (ExecutionException e) {
				throw new ComponentRuntimeException(e);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
				throw new ComponentRuntimeException("Loading the view was interrupted", ie); // not a view without the dimension
			} catch (TimeoutException e) {
				throw new ComponentRuntimeException(e);
			}
		}
		// check sort stuff

		String sortColumn = columns != null ? columns.getAttributeValue("sortColumn") : null;
		String reverseOrder = columns != null ? columns.getAttributeValue("reverseOrder") : null;
		// TODO backwards compatible code
		if (sortColumn != null) {
			if (sortColumn.startsWith("col")) {
				JSONObject jsonKey = new JSONObject();
				jsonKey.put("type", 0);
				JSONObject dimInfo = new JSONObject();
				jsonKey.put("dim", dimInfo);
				String[] path = sortColumn.split("\\.");
				if (path.length == result.columnDimensions.size() + 1) {
					for (int i = 0; i < result.columnDimensions.size(); i++) {
						String colPart = path[i + 1];
						if (NumberUtils.isParsable(colPart)) { // numeric info. is deprecated
							long keyPart = Long.parseLong(path[i + 1]);
							IElement e = result.columnDimensions.get(i).getElementById(keyPart);
							if (e != null) {
								int index = result.columnDimensions.get(i).getSelectionHandler().getElementIndex(e);
								if (index >= 0) {
									ElementWrapper w = result.columnDimensions.get(i).getSelectionHandler().getSelectedElementObject(index);
									dimInfo.put(result.columnDimensions.get(i).getManagedDimension().getName(), PaloLibUtil.pathArrayToString(w.getPath()));
								}
							}
						}
					}
					result.sortColumn = jsonKey.toString();
				}
			} else if (sortColumn.startsWith("row")) {
				JSONObject jsonKey = new JSONObject();
				jsonKey.put("type", 1);
				JSONObject dimInfo = new JSONObject();
				jsonKey.put("dim", dimInfo);
				String[] path = sortColumn.split("\\.");
				if (path.length >= 2) {
					String dimName = path[1];
					Optional<DynamicDimension> w = result.rowDimensions.stream().filter(d -> d.getName().equals(dimName)).findFirst();
					if (w.isPresent()) {
						if (path.length == 3) {
							IAttribute a = w.get().getSelectionHandler().getAttribute();
							int index = Integer.parseInt(path[2]);
							if (a != null && index < a.getAttributeDisplayList().size()) {
								dimInfo.put(dimName, index);
							} else {
								dimInfo.put(dimName, 0);
							}
						} else {
							dimInfo.put(dimName, 0);
						}
					}
					result.sortColumn = jsonKey.toString();
				}
			} else {
				result.sortColumn = sortColumn;
			}
			if (reverseOrder != null) {
				result.reverseOrder = Boolean.parseBoolean(reverseOrder);
			}
		}

		// add new cube dimensions not present in view as filters
		Set<String> dimensions = result.getAllNames();
		if (layout) {// normal view detail
			for (IDimension d : legalDimensions.values()) {
				if (!dimensions.contains(d.getName())) {
					createMissingDimension(d, dynCache, result.filterDimensions);
				}
			}
			// check if we lost a dimension because of rename and rows / colums is now empty
			if (result.rowDimensions.isEmpty()) {
				if (!result.filterDimensions.isEmpty()) {
					result.rowDimensions.add(result.filterDimensions.remove(0));
				} else if (result.columnDimensions.size() > 1) {
					result.rowDimensions.add(result.columnDimensions.remove(0));
				}
			}
			if (result.columnDimensions.isEmpty()) {
				if (!result.filterDimensions.isEmpty()) {
					result.columnDimensions.add(result.filterDimensions.remove(0));
				} else if (result.rowDimensions.size() > 1) {
					result.columnDimensions.add(result.rowDimensions.remove(0));
				}
			}
		} else { // common filter detail
			for (IDimension d : legalDimensions.values()) {
				if (!dimensions.contains(d.getName())) {
					createMissingDimension(d, dynCache, result.passiveDimensions);
				}
			}
		}
		log.debug("ViewLoader finished.");
		return result;
	}

}

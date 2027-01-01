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

package com.proclos.etl.core.util;

import java.util.HashMap;
import java.util.Map;

import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class DimensionMetadataUtil {

	public static enum DimensionTypes {
		NORMAL, TIME, MEASURE, SALES, CUSTOMER, CUSTOMERDEP, TENANT, BILLING,
		/** Planning: one element for the real data, the others writable plan variants ({@link PlanDimension}). */
		PLAN
	}

	public static enum MetaKeys {
		TYPE, INFO, MASTER
	}

	public static final IAttribute ATT_MEASUREFORMAT = new Attribute("format", IElement.ElementType.ELEMENT_STRING);
	public static final IAttribute ATT_CHILDREN = new Attribute(NamingUtil.internal("children"), IElement.ElementType.ELEMENT_STRING);
	public static final IAttribute ATT_FILTER = new Attribute(NamingUtil.internal("_filter_"), IElement.ElementType.ELEMENT_STRING);
	public static final IAttribute ATT_HIDESUM = new Attribute(NamingUtil.internal("_hidesum_"), IElement.ElementType.ELEMENT_STRING);
	public static final IAttribute ATT_TIMEINFO = new Attribute(NamingUtil.internal("_timeinfo_"), IElement.ElementType.ELEMENT_STRING);
	/** A plan variant's state: {@code open} (writable) or {@code locked} ({@link PlanDimension}; the actual element is the metadata {@code MASTER}). */
	public static final IAttribute ATT_PLANSTATE = new Attribute(NamingUtil.internal("_planstate_"), IElement.ElementType.ELEMENT_STRING);
	/** A dynamic element's name as it is shown, where that differs from the name (date placeholders filled in). */
	public static final IAttribute ATT_LABEL = new Attribute(NamingUtil.internal("_label_"), IElement.ElementType.ELEMENT_STRING);
	/**
	 * What an element means where its name doesn't say it, written for an AI model ("an order cancelled after delivery, a
	 * negative amount"): filled by the ETL (a source column of this name), shown in the KJUB MCP
	 * server's cube profile. Internal, so hidden from KJUB's attribute lists.
	 */
	public static final IAttribute ATT_MEANING = new Attribute(NamingUtil.internal("_meaning_"), IElement.ElementType.ELEMENT_STRING);
	public static final String DYNPREFIX = "*";
	public static final String SYNPREFIX = "·";

	private static final String META = "#_DIMENSION_";

	private String dimensionName;
	private IDatabase database;

	public DimensionMetadataUtil(IDatabase database, String dimensionName) {
		this.database = database;
		this.dimensionName = dimensionName;
	}

	public Map<String, Object> getDimensionMetaValues() {
		Map<String, Object> result = new HashMap<String, Object>();
		try {
			IDimension meta = database.getDimensionByName(META);
			meta.load();
			IElement e = meta.getElementByName(dimensionName);
			if (e != null)
				for (IAttribute a : meta.getAttributes()) {
					result.put(a.getName(), e.getAttributeValue(a));
				}
		} catch (Exception e) {
			// ignore
		}
		return result;
	}

	public void setDimensionMetaValues(Map<String, Object> values) {
		IDimension meta = database.getDimensionByName(META);
		if (meta == null) {
			// No "#_DIMENSION_" system dimension in this database. Both the
			// real Palo server and the embedded fluxolap connector
			// auto-provision it on database creation (FluxolapConnection
			// .addDatabase -> FluxolapDatabase.provisionSystemDimension), so
			// this should not happen through the normal API -- kept as a
			// defensive fail-soft rather than an assertion, same posture as
			// getDimensionMetaValues() above: nothing to persist metadata
			// into, so there's simply nothing to do.
			return;
		}
		meta.load();
		IElement e = meta.getElementByName(dimensionName);
		if (e != null) {
			for (String key : values.keySet()) {
				IAttribute a = meta.getAttributeByName(key);
				if (a == null) {
					a = meta.addAttribute(key, ElementType.ELEMENT_STRING);
				}
				meta.addAttributeValues(a, new IElement[] { e }, new Object[] { values.get(key) });
			}
		}
	}

	public DimensionMetadataUtil.DimensionTypes getDimensionType() {
		Map<String, Object> metaValues = getDimensionMetaValues();
		Object t = metaValues.get(DimensionMetadataUtil.MetaKeys.TYPE.toString());
		if (t != null && !t.toString().isEmpty()) {
			return DimensionMetadataUtil.DimensionTypes.valueOf(t.toString().toUpperCase());
		} else {
			return DimensionMetadataUtil.DimensionTypes.NORMAL;
		}
	}

}

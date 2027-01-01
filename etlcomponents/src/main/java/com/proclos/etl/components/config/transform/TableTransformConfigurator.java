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

package com.proclos.etl.components.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.config.source.FilterConfigurator;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.config.transform.ColumnConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.etl.core.util.NamingUtil;

public class TableTransformConfigurator extends TableSourceConfigurator implements ITransformConfigurator {

	public class OperationDefinition {
		public ValueNode.Operations operation = ValueNode.Operations.NONE;
		public String field;
		public String aggregation;
		public String valuename;
	}

	private Row row;
	private static final Logger log = LogManager.getLogger(TableTransformConfigurator.class);
	private TransformConfigUtil util;

	public Row getRow() {
		return row;
	}

	public List<IComponent> getSources() throws ConfigurationException {
		return util.getSources();
	}

	public List<IComponent> getFunctions() throws ConfigurationException {
		return util.getFunctions();
	}

	public RowFilter getFilter() throws ConfigurationException {
		FilterConfigurator fc = new FilterConfigurator(getContext(), getParameter());
		return fc.getFilter(getXML().getChild("filter"));
	}

	protected Element getTarget() {
		return getXML().getChild("target");
	}

	private OperationDefinition getOperationDefinition(Element element) throws ConfigurationException {
		OperationDefinition op = new OperationDefinition();
		String fieldNorm = element.getAttributeValue("normalize");
		String fieldDenorm = element.getAttributeValue("denormalize");
		if (fieldNorm != null && fieldDenorm != null)
			throw new ConfigurationException("Not allowed to normalize and denormalize at the same time");
		if (fieldNorm != null) {
			if (fieldNorm.isEmpty()) {
				throw new ConfigurationException("Normalization field can not be empty");
			}
			op.operation = ValueNode.Operations.NORMALIZE;
			op.field = fieldNorm;
		} else if (fieldDenorm != null) {
			if (fieldDenorm.isEmpty()) {
				throw new ConfigurationException("Denormalization field can not be empty");
			}
			op.operation = ValueNode.Operations.DENORMALIZE;
			op.field = fieldDenorm;
		}
		op.aggregation = element.getAttributeValue("aggregate", getParameter("aggregate", "none"));
		op.valuename = element.getAttributeValue("valuename", NamingUtil.internal("Value"));
		return op;
	}

	public OperationDefinition getOperationDefinition() throws ConfigurationException {
		if (getTarget() != null && getTarget().getChild("measures") != null) {
			return getOperationDefinition(getTarget().getChild("measures"));
		}
		return null;
	}

	public String getCoordinateIncludePattern() {
		if (getTarget() != null) {
			Element measures = getTarget().getChild("coordinates");
			if (measures != null) {
				return measures.getAttributeValue("include");
			}
		}
		return null;
	}

	public String getCoordinateExcludePattern() {
		if (getTarget() != null) {
			Element measures = getTarget().getChild("coordinates");
			if (measures != null) {
				return measures.getAttributeValue("exclude");
			}
		}
		return null;
	}

	public String getMeasureIncludePattern() {
		if (getTarget() != null) {
			Element measures = getTarget().getChild("measures");
			if (measures != null) {
				return measures.getAttributeValue("include");
			}
		}
		return null;
	}

	public String getMeasureExcludePattern() {
		if (getTarget() != null) {
			Element measures = getTarget().getChild("measures");
			if (measures != null) {
				return measures.getAttributeValue("exclude");
			}
		}
		return null;
	}

	private void setMeasures(Row manager, Element measures) throws ConfigurationException {
		ColumnConfigurator conf = new ColumnConfigurator(getName());
		OperationDefinition op = getOperationDefinition(measures);
		List<Element> measureList = getChildren(measures, "measure");
		if (!ValueNode.Operations.NONE.equals(op.operation) && measureList.isEmpty() && getMeasureIncludePattern() == null
				&& getMeasureExcludePattern() == null)
			log.warn("Transform " + getName() + ": no measure is defined for the normalisation / denormalisation.");
		String aggregate = op.aggregation;
		// get measure type
		String data = measures.getAttributeValue("type", "numeric");
		ArrayList<Boolean> isAggregated = new ArrayList<Boolean>();
		for (Element measure : measureList) {
			String inputName = conf.getInputName(measure);
			String name = conf.getColumnName(measure, inputName);
			String value = conf.getInputValue(measure);
			String delimiter = measure.getAttributeValue("delimiter");
			// type and aggregation may be overruled per measure
			String vaggregate = measure.getAttributeValue("aggregate", aggregate);
			String vtype = measure.getAttributeValue("type", vaggregate.equals("group_concat") ? "text" : data);
			if (!vtype.equals("numeric") && !(vaggregate.equals("none") || vaggregate.equals("count") || vaggregate.equals("max") || vaggregate.equals("min")
					|| vaggregate.equals("first") || vaggregate.equals("last") || vaggregate.equals("group_concat") || vaggregate.equals("selectivity"))) {
				throw new ConfigurationException(
						"Only aggregate of type \"count\", \"first\", \"last\", \"min\", \"max\", \"group_concat\" or \"selectivity\" can be applied on measures of type \"text\".");
			}
			if (!vaggregate.equals("none") ? isAggregated.add(true) : isAggregated.add(false))
				;

			// default value 0 for numeric and "" for text measures
			// no longer necessary, done by Column class based on type (String, Double)
			// Skip measures with name #skipColumn
			if (name.equals(NamingUtil.skipColumn()))
				continue;
			if (manager.getColumn(name) != null)
				throw new ConfigurationException("Measure \"" + name + "\" exists more than once.");

			ValueNode v = ColumnNodeFactory.getInstance().createValueNode(op.field, name, new Column(inputName));
			if (value != null)
				v.setValue(value);
			v.setAggregateFunction(vaggregate);
			v.setValueType(vtype.equalsIgnoreCase("numeric") ? Double.class : String.class);
			v.setOperation(op.operation);
			v.setDelimiter(delimiter);
			manager.addColumn(v);
		}
		if (isAggregated.contains(true) && isAggregated.contains(false))
			throw new ConfigurationException("If at least one measure is aggregated, all measures should be aggregated.");
		if (op.operation.equals(ValueNode.Operations.NORMALIZE)) {
			// see if normalizer column is already defined. Consider this an error.
			IColumn m = manager.getColumn(op.field);
			if (m == null) {
				manager.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(op.field, new Column(op.field)));
			} else {
				throw new ConfigurationException(
						"Column '" + op.field + "' is already defined otherwise. Please choose a different name for the normalization column.");
			}
			// set normalized value name
			String valueName = measures.getAttributeValue("valuename", NamingUtil.internal("Value"));
			for (ValueNode v : manager.getColumns(ValueNode.class)) {
				v.setValueTarget(valueName);
			}
		}
		// add denormalization input(s) as attributes(s)
		if (op.operation.equals(ValueNode.Operations.DENORMALIZE)) {
			manager.addColumn(ColumnNodeFactory.getInstance().createAttributeNode(new Attribute(NamingUtil.internal(op.field)), new Column(op.field)));
			for (ValueNode v : manager.getColumns(ValueNode.class)) {
				String inputName = v.getInputName();
				manager.addColumn(ColumnNodeFactory.getInstance().createAttributeNode(new Attribute(NamingUtil.internal(inputName)), new Column(inputName)));
			}
		}
	}

	protected Row setColumns() throws ConfigurationException {
		Row manager = new Row();
		// process coordinate columns
		List<Element> coordinate = getChildren(getTarget(), "coordinate");
		for (Element column : coordinate)
			util.setCoordinate(manager, column, "none");
		Element measures = getTarget().getChild("measures");
		if (measures != null)
			setMeasures(manager, measures);
		if (manager.size() == 0 && getMeasureExcludePattern() == null && getMeasureIncludePattern() == null && getCoordinateExcludePattern() == null
				&& getCoordinateIncludePattern() == null) {
			throw new ConfigurationException("No target columns defined for transform " + getName());
		}
		return manager;
	}

	public void configure() throws ConfigurationException {
		try {
			setName(getXML().getAttributeValue("name"));
			util = new TransformConfigUtil(getXML(), getLocator(), getContext());
			if (getTarget() != null) { // set column according to target
				row = setColumns();
			}
			setAliasMap(new AliasMap());
		} catch (Exception e) {
			throw new ConfigurationException("Failed to configure transform " + getName() + ": " + Errors.describe(e), e);
		}
	}

	public Element convertXml(Element xml) {
		Element query = xml.getChild("filter");
		if (query != null) {
			List<Element> dimensions = getChildren(query, "input");
			for (Element d : dimensions) {
				ConfigConverter.convertFilterCondition(d);
			}
		}
		return xml;
	}

}

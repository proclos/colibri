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

package com.proclos.etl.core.node;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.util.TypeConversionUtil;

import org.apache.logging.log4j.LogManager;

/**
 * A {@link ColumnNode}, which acts as a value in a data vector (e.g. for a Cube)
 * 
 * @author Christian Schwarzinger
 *
 */
public class ValueNode extends ColumnNode {

	public static enum Aggregations {
		MIN, AVG, COUNT, SUM, MAX, NONE, FIRST, LAST, GROUP_CONCAT, STDDEV_SAMP, VAR_SAMP, STDDEV_POP, VAR_POP
	}

	private String target;
	private String valueTarget;
	private String delimiter;
	private Operations operation = Operations.NONE;

	private Aggregations aggregate = Aggregations.NONE;
	private static final Logger log = LogManager.getLogger(ValueNode.class);

	/**
	 * Operations available on ValueNodes.
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum Operations {
		/**
		 * The ValueNode should be normalized in processing, so that exactly one value is in a output line
		 */
		NORMALIZE,
		/**
		 * The ValueNode should be denormalized in processing, so that all values sharing the same coordinates should be in a single output line.
		 */
		DENORMALIZE,
		/**
		 * No operation is done on this ValueNode
		 */
		NONE
	}

	protected ValueNode() {
		super();
	}

	protected ValueNode(String name) {
		super(name);
	}

	public ValueNode(String name, String target) {
		super(name);
		setTarget(target);
	}

	/**
	 * Sets the name of the {@link CoordinateNode}, this ValueNode refers to for normalization and denormalization
	 * 
	 * @param target the name of the target CoordinateNode
	 */
	public void setTarget(String target) {
		this.target = target;
	}

	/**
	 * Gets the name of the Target CoordinateNode. See {@link #setTarget(String)}
	 * 
	 * @return the name.
	 */
	public String getTarget() {
		return target;
	}

	public Object getValue() {
		Object value = super.getValue();
		if ((value instanceof String) && getValueType().equals(Double.class)) {
			return TypeConversionUtil.convertToNumericString(value.toString());
		}
		return value;
	}

	/**
	 * sets the operation intended to be performed on this ValueNode on processing
	 * 
	 * @param operation the operation to be performed
	 */
	public void setOperation(Operations operation) {
		this.operation = operation;
	}

	/**
	 * gets the operation intended to be performed on this ValueNode on processing
	 * 
	 * @return the operation
	 */
	public Operations getOperation() {
		return operation;
	}

	public void mimic(IColumn source) {
		super.mimic(source);
		if (source instanceof ValueNode) {
			ValueNode n = (ValueNode) source;
			this.target = n.target;
			this.valueTarget = n.valueTarget;
			this.operation = n.operation;
			this.aggregate = n.aggregate;
		}
	}

	public void setValueTarget(String valueTarget) {
		this.valueTarget = valueTarget;
	}

	public String getValueTarget() {
		return valueTarget;
	}

	private String printAggregations() {
		StringBuffer output = new StringBuffer();
		for (Aggregations a : Aggregations.values()) {
			output.append(a.toString() + " ");
		}
		return output.toString();
	}

	/**
	 * sets an aggregate function indicator for this column. Since this column is a simple proxy, which can only handle one value at a time, the aggregation work has to be done
	 * externally by {@link com.proclos.etl.core.transform.ITransforms Transforms} using this column type
	 * 
	 * @param aggregate
	 */
	public void setAggregateFunction(String aggregate) {
		try {
			this.aggregate = Aggregations.valueOf(aggregate.toUpperCase());
			switch (this.aggregate) {
			case SUM:
				setValueType(Double.class);
				break;
			case AVG:
				setValueType(Double.class);
				break;
			case VAR_SAMP:
				setValueType(Double.class);
				break;
			case STDDEV_SAMP:
				setValueType(Double.class);
				break;
			case VAR_POP:
				setValueType(Double.class);
				break;
			case STDDEV_POP:
				setValueType(Double.class);
				break;
			case GROUP_CONCAT:
				setValueType(String.class);
				break;
			default: // do nothing for min/max/count/selectivity/none, since also OK for strings
			}
		} catch (IllegalArgumentException e) {
			log.warn("AggregateFunction has to be set to either " + printAggregations() + ". No aggregation is set.");
			this.aggregate = Aggregations.NONE;
		}
	}

	/**
	 * gets the aggregate function name, which should be used to (externally) aggregate the values produced by this object in a time series
	 * 
	 * @return the aggregate function name
	 */
	public String getAggregateFunction() {
		return aggregate.toString();
	}
	/*
	 * public boolean isDistinctFunction() { return aggregate.equals(Aggregations.GROUP_CONCAT); }
	 */

	public boolean hasAggregateFunction() {
		return !aggregate.equals(Aggregations.NONE);
	}

	public String getDelimiter() {
		return delimiter;
	}

	public void setDelimiter(String delimiter) {
		this.delimiter = delimiter;
	}

}

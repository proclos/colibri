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

import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement.ElementType;

import org.apache.logging.log4j.LogManager;

/**
 * A {@link ColumnNode}, which acts as a level proxy for the generation of trees (e.g. for a cube dimension).
 * 
 * @author Christian Schwarzinger
 *
 */
public class LevelNode extends ColumnNode {

	private static final Logger log = LogManager.getLogger(LevelNode.class);
	private ElementType elementType;
	private Row attributes = new Row();
	private CoordinateNode weightNode;

	protected LevelNode() {
		super();
	}

	protected LevelNode(String name) {
		super(name);
	}

	/**
	 * Adds an Attribute by name and input column.
	 * 
	 * @param name  the name of the attribute
	 * @param input the input column delivering the attribute value
	 */
	public void setAttribute(AttributeNode attribute) {
		attributes.addColumn(attribute);
	}

	/**
	 * Evaluates an Attribute
	 * 
	 * @param name the name of the attribute
	 * @return the column describing the attribute and holding its current value
	 */
	public IColumn getAttribute(String name) {
		return attributes.getColumn(name);
	}

	/**
	 * Gets all Attribute Columns of this LevelNode.
	 * 
	 * @return the Attributes
	 */
	public Row getAttributes() {
		return attributes;
	}

	private double convertWeight(Object weight) {
		if (weight instanceof Double)
			return (Double) weight;
		if (weight != null) {
			try {
				return Double.parseDouble(weight.toString());
			} catch (NumberFormatException e) {
				log.warn("Weight of level " + getName() + " is not a number: " + weight);
			}
		}
		return 1.0;
	}

	/**
	 * Sets the name of a weight column delivering the weight for the current value of this level node
	 * 
	 * @param weight the name of the column delivering the weights for the values
	 * 
	 */
	public void setWeight(String weight) {
		Column weightColumn = new Column(weight);
		weightNode = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.internal("weight"), weightColumn);
	}

	/**
	 * sets a constant weight for all values delivered via this LevelNode
	 * 
	 * @param weight the constant weight
	 */
	public void setWeight(Double weight) {
		weightNode = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.internal("weight"), null);
		weightNode.setValue(weight);
	}

	public CoordinateNode getWeightNode() {
		return weightNode;
	}

	/**
	 * Calculates the weight of the current value of this LevelNode
	 * 
	 * @return the calculated weigth value.
	 */
	public double getWeight() {
		return weightNode != null ? convertWeight(weightNode.getValue()) : convertWeight(null);
	}

	public void mimic(IColumn source) {
		super.mimic(source);
		if (source instanceof LevelNode) {
			LevelNode n = (LevelNode) source;
			this.elementType = n.elementType;
			this.attributes = n.attributes.clone();
			this.weightNode = n.weightNode;
		}
	}

	public void setElementType(ElementType elementType) {
		this.elementType = elementType;
	}

	public ElementType getElementType() {
		return (elementType != null) ? elementType : ElementType.ELEMENT_NUMERIC;
	}

}

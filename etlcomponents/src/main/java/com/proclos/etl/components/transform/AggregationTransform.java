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

package com.proclos.etl.components.transform;

import java.util.ArrayList;
import java.util.List;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.node.CoordinateNode.Orders;
import com.proclos.etl.core.persistence.IPersistence;
import com.proclos.etl.core.persistence.generic.PersistenceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.util.SQLUtil;

public class AggregationTransform extends TableTransform implements ITransform {

	private IPersistence persistence;

	public String getAggregateName(ValueNode coordinate) throws ComponentRuntimeException {
		if (persistence == null) {
			persistence = PersistenceManager.getPersistence(getInternalConnection(getLocator()));
		}
		String name = escapeName(coordinate.getName());
		return persistence.getAggregateName(coordinate.getAggregateFunction(), name);
	}

	protected String getFields() throws ComponentRuntimeException {
		List<String> fields = new ArrayList<String>();
		for (CoordinateNode c : getCoordinates()) {
			fields.add(escapeName(c.getName()));
		}
		for (ValueNode c : getValues()) {
			fields.add(getAggregateName(c));
		}
		return SQLUtil.enumNames(fields);
	}

	protected String getGroupBy(String fields) {
		List<String> group = new ArrayList<String>();
		for (CoordinateNode coordinate : getCoordinates()) {
			group.add(escapeName(coordinate.getName()));
		}
		for (ValueNode coordinate : getValues()) {
			if (!coordinate.hasAggregateFunction())
				group.add(escapeName(coordinate.getName()));
		}
		String result = SQLUtil.enumNames(group);
		if (result.equals(fields) && !getValues().isEmpty()) // cschw: allow grouping of coordinates when values are empty.
			return "";
		else
			return result;
	}

	protected String getOrderBy() {
		List<String> order = new ArrayList<String>();
		for (CoordinateNode coordinate : getCoordinates()) {
			if (!Orders.NONE.equals(coordinate.getOrder())) {
				order.add(escapeName(coordinate.getName()) + " " + coordinate.getOrder().toString());
			}
		}
		String result = SQLUtil.enumNames(order);
		return result;
	}

	protected String getQueryInternal() throws ComponentRuntimeException {
		String fields = getFields();
		String groupBy = getGroupBy(fields);
		String orderby = getOrderBy();
		String query = SQLUtil.buildQuery(getLocator().getPersistentName(), fields, "", groupBy, orderby);
		return query;
	}

	/**
	 * needed to comply to ISource interface
	 */
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor in = super.getSourceProcessor(size); // if we have size != 0 propagate this to connection
		return in;
	}

	@Override
	protected IProcessor getInputProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(buildInputProcessor(getInputUnion(size), getFunctionManager(), getRowWithFilters()), Facets.INPUT);
		return processor;
	}

	@Override
	protected IProcessor getOutputProcessor(IProcessor input, int size) throws ComponentRuntimeException {
		// aggregation is done internally by table source calling getSourceProcessor
		return input;
	}

	protected boolean initColumns() {
		if (super.initColumns()) {
			return true;
		} else {
			if (getConfigurator().getRow() != null) {
				// check for sort, which has to be persisted
				for (CoordinateNode c : getConfigurator().getRow().getColumns(CoordinateNode.class)) {
					if (!Orders.NONE.equals(c.getOrder())) {
						return true;
					}
				}
				// check if we have no Value Node at all. In this case we do aggregation of coordinates and thus we need to aggregate
				for (IColumn c : getConfigurator().getRow().getColumns()) {
					if (c instanceof ValueNode) {
						return false;
					}
				}
			}
			return true;
		}
	}

	@Override
	public void invalidate() {
		super.invalidate();
		persistence = null;
	}

	public void init() throws InitializationException {
		super.init();
	}

}

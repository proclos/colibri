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
import java.util.HashMap;
import java.util.List;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.transform.TableJoinConfigurator.JoinDefinition;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.Key;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.Match;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;

public class LookupJoin extends Processor {

	private JoinDefinition joinDefinition;
	private SourceManager sourceManager;

	private IComponent owner;
	private static final Logger log = LogManager.getLogger(LookupJoin.class);

	private Row row;
	private List<List<Object>> buffer = new ArrayList<List<Object>>();
	private HashMap<String, List<List<Object>>> lookup = new HashMap<String, List<List<Object>>>();
	private HashMap<String, List<Object>> lookupDistinct = new HashMap<String, List<Object>>();
	private List<Key> leftKeyList;
	private List<Key> rightKeyList;
	private Row rightDataRow;
	private IProcessor leftProcessor;
	private IProcessor rightProcessor;

	public LookupJoin(IComponent owner, JoinDefinition joinDefinition, SourceManager sourceManager) throws ComponentRuntimeException {
		this.owner = owner;
		this.joinDefinition = joinDefinition;
		this.sourceManager = sourceManager;
		ISource leftSource = sourceManager.get(joinDefinition.getLeftSource());
		leftProcessor = owner.initProcessor(leftSource.getProcessor(), Facets.INPUT);
		setSourceProcessor(leftProcessor);
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (joinDefinition.isDisctinct()) {
			while (true) {
				Row leftRow = getSourceProcessor().next();
				if (leftRow == null)
					return false;
				List<Object> rightValues = lookupDistinct.get(concatKeyValues(getKeyColumns(leftKeyList, leftRow, joinDefinition.getLeftSource())));
				if (rightValues != null) {
					for (int i = 0; i < rightDataRow.size(); i++) {
						IColumn c = rightDataRow.getColumn(i);
						IColumn target = row.getColumn(c.getName());
						target.setValue(rightValues.get(i));
					}
					return true;
				} else if (!joinDefinition.getType().equalsIgnoreCase("inner")) { // no lookup available but outer join. set lookup values to null
					for (IColumn c : rightDataRow.getColumns()) {
						row.getColumn(c.getName()).setValue(null);
					}
					return true;
				}
			}
		} else {
			while (buffer.isEmpty()) {
				Row leftRow = getSourceProcessor().next();
				if (leftRow == null)
					return false;
				List<List<Object>> result = lookup.get(concatKeyValues(getKeyColumns(leftKeyList, leftRow, joinDefinition.getLeftSource())));
				if (result != null) {
					buffer.addAll(result);
				} else if (!joinDefinition.getType().equalsIgnoreCase("inner")) { // no lookup available but outer join. set lookup values to null
					for (IColumn c : rightDataRow.getColumns()) {
						row.getColumn(c.getName()).setValue(null);
					}
					return true;
				}
			}
			List<Object> rightValues = buffer.remove(0);
			for (int i = 0; i < rightDataRow.size(); i++) {
				IColumn c = rightDataRow.getColumn(i);
				IColumn target = row.getColumn(c.getName());
				target.setValue(rightValues.get(i));
			}
			return true;
		}
	}

	@Override
	protected Row getRow() {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		List<Match> matches = joinDefinition.getMatches();
		rightKeyList = new ArrayList<Key>();
		for (Match m : matches) {
			rightKeyList.add(m.getRightKey());
		}
		leftKeyList = new ArrayList<Key>();
		for (Match m : joinDefinition.getMatches()) {
			leftKeyList.add(m.getLeftKey());
		}
		ISource rightSource = sourceManager.get(joinDefinition.getRightSource());
		rightProcessor = owner.initProcessor(rightSource.getProcessor(), Facets.INPUT);

		rightDataRow = new Row();
		rightDataRow.addColumns(rightProcessor.current());
		// detect conflicting columns
		Row conflictingColumns = new Row();
		for (IColumn c : rightDataRow.getColumns()) {
			if (leftProcessor.current().containsColumn(c.getName())) {
				conflictingColumns.addColumn(c);
			}
		}
		// remove conflicting columns from right row
		for (IColumn c : conflictingColumns.getColumns()) {
			rightDataRow.removeColumn(c.getName());
			boolean isKey = false;
			for (Key k : rightKeyList) {
				if (k.getName().equals(c.getName())) {
					isKey = true;
					break;
				}
			}
			if (!isKey)
				log.info("Removing column " + c.getName() + " of source " + rightProcessor.getName() + " from joint result, because source "
						+ leftProcessor.getName() + " already contains column with identical name.");
		}
		// build lookup
		Row rightRow = rightProcessor.next();
		List<IColumn> rightKeyRow = getKeyColumns(rightKeyList, rightProcessor.current(), joinDefinition.getRightSource());
		while (rightRow != null) {
			String key = concatKeyValues(rightKeyRow);
			// get Column values
			List<Object> values = new ArrayList<Object>();
			for (IColumn c : rightDataRow.getColumns()) {
				values.add(c.getValue());
			}
			if (joinDefinition.isDisctinct()) {
				// only one value list possible for each key. The simpler HashMap increases the performance in this case
				lookupDistinct.put(key, values);
			} else {
				List<List<Object>> data = lookup.get(key);
				if (data == null) {
					data = new ArrayList<List<Object>>();
					lookup.put(key, data);
				}
				data.add(values);
			}
			rightRow = rightProcessor.next();
		}
		row = new Row();
		for (IColumn c : leftProcessor.current().getColumns()) {
			CoordinateNode cn = ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c);
			row.addColumn(cn);
		}
		for (IColumn c : rightDataRow.getColumns()) {
			CoordinateNode cn = ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c);
			row.addColumn(cn);
		}
	}

	/** The key of a row. Each value with its length: two different lists of values never give the same key. */
	private String concatKeyValues(List<IColumn> columns) {
		StringBuilder buf = new StringBuilder();
		for (IColumn c : columns) {
			String value = c.getValueAsString();
			buf.append(value.length()).append(':').append(value);
		}
		return buf.toString();
	}

	/** The key columns. A list, not a Row: a column may be the partner of several others, and a Row has each name only once. */
	private List<IColumn> getKeyColumns(List<Key> keys, Row allColumns, String sourceName) throws ComponentRuntimeException {
		List<IColumn> result = new ArrayList<>();
		for (Key key : keys) {
			if (!key.isConstant()) {
				IColumn keyColumn = allColumns.getColumn(key.getName());
				if (keyColumn == null)
					throw new ComponentRuntimeException("Key " + key.getName() + " is not part of source " + sourceName);
				result.add(keyColumn);
			} else {
				Column c = new Column(key.getName());
				c.setValue(key.getName());
				result.add(c);
			}
		}
		return result;
	}

	@Override
	protected void cleanUp() {
		try {
			if (rightProcessor.getRowsAccepted() > leftProcessor.getRowsAccepted() && joinDefinition.getType().equalsIgnoreCase("inner")) {
				log.info("To increase the performance the order of join sources should be inverted in transform " + getName()
						+ ". The right source has more rows than the left source.");
			}
			lookup.clear();
		} catch (Exception e) {
			// cleaning up is best effort
		}
	}

}

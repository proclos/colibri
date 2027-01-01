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

package com.proclos.etl.core.aliases;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.alias.AliasConfigurator;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;

import org.apache.logging.log4j.LogManager;
import java.util.TreeSet;

/**
 * Helper Class, that maps column indices to names, which can be used to address a column. Helpful, when several Datasource share a single mapping.
 * 
 * @author Christian Schwarzinger
 *
 */
public class AliasMap extends Component implements IAliasMap {

	private HashMap<String, AliasMapElement> map = new HashMap<String, AliasMapElement>();
	private static final Logger log = LogManager.getLogger(AliasMap.class);

	public AliasMap() {
		setConfigurator(new AliasConfigurator());
	}

	public AliasConfigurator getConfigurator() {
		return (AliasConfigurator) super.getConfigurator();
	}

	public void map(AliasMapElement element) {
		String name = element.getName();
		AliasMapElement m = map.get(name);
		// do nothing if alias for this column is already present.
		if ((m != null) && (m.getColumn() == element.getColumn()))
			return;
		// give an error, when the same alias denotes 2 different columns.
		if ((m != null) && (m.getColumn() != element.getColumn()))
			log.error("Duplicate Alias for different Columns: " + element.getColumn());
		// give an error, when two different aliases denotes the same column.
		if (!getAlias(element.getColumn(), name).equals(name))
			log.error("Different Aliases reference the same column: " + element.getColumn());
		// add the new alias
		map.put(name, element);
	}

	public AliasMapElement getElement(String name) {
		AliasMapElement m = map.get(name);
		if (m == null)
			log.warn("Alias " + name + " not found.");
		return m;
	}

	public boolean hasAlias(String alias) {
		return map.keySet().contains(alias);
	}

	public int getCol(String alias) {
		AliasMapElement m = map.get(alias);
		int col = 0;
		if (m != null) {
			col = m.getColumn();
		}
		if (col == 0)
			log.warn("Alias " + alias + " not found.");
		return col;
	}

	public Set<String> getAliases() {
		return map.keySet();
	}

	public int getAliasCount() {
		return map.values().size();
	}

	public Set<String> getAliasesOrigin() {
		Set<String> origins = new HashSet<String>();
		for (String key : map.keySet()) {
			origins.add(map.get(key).getOrigin());
		}
		return origins;
	}

	public boolean hasDefaultValues() {
		for (String key : map.keySet()) {
			if (map.get(key).getDefaultValue() != null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * gets a clone of this alias map
	 */
	public AliasMap clone() {
		AliasMap am = new AliasMap();
		for (AliasMapElement m : map.values()) {
			am.map(m.clone());
		}
		am.setName(getName());
		am.setConfigurator(getConfigurator());
		return am;
	}

	private String getDefaultAlias(String defaultAlias, int column) {
		if (defaultAlias == null)
			return null;
		if (defaultAlias.equals(""))
			return "column" + String.valueOf(column);
		return defaultAlias;
	}

	public String getAlias(int column, String defaultAlias) {
		for (String key : getAliases()) {
			AliasMapElement m = map.get(key);
			if (m.getColumn() == column) {
				// prefer external default instead of internal
				if (!m.hasName()) {
					return getDefaultAlias(defaultAlias, column);
				}
				return key;
			}
		}
		return getDefaultAlias(defaultAlias, column);
	}

	public boolean hasAlias(int column) {
		for (String key : getAliases()) {
			AliasMapElement m = map.get(key);
			if (m.getColumn() == column) {
				return true;
			}
		}
		return false;
	}

	/**
	 * joins this alias map with the alias map provided.
	 * 
	 * @param joinMap the alias map to join with this one.
	 * @return the alias names of the new map ordered by their corresponding column numbers.
	 */
	public String[] join(AliasMap joinMap) {
		TreeSet<AliasMapElement> set = new TreeSet<AliasMapElement>();
		set.addAll(map.values());
		int offset = getAliasCount();
		for (String alias : joinMap.getAliases()) {
			AliasMapElement m = joinMap.getElement(alias).clone();
			if (map.get(m.getName()) == null) {
				m.setColumn(m.getColumn() + offset);
				set.add(m);
				map(m);
			}
		}
		Iterator<AliasMapElement> iterator = set.iterator();
		String[] names = new String[set.size()];
		for (int i = 0; iterator.hasNext(); i++) {
			AliasMapElement m = iterator.next();
			names[i] = m.getName();
			m.setColumn(i + 1);
		}
		return names;
	}

	/**
	 * gets the aliases ordered by their corresponding column numbers.
	 * 
	 * @return the alias names
	 */

	private AliasMapElement[] getOrderedElements() {
		TreeSet<AliasMapElement> set = new TreeSet<AliasMapElement>();
		set.addAll(map.values());
		Iterator<AliasMapElement> iterator = set.iterator();
		AliasMapElement[] elements = new AliasMapElement[set.size()];
		for (int i = 0; iterator.hasNext(); i++) {
			elements[i] = iterator.next();
		}
		return elements;
	}

	@Override
	public boolean isEmpty() {
		return map.keySet().isEmpty();
	}

	public void shift(int offset) {
		for (AliasMapElement m : map.values()) {
			m.setColumn(m.getColumn() + offset);
		}
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row row = new Row();
		for (AliasMapElement el : getOrderedElements()) {
			Column c = new Column((!el.hasName() && el.getOrigin() != null) ? el.getOrigin() : el.getName()); // Origin is default if Element has no name
			row.addColumn(c);
		}
		return row;
	}

	public boolean isComplete() {
		int index = 1;
		for (AliasMapElement el : getOrderedElements()) {
			if (el.getColumn() != index || el.getOrigin() == null) {
				return false;
			}
			index++;
		}
		return (index > 1); // empty Alias-Map is not complete
	}

	public void init() throws InitializationException {
		try {
			List<AliasMapElement> elements = getConfigurator().getElements();
			for (AliasMapElement e : elements)
				map(e);
		} catch (Exception e) {
			throw new InitializationException(e);
		}

	}
}
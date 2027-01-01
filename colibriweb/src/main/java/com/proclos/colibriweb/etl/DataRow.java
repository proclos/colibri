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

package com.proclos.colibriweb.etl;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

//MAP INTERFACE needed for primefaces table sorting - el resolution of dynamic properties
public class DataRow implements Map<String, String> {

	private Long id;
	private String[] data;
	protected LinkedHashMap<String, HeaderColumn> headerColumns;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String[] getData() {
		return data;
	}

	public void setData(String[] data) {
		this.data = data;
	}

	public LinkedHashMap<String, HeaderColumn> getHeader() {
		return headerColumns;
	}

	public void setHeader(LinkedHashMap<String, HeaderColumn> headerColumns) {
		this.headerColumns = headerColumns;
	}

	@Override
	public void clear() {
	}

	@Override
	public boolean containsKey(Object key) {
		return headerColumns.containsKey(key);
	}

	@Override
	public boolean containsValue(Object arg0) {
		for (String d : data)
			if (d.equals(arg0))
				return true;
		return false;
	}

	@Override
	public Set<java.util.Map.Entry<String, String>> entrySet() {
		LinkedHashSet<java.util.Map.Entry<String, String>> entrySet = new LinkedHashSet<>();
		for (String key : headerColumns.keySet()) {
			entrySet.add(new java.util.AbstractMap.SimpleEntry<String, String>(key, data[headerColumns.get(key).getId()]));
		}
		return entrySet;
	}

	@Override
	public String get(Object property) {
		if (property == null || headerColumns == null || data == null) {
			return null;
		}
		HeaderColumn column = headerColumns.get(property);
		if (column == null) {
			return null;
		}
		int index = column.getId();
		return index >= 0 && index < data.length ? data[index] : null;
	}

	@Override
	public boolean isEmpty() {
		return data.length == 0;
	}

	@Override
	public Set<String> keySet() {
		return headerColumns.keySet();
	}

	@Override
	public String put(String arg0, String arg1) {
		return null;
	}

	@Override
	public void putAll(Map<? extends String, ? extends String> arg0) {
	}

	@Override
	public String remove(Object arg0) {
		return null;
	}

	@Override
	public int size() {
		return headerColumns.size();
	}

	@Override
	public Collection<String> values() {
		return Arrays.asList(data);
	}

}

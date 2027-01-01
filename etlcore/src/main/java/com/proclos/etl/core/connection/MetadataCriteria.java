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

package com.proclos.etl.core.connection;

import java.util.ArrayList;
import java.util.Properties;

import com.proclos.etl.core.component.InitializationException;

public class MetadataCriteria {

	private String name;
	private ArrayList<String> filterList = new ArrayList<String>();

	public MetadataCriteria(String name) {
		this.name = name;
	}

	public void setFilters(String[] filters) {
		filterList.clear();
		for (String f : filters)
			filterList.add(f);
	}

	public void addFilter(String filter) {
		filterList.add(filter);
	}

	public String[] getFilters() {
		return filterList.toArray(new String[filterList.size()]);
	}

	public String getName() {
		return name;
	}

	public void checkFilters(Properties properties) throws InitializationException {
		for (Object key : properties.keySet()) {
			String filter = (String) key;
			if (!filter.equals("selector") && !filterList.contains(filter))
				throw new InitializationException("Filter criteria " + key.toString() + " not possible in selector " + getName());
		}
	}

}

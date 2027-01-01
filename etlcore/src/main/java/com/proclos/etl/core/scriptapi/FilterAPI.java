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

package com.proclos.etl.core.scriptapi;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

public class FilterAPI extends BaseAPI {

	private Map<String, Set<Object>> lookup = new HashMap<String, Set<Object>>();

	public boolean isUsable(IComponent component) {
		return (component instanceof IContext && super.isUsable(component));
	}

	private String getKey(String source, String column, String format) {
		return source + "|" + column + "|" + format;
	}

	public boolean isPresentInSource(String source, Object value, String column, String format) throws ComponentRuntimeException {
		Set<Object> values = lookup.get(getKey(source, column, format));
		if (values == null) {
			values = new HashSet<Object>();
			IProcessor processor = setupProcessor(source, format, 0);
			Row row = processor.next();
			while (row != null) {
				IColumn c = row.getColumn(column);
				if (c == null)
					throw new ComponentRuntimeException(
							"Column " + column + " does not exist in source " + source + ((format == null) ? "." : " in format " + format + "."));
				values.add(c.getValue());
				row = processor.next();
			}
			lookup.put(getKey(source, column, format), values); // only when read to its end
		}
		return values.contains(value);
	}

	public boolean isPresentInSource(String source, Object value, String column) throws ComponentRuntimeException {
		return isPresentInSource(source, value, column, null);
	}
}

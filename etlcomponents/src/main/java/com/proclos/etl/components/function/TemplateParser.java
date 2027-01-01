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

package com.proclos.etl.components.function;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

public class TemplateParser {

	private List<TemplateColumn> templateColumns;
	private String template;

	public TemplateParser(Row columns, String template) throws FunctionException {
		templateColumns = parseColumns(columns, template);
		this.template = template;
	}

	protected class TemplateColumn {
		private int start;
		private int len;
		private IColumn column;

		public TemplateColumn(IColumn column, int start, int columnlength) {
			this.start = start;
			this.column = column;
			len = columnlength + 3;
		}

		public int getStart() {
			return start;
		}

		public int getLength() {
			return len;
		}

		public IColumn getColumn() {
			return column;
		}
	}

	/**
	 * Parses all single columns used by the template
	 * 
	 * @param columns  an empty vector
	 * @param template the template string
	 * @return the vector of {@link TemplateColumn} objects
	 * @throws Exception
	 */
	protected List<TemplateColumn> parseColumns(Row inputs, String template) throws FunctionException {
		List<TemplateColumn> columns = new ArrayList<>();
		if (template != null) {
			String regex = "#\\{[.*[^#$\\{\\}]]+\\}";
			Matcher m = Pattern.compile(regex).matcher(template);
			while (m.find()) {
				String group = m.group();
				boolean errorInput = false;
				int index = 0;
				String groupsub = group.substring(2, group.length() - 1);

				IColumn col = null;
				if (groupsub.startsWith("_input")) {
					try {
						index = Integer.parseInt(groupsub.substring(6)) - 1;
						col = inputs.getColumns().get(index);

					} catch (Exception e) {
						errorInput = true;
					}

				} else {
					col = inputs.getColumn(groupsub);
				}

				if (col != null) {
					TemplateColumn c = new TemplateColumn(col, m.start(), groupsub.length());
					columns.add(c);
				} else {
					if (!errorInput) {
						throw new FunctionException("Column " + groupsub + " not found in inputs list.");
					} else {
						throw new FunctionException("Input " + groupsub + " may exceed the number of given inputs or is not in the correct format.");
					}
				}
			}
		}
		return columns;
	}

	/**
	 * Calculates a value based on the template specification and the current ResultSet state.
	 * 
	 * @param columns the list of columns to listen on
	 * @param value   the template to process.
	 * @return the processed value
	 */
	public String process() {
		StringBuffer buf = new StringBuffer();
		int start = 0;
		for (int i = 0; i < templateColumns.size(); i++) {
			TemplateColumn c = templateColumns.get(i);
			buf.append(template.substring(start, c.getStart()));
			start = c.getStart() + c.getLength();
			String colres = c.getColumn().getValueAsString();
			// return default value if a needed column result is null
			// if (colres.isEmpty()) return getDefaultValue();
			buf.append(colres);
		}
		buf.append(template.substring(start));
		return buf.toString();
	}

}

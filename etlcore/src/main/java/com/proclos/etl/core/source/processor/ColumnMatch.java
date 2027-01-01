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

package com.proclos.etl.core.source.processor;

import java.util.Collection;

import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

/** How loops and unions find their columns in the rows of the next source. */
final class ColumnMatch {

	private ColumnMatch() {
	}

	/**
	 * The position of a column in a source: by name. Where the source has no such column, the one at the same position is taken if its
	 * name is unknown: an expression without a name ({@code select '${city}'}) is called differently in every run.
	 *
	 * @param position   the column's position in the first source; what the first source doesn't have is found by name only
	 * @param known      the names of all columns looked for
	 * @param byPosition whether the position may count: no target columns are given, and the source has as many columns as the first one
	 * @return -1 if the source doesn't have the column
	 */
	static int find(Row source, String name, int position, Collection<String> known, boolean byPosition) {
		IColumn byName = source.getColumn(name);
		if (byName != null) {
			return source.indexOf(byName);
		}
		return byPosition && position < source.size() && !known.contains(source.getColumn(position).getName()) ? position : -1;
	}
}

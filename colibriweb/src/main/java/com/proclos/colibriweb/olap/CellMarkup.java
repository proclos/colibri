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

package com.proclos.colibriweb.olap;

import com.proclos.joc.ICellMarkup;

public class CellMarkup implements ICellMarkup {
	private String markup;
	private String title;

	public CellMarkup(String markup) {
		this.markup = markup;
	}

	public CellMarkup(String markup, String title) {
		this.markup = markup;
		this.title = title;
	}

	@Override
	public String getTitle() {
		return title;
	}

	public String getMarkup() {
		return markup != null ? markup : "";
	}

	public void setMarkup(String markup) {
		this.markup = markup;
	}
}

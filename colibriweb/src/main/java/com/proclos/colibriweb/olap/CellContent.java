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

import java.text.DecimalFormat;

import com.proclos.joc.ICellMarkup;

public class CellContent {

	private Double value;
	private DecimalFormat format;
	private ICellMarkup markup;

	public CellContent(Double value, DecimalFormat format, ICellMarkup markup) {
		this.setValue(value);
		this.setFormat(format);
		this.setMarkup(markup);
	}

	public Double getValue() {
		return value;
	}

	public void setValue(Double value) {
		this.value = value;
	}

	public DecimalFormat getFormat() {
		return format;
	}

	public void setFormat(DecimalFormat format) {
		this.format = format;
	}

	public ICellMarkup getMarkup() {
		return markup;
	}

	public void setMarkup(ICellMarkup markup) {
		this.markup = markup;
	}
}

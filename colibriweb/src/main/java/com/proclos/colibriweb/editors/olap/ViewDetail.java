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

package com.proclos.colibriweb.editors.olap;

import com.proclos.colibriweb.entity.olap.RowSumMode;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriUser;

public class ViewDetail extends LayoutDetail<View> {

	public ViewDetail() {
		super();
		setAutoCalc(true);
	}

	public ViewDetail(View v, ColibriUser user, ViewLoadResult existingDimensions) throws RuntimeException {
		super(v, user, null, v != null && v.getConnection() != null ? v.getConnection().getDynamicElementCache() : null, existingDimensions); // KJUB: no portal group
	}

	/** A View's own maxRows, else this many rows are laid out (when not sorted). */
	public static final int DEFAULT_ROW_LIMIT = 10000;

	/**
	 * A View lays out its own maxRows, else the first {@value #DEFAULT_ROW_LIMIT} rows; all of them with a sum row (the total
	 * is over every row).
	 */
	@Override
	protected int getRowLimit() {
		View view = getView();
		if (view == null || (view.getAppendRowSum() != null && view.getAppendRowSum() != RowSumMode.NONE)) {
			return Integer.MAX_VALUE;
		}
		return view.getMaxRows() != null && view.getMaxRows() > 0 ? view.getMaxRows() : DEFAULT_ROW_LIMIT;
	}

	@Override
	public View getEntity() {
		return getView();
	}

	@Override
	public void applyChanges() {
		saveToEntity();
	}

	@Override
	public void revertChanges() {
		// nothing to do. we already work on a transient entity provided by ViewEditor
	}

	@Override
	public void saveChanges() {
		applyChanges();
	}

	@Override
	public View getPersistedEntity() {
		return getEntity();
	}

	@Override
	public boolean isEmbedded() {
		return false;
	}

}

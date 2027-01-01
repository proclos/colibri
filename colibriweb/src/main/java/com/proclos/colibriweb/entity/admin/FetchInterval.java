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

package com.proclos.colibriweb.entity.admin;

import com.proclos.colibriweb.entity.SelectionItem;
import com.proclos.colibriweb.entity.UIDisplay;

import jakarta.persistence.Entity;
import jakarta.persistence.Transient;

@Entity
public class FetchInterval extends SelectionItem {

	/**
	 * 
	 */
	private static final long serialVersionUID = 9022948794070515791L;

	@Transient
	@UIDisplay(pos = 1, area = "left", link = true, width = "200px", visible = true, searchable = true)
	public String getName() {
		return super.getName();
	}

	@UIDisplay(pos = 2, area = "left", width = "200px", visible = true, searchable = true)
	@Override
	public String getLabel() {
		return super.getLabel();
	}

	@UIDisplay(pos = 99, area = "right", visible = true, searchable = true)
	@Override
	public String getDescription() {
		return super.getDescription();
	}

}

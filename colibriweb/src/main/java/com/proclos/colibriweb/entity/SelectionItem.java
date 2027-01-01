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

package com.proclos.colibriweb.entity;

import com.proclos.colibriweb.ISelectionItem;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

@MappedSuperclass
public abstract class SelectionItem extends BaseEntity implements ISelectionItem {
	/**
	 * 
	 */
	private static final long serialVersionUID = 4828839542606364886L;
	@Column(nullable = false, unique = true)
	private String name;
	private String label;
	@Column(length = 32768)
	private String description;
	private Integer sortOrder;
	@Column(columnDefinition = "BOOLEAN DEFAULT false")
	private Boolean immutable = false;

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (obj == null) {
			return false;
		}
		if (!(obj instanceof SelectionItem)) {
			return false;
		}
		SelectionItem other = (SelectionItem) obj;
		if (getId() == null) {
			if (other.getId() != null) {
				return false;
			}
		} else if (!getId().equals(other.getId())) {
			return false;
		}
		if (getName() == null) {
			if (other.getName() != null) {
				return false;
			}
		} else if (!getName().equals(other.getName())) {
			return false;
		}
		return true;
	}

	public String getDescription() {
		return description;
	}

	@Override
	public String getLabel() {
		return label != null ? label : name;
	}

	@Override
	public String getName() {
		return name;
	}

	public Integer getSortOrder() {
		return sortOrder;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((getName() == null) ? 0 : getName().hashCode());
		return result;
	}

	public boolean isImmutable() {
		return Boolean.TRUE.equals(immutable);
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public void setImmutable(Boolean immutable) {
		this.immutable = immutable;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}
}

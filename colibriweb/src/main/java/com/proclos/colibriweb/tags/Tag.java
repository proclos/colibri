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

package com.proclos.colibriweb.tags;

import com.proclos.colibriweb.entity.BaseEntity;

import jakarta.persistence.Entity;

/**
 * A word of the global tag list: what the tag inputs offer. Objects store the word itself ({@link ITaggable}), so
 * deleting a tag only stops it from being offered, and a tag is never renamed.
 */
@Entity
public class Tag extends BaseEntity {

	private static final long serialVersionUID = 1L;

	private String name;

	public Tag() {
	}

	public Tag(String name) {
		this.name = name;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getLabel() {
		return name;
	}

	@Override
	public void initialize(int level) {
	}
}

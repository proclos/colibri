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

package com.proclos.colibriweb.etl;

import java.util.Map;

import com.proclos.colibriweb.olap.DynamicDimension;

public class HeaderColumn implements Comparable<HeaderColumn> {

	public enum ColumnRole {
		SHARDING, ROW, COLUMN, FILTER, UNUSED, OTHER, MEASURE, VALUE
	}

	private int id;
	private String name;
	private Class<?> type = String.class;
	private DynamicDimension dynamicDimension;

	private Integer sortMode = null;
	private Boolean visible = true;
	private ColumnRole role = ColumnRole.OTHER;
	private Map<String, Boolean> visibilityOverride;
	private String style;
	private Integer width;

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public String getName() {
		return name;
	}

	public String getDisplayName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public Class<?> getType() {
		return type;
	}

	public void setType(Class<?> type) {
		this.type = type;
		if (type != null) {
			if (Number.class.isAssignableFrom(getType())) {
				setStyle("number");
			}
		}
	}

	public DynamicDimension getDynamicDimension() {
		return dynamicDimension;
	}

	public void setDynamicDimension(DynamicDimension dynamicDimension) {
		this.dynamicDimension = dynamicDimension;
	}

	public String toString() {
		return name;
	}

	public Integer getSortMode() {
		return sortMode;
	}

	public void setSortMode(Integer sortMode) {
		this.sortMode = sortMode;
	}

	public Integer getNextSortMode() {
		if (sortMode == null)
			return 1;
		return (sortMode + 1) % 3;
	}

	public Boolean getVisible() {
		if (visibilityOverride != null && visibilityOverride.containsKey(getName())) {
			return visibilityOverride.get(getName());
		}
		return visible;
	}

	public void setVisible(Boolean visible) {
		this.visible = visible;
		if (visibilityOverride != null) {
			visibilityOverride.put(getName(), visible);
		}
	}

	public String getStyle() {
		return style != null ? style : "defaultColumns";
	}

	public void setStyle(String style) {
		this.style = style;
	}

	public ColumnRole getRole() {
		return role;
	}

	public void setRole(ColumnRole role) {
		this.role = role;
	}

	public Map<String, Boolean> getVisibilityOverride() {
		return visibilityOverride;
	}

	public void setVisibilityOverride(Map<String, Boolean> visibilityOverride) {
		this.visibilityOverride = visibilityOverride;
	}

	@Override
	public int compareTo(HeaderColumn o) {
		return o.getRole().ordinal() - getRole().ordinal();
	}

	public Integer getWidth() {
		if (width != null) {
			return width;
		}
		if (getRole() == ColumnRole.ROW) {
			return 240;
		}
		return 120;
	}

	public void setWidth(Integer width) {
		this.width = width;
	}

}

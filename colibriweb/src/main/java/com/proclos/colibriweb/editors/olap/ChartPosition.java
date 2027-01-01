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

@Deprecated
public class ChartPosition {
	private Integer width = 0;
	private Integer height = 300;
	private Integer left = null;
	private String legendPos = "right";
	private Integer legendSize = 100;
	private String dataPos = "none";

	public ChartPosition() {
	}

	public ChartPosition(String str) {
		if (str != null) {
			String[] atts = str.split(";");
			for (String at : atts) {
				String[] parts = at.split(":");
				String name = parts[0];
				String value = parts[1];
				switch (name) {
					case "left":
						if ("null".equals(value))
							left = null;
						else
							left = Integer.valueOf(value);
						break;
					case "width":
						if ("null".equals(value))
							width = 100;
						else
							width = Integer.valueOf(value);
						break;
					case "height":
						if ("null".equals(value))
							height = 100;
						else
							height = Integer.valueOf(value);
						break;
					case "legendPos":
						legendPos = value;
						break;
					case "legendSize":
						if ("null".equals(value))
							legendSize = 100;
						else
							legendSize = Integer.valueOf(value);
						break;
					case "dataPos":
						if ("null".equals(value))
							dataPos = "none";
						else
							dataPos = value;
						break;
				}
			}
		}
	}

	public String toString() {
		String ret = "";
		if (left != null)
			ret += "left:" + left + ";";
		ret += "width:" + width + ";";
		ret += "height:" + height + ";";
		ret += "legendPos:" + legendPos + ";";
		ret += "legendSize:" + legendSize + ";";
		ret += "dataPos:" + dataPos + ";";
		return ret;
	}

	public Integer getWidth() {
		return width;
	}

	public void setWidth(Integer width) {
		this.width = width;
	}

	public Integer getHeight() {
		return height;
	}

	public void setHeight(Integer height) {
		this.height = height;
	}

	public Integer getLeft() {
		return left;
	}

	public void setLeft(Integer left) {
		this.left = left;
	}

	public String getLegendPos() {
		return legendPos;
	}

	public void setLegendPos(String legendPos) {
		this.legendPos = legendPos;
	}

	public Integer getLegendSize() {
		return legendSize;
	}

	public void setLegendSize(Integer legendSize) {
		this.legendSize = legendSize;
	}

	public String getDataPos() {
		return dataPos;
	}

	public void setDataPos(String dataPos) {
		this.dataPos = dataPos;
	}

}
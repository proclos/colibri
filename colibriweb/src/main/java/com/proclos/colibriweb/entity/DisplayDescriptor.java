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

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.proclos.colibriweb.ISelector;
import com.proclos.colibriweb.system.ColibriAnnotationInfo;

public class DisplayDescriptor implements Comparable<DisplayDescriptor> {

	private String name;
	private String display;
	private int pos;
	private String area;
	private String sort;
	private String temporalFormat;
	private boolean numeric;
	private boolean temporal;
	private boolean link;
	private boolean visible;
	private String style;
	private String type;
	private DateTimeFormatter dtf;
	private String addArg;
	private Method readMethod;
	private String width;

	private List<String> styleClass = new ArrayList<>();

	public DisplayDescriptor() {
	}

	public DisplayDescriptor(ColibriAnnotationInfo<UIDisplay> info, String moduleName) {

		UIDisplay annotation = info.getAnnotation();
		readMethod = info.getReadMethod();
		display = !annotation.display().isEmpty() ? annotation.display() : startUpperCase(info.getName());
		for (String ad : annotation.alternateDisplay()) {
			String[] parts = ad.split(";");
			if (parts.length == 2 && moduleName.startsWith(parts[0])) {
				display = parts[1];
			}
		}

		name = info.getName();
		sort = !annotation.sort().isEmpty() ? annotation.sort() : info.getName();
		for (String asv : annotation.additionalSortValues()) {
			String[] parts = asv.split(";");
			if (parts.length == 2 && moduleName.startsWith(parts[0])) {
				sort = parts[1];
			}
		}

		pos = annotation.pos();
		numeric = Number.class.isAssignableFrom(info.getType());
		temporal = Date.class.isAssignableFrom(info.getType()) || Instant.class.isAssignableFrom(info.getType())
				|| LocalDate.class.isAssignableFrom(info.getType()) || LocalDateTime.class.isAssignableFrom(info.getType());
		temporalFormat = annotation.format();
		dtf = DateTimeFormatter.ofPattern(temporalFormat);
		link = annotation.link();
		visible = annotation.visible();
		style = annotation.style();
		type = annotation.type();

		String styleClass = annotation.styleClass();
		if (!styleClass.isEmpty()) {
			for (String cl : styleClass.trim().split(" ")) {
				this.styleClass.add(cl);
			}
		}

		area = annotation.area();
		width = annotation.width();
	}

	public String getDisplayName() {
		return display;
	}

	public void setDisplay(String display) {
		this.display = display;
	}

	public String getCleanDisplayName() {
		return display.replaceAll("[.+/# ]", "");
	}

	public String getSort() {
		return sort;
	}

	public void setSort(String sort) {
		this.sort = sort;
	}

	public Integer getPos() {
		return pos;
	}

	public void setPos(Integer pos) {
		this.pos = pos;
	}

	public boolean isNumeric() {
		return numeric;
	}

	public void setNumeric(boolean numeric) {
		this.numeric = numeric;
	}

	public boolean isTemporal() {
		return temporal;
	}

	public void setTemporal(boolean temporal) {
		this.temporal = temporal;
	}

	public boolean isLink() {
		return link;
	}

	public void setLink(boolean link) {
		this.link = link;
	}

	public String getTemporalFormat() {
		return temporalFormat;
	}

	public void setTemporalFormat(String temporalFormat) {
		this.temporalFormat = temporalFormat;
	}

	public synchronized Object eval(Object object) {
		try {
			Object o = null;
			if (object != null) {
				o = readMethod.invoke(object);
				if (o instanceof Instant i) {
					return dtf.format(i.atZone(ZoneId.systemDefault()));
				}
				if (o instanceof LocalDateTime ldt) {
					return dtf.format(ldt);
				}
				if (o instanceof LocalDate ld) {
					return dtf.format(ld);
				}
				if (o instanceof Date d) {
					return dtf.format(d.toInstant().atZone(ZoneId.systemDefault()));
				}
				if (o instanceof ISelector) {
					return ((ISelector) o).getName();
				}
				return o;
			}
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	public synchronized Object eval(Object object, String param) {
		try {
			Object o = readMethod.invoke(object, addArg);
			if (o instanceof Instant i) {
				return dtf.format(i.atZone(ZoneId.systemDefault()));
			}
			if (o instanceof LocalDateTime ldt) {
				return dtf.format(ldt);
			}
			if (o instanceof LocalDate ld) {
				return dtf.format(ld);
			}
			if (o instanceof Date d) {
				return dtf.format(d.toInstant().atZone(ZoneId.systemDefault()));
			}
			return o;
		} catch (Exception e) {
			return null;
		}
	}

	private String startUpperCase(String name) {
		return name.length() > 1 ? name.substring(0, 1).toUpperCase() + name.substring(1) : name;
	}

	@Override
	public int compareTo(DisplayDescriptor o) {
		return getPos().compareTo(o.getPos());
	}

	public boolean isVisible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	public String getStyle() {
		if (getWidth() != null) {
			return "width:" + getWidth() + ";" + style;
		}
		return style;
	}

	public void setStyle(String style) {
		this.style = style;
	}

	public String getType() {
		return type;
	}

	public void setType(String type) {
		this.type = type;
	}

	public String getArea() {
		return area;
	}

	public void setArea(String area) {
		this.area = area;
	}

	public DisplayDescriptor copyOf() {

		// --- create new Descriptor -----------------------
		DisplayDescriptor copy = new DisplayDescriptor();

		// --- copy Attributes -----------------------------
		copy.name = this.name;
		copy.display = this.display;
		copy.pos = this.pos;
		copy.area = this.area;
		copy.sort = this.sort;
		copy.temporalFormat = this.temporalFormat;
		copy.numeric = this.numeric;
		copy.temporal = this.temporal;
		copy.link = this.link;
		copy.visible = this.visible;
		copy.style = this.style;
		copy.type = this.type;
		copy.dtf = DateTimeFormatter.ofPattern(this.temporalFormat);
		copy.addArg = this.addArg;
		copy.styleClass = new ArrayList<>(this.styleClass);
		copy.readMethod = this.readMethod;
		copy.width = width;

		// --- return copy ---------------------------------
		return copy;
	}

	public String getAddArg() {
		return addArg;
	}

	public void setAddArg(String addArg) {
		this.addArg = addArg;
	}

	public List<String> getStyleClass() {
		return styleClass;
	}

	public void setStyleClass(List<String> styleClass) {
		this.styleClass = styleClass;
	}

	public String getColumnStyles() {
		String ret = "";

		for (String str : getStyleClass()) {
			ret += str;
			ret += " ";
		}

		return ret;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getWidth() {
		return width;
	}

	public void setWidth(String width) {
		this.width = width;
	}

}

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

package com.proclos.colibriweb.undo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Variable;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.modules.HibernateUtil;

/**
 * The objects whose changes can be taken back, each with the database rows that make it up ({@link Rows}), parents before
 * children. A row belongs to one object only: a dashboard's Views, widgets and their own dynamic elements are the
 * dashboard's.
 */
public enum ObjectType {

	PROJECT("project", "project", table("project", "id = ?"), table("project_colibrigroup", "project_id = ?")),
	/** An ETL component; also a connection of a KJUB project. */
	COMPONENT("component", "component", table("component", "id = ?"), table("component_colibrigroup", "component_id = ?")),
	VARIABLE("variable", "variable", table("variable", "id = ?"), table("project_variable", "variables_id = ?")),
	DASHBOARD("dashboard", "dashboard", table("dashboard", "id = ?"), table("dashboard_colibrigroup", "dashboard_id = ?"),
			table("component", "dashboard_id = ?"),
			table("component_colibrigroup", "component_id in (select id from component where dashboard_id = ?)"),
			table("dynamicelement", "view_id in (select id from component where dashboard_id = ?)"),
			table("elementaccess", "element_id in (select id from dynamicelement where view_id in (select id from component where dashboard_id = ?))"),
			table("chartviewsetting", "view_id in (select id from component where dashboard_id = ?)")),
	VIEW("View", "component", table("component", "id = ?"), table("component_colibrigroup", "component_id = ?"),
			table("dynamicelement", "view_id = ?"),
			table("elementaccess", "element_id in (select id from dynamicelement where view_id = ?)"),
			table("chartviewsetting", "view_id = ?")),
	DIMENSION("dimension", "manageddimension", table("manageddimension", "id = ?")),
	DYNAMIC_ELEMENT("dynamic element", "dynamicelement", table("dynamicelement", "id = ?"), table("elementaccess", "element_id = ?")),
	ATTRIBUTE("composite attribute", "managedattribute", table("managedattribute", "id = ?")),
	ACCESS("access restriction", "dimensionaccess", table("dimensionaccess", "id = ?"), table("elementaccess", "dimension_id = ?")),
	CELL_FORMAT("cell format", "cellformat", table("cellformat", "id = ?"));

	/** Rows of one table belonging to an object: {@code where} with one ? for the object's id. */
	record Table(String name, String where) {

		/** A join table: its rows have no id of their own. */
		boolean join() {
			return name.endsWith("_colibrigroup") || name.equals("project_variable");
		}
	}

	/** The order in which rows are written, whatever object they belong to; deleted in reverse. */
	static final List<String> WRITE_ORDER = List.of("project", "dashboard", "component", "manageddimension", "managedattribute", "dynamicelement",
			"dimensionaccess", "elementaccess", "chartviewsetting", "cellformat", "variable", "project_variable", "project_colibrigroup",
			"dashboard_colibrigroup", "component_colibrigroup");

	final String label;
	/** The table of the object's own row. */
	final String root;
	final List<Table> tables;

	ObjectType(String label, String root, Table... tables) {
		this.label = label;
		this.root = root;
		this.tables = List.of(tables);
	}

	private static Table table(String name, String where) {
		return new Table(name, where);
	}

	public String getLabel() {
		return label;
	}

	List<String> tableNames() {
		List<String> names = new ArrayList<>(tables.stream().map(Table::name).toList());
		return Collections.unmodifiableList(names);
	}

	/** An object by its type and id. */
	public record Ref(ObjectType type, long id) {
	}

	/** The object a changed entity belongs to; null when it is none of these, or not stored yet and without an id. */
	static Ref of(Object changed) {
		Object entity = HibernateUtil.unproxy(changed);
		return switch (entity) {
		case null -> null;
		case DashboardView v when v.getDashboard() != null -> ref(DASHBOARD, v.getDashboard());
		case View v -> ref(VIEW, v);
		case Component c -> ref(COMPONENT, c);
		case Dashboard d -> ref(DASHBOARD, d);
		case Project p -> ref(PROJECT, p);
		case Variable v -> ref(VARIABLE, v);
		case ManagedDimension d -> ref(DIMENSION, d);
		case ManagedAttribute a -> ref(ATTRIBUTE, a);
		case DynamicElement e -> e.getView() != null ? of(e.getView()) : ref(DYNAMIC_ELEMENT, e);
		case DimensionAccess a -> ref(ACCESS, a);
		case ElementAccess a -> a.getElement() != null ? of(a.getElement()) : of(a.getDimension());
		case ChartViewSetting s -> of(s.getView());
		case CellFormat f -> ref(CELL_FORMAT, f);
		default -> null;
		};
	}

	/** Whether the entity is only a part of the object that {@link #of} names for it. */
	static boolean isPart(Object changed) {
		return switch (HibernateUtil.unproxy(changed)) {
		case DashboardView v -> v.getDashboard() != null;
		case DynamicElement e -> e.getView() != null;
		case ElementAccess a -> true;
		case ChartViewSetting s -> true;
		case null, default -> false;
		};
	}

	private static Ref ref(ObjectType type, IBaseEntity entity) {
		Long id = entity.getId();
		return id == null || id <= 0 ? null : new Ref(type, id); // the editors give objects not stored yet a negative id
	}
}

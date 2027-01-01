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

package com.proclos.colibriweb.entity.etl;

import com.proclos.etl.core.component.ITypes.ComponentsManagers;

public interface ComponentTypes {

	int PROJECT = 0;
	int CONNECTION = 1;
	int EXTRACT = 2;
	int TRANSFORM = 3;
	int FUNCTION = 30;
	int LOAD = 4;
	int JOB = 5;
	int SOURCE = 23;
	int VIEW = 101;
	int DASHBOARDVIEW = 111;

	String PROJECT_Value = "0";
	String CONNECTION_Value = "1";
	String EXTRACT_Value = "2";
	String TRANSFORM_Value = "3";
	String FUNCTION_Value = "30";
	String VIEW_Value = "101";
	String LOAD_Value = "4";
	String JOB_Value = "5";
	String DASHBOARDVIEW_Value = "111";

	public static int getComponentType(String etlType) {
		ComponentsManagers manager = ComponentsManagers.valueOf(etlType);
		switch (manager) {
		case connections:
			return CONNECTION;
		case extracts:
			return EXTRACT;
		case transforms:
			return TRANSFORM;
		case loads:
			return LOAD;
		case jobs:
			return JOB;
		default:
			return -1;
		}
	}

}

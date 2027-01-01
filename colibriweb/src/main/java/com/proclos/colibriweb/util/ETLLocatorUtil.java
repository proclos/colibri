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

package com.proclos.colibriweb.util;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.source.ITreeSource;

public class ETLLocatorUtil {

	public static Locator getLocator(Component instance) {
		Locator locator = new Locator().add(instance.getProject().getName()).add(getManagerName(instance.getdType(), false))
				.add(instance.getName() != null ? instance.getName() : IContext.defaultName);
		return locator;
	}

	public static String getManagerName(Integer dType) {
		return getManagerName(dType, false);
	}

	public static String getManagerName(int dType, boolean asSources) {
		switch (dType) {
		case ComponentTypes.CONNECTION:
			return ITypes.Connections;
		case ComponentTypes.EXTRACT:
			return asSources ? ITypes.Sources : ITypes.Extracts;
		case ComponentTypes.TRANSFORM:
			return asSources ? ITypes.Sources : ITypes.Transforms;
		case ComponentTypes.FUNCTION:
			return ITypes.Functions;
		case ComponentTypes.LOAD:
			return ITypes.Loads;
		case ComponentTypes.JOB:
			return ITypes.Jobs;
		default: {
			return null;
		}
		}
	}

	public static int getComponentType(String managerName) {
		switch (ITypes.Managers.valueOf(managerName)) {
		case connections:
			return ComponentTypes.CONNECTION;
		case extracts:
			return ComponentTypes.EXTRACT;
		case transforms:
			return ComponentTypes.TRANSFORM;
		case loads:
			return ComponentTypes.LOAD;
		case jobs:
			return ComponentTypes.JOB;
		case functions:
			return ComponentTypes.FUNCTION;
		default:
			return -1;
		}
	}

	public static String getComponentTypeName(int dType) {
		String managerName = getManagerName(dType, false);
		return managerName != null ? managerName.substring(0, managerName.length() - 1) : null;
	}

	public static boolean isTreeSource(Object object) throws Exception {
		if (object != null && object instanceof Component) {
			Component component = (Component) object;
			if (component.getdType() != null) {
				ComponentDescriptor sd = ComponentFactory.getInstance().getComponentDescriptor(component.getType(),
						ETLLocatorUtil.getManagerName(component.getdType(), false));
				return (ITreeSource.class.isAssignableFrom(ComponentFactory.loadClass(sd.getClassName())));
			}
		}
		return false;
	}

}

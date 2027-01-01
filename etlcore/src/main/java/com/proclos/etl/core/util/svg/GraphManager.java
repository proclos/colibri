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

package com.proclos.etl.core.util.svg;

import java.util.Properties;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;

public class GraphManager {

	private static GraphManager manager = null;

	private GraphManager() {
	}

	public static synchronized GraphManager getInstance() {
		if (manager == null) {
			manager = new GraphManager();
		}
		return manager;
	}

	public synchronized String getSVG(IProject project, String componentName, Properties graphProperties) throws ConfigurationException, ComponentRuntimeException {
		Locator compLoc = Locator.parse(componentName);
		if (ConfigManager.getInstance().findElement(compLoc) == null) {
			throw new ConfigurationException(
					compLoc.getManager().substring(0, compLoc.getManager().length() - 1) + " " + compLoc.getName() + " was not found.");
		}
		GraphUtilNG gu = new GraphUtilNG(project, componentName, graphProperties);
		gu.generate();
		return gu.getSVG();
	}

}

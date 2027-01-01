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

import java.io.IOException;

import org.jdom2.Element;
import org.jdom2.JDOMException;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.util.XMLUtil;

public class ContextUtil {

	public static IContext createDefaultExecutionContext(String project) throws ConfigurationException, CreationException, ComponentRuntimeException {
		IContext defaultContext = ConfigManager.getInstance().getContext(project, IContext.defaultName);
		IContext localContext = ContextManager.getInstance().provide(defaultContext, project, null);
		ContextManager.getInstance().remove(localContext.getName()); // remove from global manager, since this is local and we change name.
		localContext.setName(defaultContext.getName()); // fake context name to be treated as default context
		return localContext;
	}

	public static IOLAPConnection createEtlOlapConnection(String project, Element config) throws ComponentRuntimeException {
		try {
			try (IContext c = createDefaultExecutionContext(project)) {
				Locator locator = new Locator().add(project).add(ITypes.Connections).add(config.getAttributeValue("name", "default"));
				c.getConfigManager().add(locator, config);
				return (IOLAPConnection) c.getComponent(locator);
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public static IOLAPConnection createEtlOlapConnection(String project, String xml) throws ComponentRuntimeException {
		try {
			Element config = XMLUtil.stringTojdom(xml);
			return createEtlOlapConnection(project, config);
		} catch (JDOMException | IOException e) {
			throw new ComponentRuntimeException(e);
		}
	}

}

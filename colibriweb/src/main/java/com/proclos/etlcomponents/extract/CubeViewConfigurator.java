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

package com.proclos.etlcomponents.extract;

import com.proclos.etl.core.util.Errors;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.etl.location.ColibriFileManagerProvider;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocationProvider;

public class CubeViewConfigurator extends TableSourceConfigurator {

	private View view;

	public boolean ommitColumnHeader() {
		return Objects.equals(getXML().getChildTextNormalize("ommitColumnHeader"), "true");
	}

	public boolean ommitRowHeader() {
		return Objects.equals(getXML().getChildTextNormalize("ommitRowHeader"), "true");
	}

	public String getView() {
		return getXML().getChildTextNormalize("view");
	}

	public String getNumberFormat() {
		return getXML().getChildTextNormalize("numberFormat");
	}

	public Map<String, String> getFilterMap() {
		Map<String, String> result = new HashMap<>();
		Element mapping = getXML().getChild("filter");
		if (mapping != null) {
			for (Element m : getChildren(mapping, "dimension")) {
				result.put(m.getAttributeValue("name"), m.getAttributeValue("element"));
			}
		}
		return result;
	}

	public String getLanguage() {
		return getXML().getChildTextNormalize("language");
	}

	// Note: viewDefintion, cubeName, etc are calculated as side effect here. Works, because getConnection is called always first
	public View getColibriView() throws ConfigurationException {
		String projectName = getLocator().getRootName();
		String viewName = getView();
		IFileLocationProvider provider = FileLocationManager.getProvider(FileLocation.FILEMANAGER);
		if (provider instanceof ColibriFileManagerProvider) {
			try {
				ColibriFileManagerProvider p = (ColibriFileManagerProvider) provider;
				view = p.provide(getExecutionUserName()).getView(projectName, viewName);
				return view;
			} catch (ComponentRuntimeException e) {
				throw new ConfigurationException(Errors.describe(e), e);
			}
		} else {
			throw new ConfigurationException("Needs a colibri provider to work.");
		}
	}

}

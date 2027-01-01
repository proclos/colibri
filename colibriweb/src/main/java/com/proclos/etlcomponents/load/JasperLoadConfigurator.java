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

package com.proclos.etlcomponents.load;

import com.proclos.etl.core.util.Errors;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.text.StringEscapeUtils;
import org.jdom2.Element;

import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.ViewSource;
import com.proclos.etl.core.util.FileUtil;

public class JasperLoadConfigurator extends BasicConfigurator {

	private Map<String, ISource> sources;

	/**
	 * gets the connection for writing data to the external resource.
	 * 
	 * @return the Connection
	 * @throws ConfigurationException
	 */
	public IConnection getConnection() throws ConfigurationException {
		Element connection = getXML().getChild("connection");
		if (connection != null) {
			String connectionID = connection.getAttributeValue("nameref");
			return (IConnection) getContext().getComponent(getLocator().getRootLocator().add(ITypes.Connections).add(connectionID));
		}
		return null;
	}

	/**
	 * gets the sources used as input mapped by their original name. This is useful, when views use other names than the underlying sources. At the moment this is not the case
	 * 
	 * @return the sources mapped by their original name
	 * @throws ConfigurationException
	 */
	public Map<String, ISource> getSources() throws ConfigurationException {
		if (sources == null) {
			sources = new LinkedHashMap<String, ISource>();
			Element datasources = getXML().getChild("sources");
			List<Element> ds = datasources.getChildren("source");
			for (int j = 0; j < ds.size(); j++) {
				Element e = ds.get(j);
				String sourceName = e.getAttributeValue("alias", e.getAttributeValue("nameref"));
				try {
					ISource viewSource = SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), getContext(), getContext(), e);
					sources.put(sourceName, viewSource);
				} catch (CreationException ex) {
					throw new ConfigurationException(Errors.describe(ex), ex);
				}
			}
		}
		return sources;
	}

	public String getReport() {
		return StringEscapeUtils.unescapeXml(getXML().getChildText("report"));
	}

	public Boolean cacheReport() {
		return Boolean.valueOf(getXML().getChildTextNormalize("cacheReport"));
	}

	public String getFilePath() {
		String filename = getXML().getChildTextNormalize("file");
		if (FileUtil.isRelativ(filename))
			return FileUtil.convertPath(Settings.getInstance().getDataDir() + "/" + filename);
		else
			return filename;
	}

	public boolean firstSourceIsMain() {
		return !"false".equalsIgnoreCase(getXML().getChildTextNormalize("firstSourceIsMain")); // true unless switched off, as the schema says
	}

	public Locale getLocale() {
		String language = getXML().getChildTextNormalize("language");
		String country = getXML().getChildTextNormalize("country");
		if (country == null && language == null) {
			return Locale.getDefault();
		} else {
			return new Locale(language != null ? language : LocaleUtil.getDefaultLanguage(), country != null ? country : LocaleUtil.getDefaultCountry());
		}

	}

}

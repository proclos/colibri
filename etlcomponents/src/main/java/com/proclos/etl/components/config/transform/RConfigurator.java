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

package com.proclos.etl.components.config.transform;

import org.jdom2.Element;

public class RConfigurator extends TableTransformConfigurator {

	public String getScript() {
		return suppressPackageStartupMessages() + getXML().getChildTextTrim("script");
	}

	public String getDataset() {
		return getXML().getChild("script").getAttributeValue("dataset", getName());
	}

	public boolean useMemoryBuffer() {
		return getXML().getChild("script").getAttributeValue("buffer", "file").equalsIgnoreCase("memory");
	}

	public String suppressPackageStartupMessages() {
		Element packages = getXML().getChild("packages");
		StringBuilder sb = new StringBuilder();
		if (packages != null) {
			for (Element externalP : packages.getChildren("package")) {
				String name = externalP.getAttributeValue("name");
				sb.append("if (!suppressPackageStartupMessages(require(\"" + name + "\"))) stop(\"Package " + name + " not available\")\n");
			}
		}
		return sb.toString();
	}

}

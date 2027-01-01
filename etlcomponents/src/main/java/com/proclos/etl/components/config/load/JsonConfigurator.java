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

package com.proclos.etl.components.config.load;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;

public class JsonConfigurator extends FileConfigurator {

	public String getRootName() throws ConfigurationException {
		Element e = getXML().getChild("root");
		if (e != null && !e.getTextTrim().isEmpty())
			return e.getTextTrim();
		else
			return "data"; // default value for Json root node
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}
}

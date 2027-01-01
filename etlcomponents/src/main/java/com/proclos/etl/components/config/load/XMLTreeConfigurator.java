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
import com.proclos.etl.core.node.xml.XMLDeNormalizer;
import com.proclos.etl.core.node.xml.XMLNormalizer;

public class XMLTreeConfigurator extends FileConfigurator {

	private XMLDeNormalizer denormalizer;

	public XMLDeNormalizer getDenormalizer() {
		return denormalizer;
	}

	private void setDeNormalizer() throws ConfigurationException {
		denormalizer = new XMLDeNormalizer();
		Element n = getXML().getChild("denormalizer");
		if (n != null) {
			String elementSource = n.getChildTextTrim("xmlelement");
			String contentSource = n.getChildTextTrim("xmlcontent");
			String etlElement = n.getChildTextTrim("etlelement");
			if (elementSource == null || elementSource.isEmpty())
				elementSource = XMLNormalizer.defaultElementTarget;
			if (contentSource == null || contentSource.isEmpty())
				contentSource = XMLNormalizer.defaultContentTarget;
			if (etlElement != null && etlElement.isEmpty())
				etlElement = null;
			denormalizer.setElementSource(elementSource);
			denormalizer.setContentSource(contentSource);
			denormalizer.setEtlElement(etlElement);
		} else {
			denormalizer.setElementSource(XMLNormalizer.defaultElementTarget);
			denormalizer.setContentSource(XMLNormalizer.defaultContentTarget);
		}
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setDeNormalizer();
	}
}

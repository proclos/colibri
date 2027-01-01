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

package com.proclos.etl.components.config.extract;

import org.jdom2.Element;

import com.proclos.etl.components.extract.JsonNormalizer;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.node.xml.XMLNormalizer;

public class JsonTreeExtractConfigurator extends TreeSourceConfigurator {

	private JsonNormalizer normalizer;

	public JsonNormalizer getNormalizer() {
		return normalizer;
	}

	private void setNormalizer() throws ConfigurationException {
		normalizer = new JsonNormalizer();
		Element n = getXML().getChild("normalizer");
		if (n != null) {
			String elementTarget = n.getChildTextTrim("xmlelement");
			String contentTarget = n.getChildTextTrim("xmlcontent");
			String etlElement = n.getChildTextTrim("etlelement");
			if (elementTarget == null || elementTarget.isEmpty())
				elementTarget = XMLNormalizer.defaultElementTarget;
			if (contentTarget == null || contentTarget.isEmpty())
				contentTarget = XMLNormalizer.defaultContentTarget;
			if (etlElement == null || etlElement.isEmpty())
				etlElement = null;
			normalizer.setElementTarget(elementTarget);
			normalizer.setContentTarget(contentTarget);
			normalizer.setEtlElement(etlElement);
		} else {
			normalizer.setElementTarget(XMLNormalizer.defaultElementTarget);
			normalizer.setContentTarget(XMLNormalizer.defaultContentTarget);
		}
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setNormalizer();
	}

}

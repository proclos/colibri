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

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.xml.XMLDeNormalizer;
import com.proclos.etl.core.node.xml.XMLNormalizer;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.IView;

public class XsltTransformConfigurator extends TreeSourceConfigurator {

	private ITreeSource source;

	private XMLNormalizer normalizer;
	private XMLDeNormalizer denormalizer;

	public XMLDeNormalizer getDenormalizer() {
		return denormalizer;
	}

	public XMLNormalizer getNormalizer() {
		return normalizer;
	}

	private void setNormalizer() throws ConfigurationException {
		normalizer = new XMLNormalizer();
		Element n = getXML().getChild("normalizer");
		if (n != null) {
			String elementTarget = n.getChildTextTrim("xmlelement");
			String contentTarget = n.getChildTextTrim("xmlcontent");
			String eltElement = n.getChildTextTrim("etlelement");
			if (elementTarget == null || elementTarget.isEmpty())
				elementTarget = XMLNormalizer.defaultElementTarget;
			if (contentTarget == null || contentTarget.isEmpty())
				contentTarget = XMLNormalizer.defaultContentTarget;
			normalizer.setElementTarget(elementTarget);
			normalizer.setContentTarget(contentTarget);
			normalizer.setEtlElement(eltElement);
		}
	}

	private void setDenormalizer(XMLNormalizer normalizer) throws ConfigurationException {
		denormalizer = new XMLDeNormalizer();
		denormalizer.setElementSource(normalizer.getElementTarget());
		denormalizer.setContentSource(normalizer.getContentTarget());
	}

	protected void setSource() throws ConfigurationException {
		TransformConfigUtil util = new TransformConfigUtil(getXML(), getLocator(), getContext());
		IComponent source = util.getSources().get(0);
		if (source instanceof IView) {
			IView view = (IView) source;
			if (view.isTreeBased()) {
				this.source = (ITreeSource) source;
			} else
				throw new ConfigurationException("Source has to be tree based.");
		}
	}

	public ITreeSource getSource() {
		return source;
	}

	public String getXslt() {
		return getXML().getChildTextTrim("xslt");
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setSource();
		setNormalizer();
		setDenormalizer(getNormalizer());
	}

}

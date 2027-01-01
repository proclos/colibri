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

import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import org.jdom2.Element;

import com.proclos.etl.components.config.extract.DimensionExtractConfigurator;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.IView;

public class TreeViewConfigurator extends DimensionExtractConfigurator {

	private ITreeSource source;
	private TransformConfigUtil util;

	protected void setSource() throws ConfigurationException {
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

	public DimensionFilterDefinition getDimensionFilterDefinition() throws ConfigurationException {
		Element filter = getXML().getChild("query");
		Element scripts = getXML().getChild("scripts");
		return new DimensionFilterDefinition(getContext(), filter, scripts, FilterModes.rootToNodes);
	}

	/**
	 * Older configurations: conditions directly under the query are wrapped into one block (conditions), and the
	 * attributes of the former grouping by attribute (query/@type AND/OR, condition/@logicaloperator) are dropped.
	 * Conditions are applied in order, as in the extracts.
	 */
	@Override
	public Element convertXml(Element xml) {
		Element query = xml.getChild("query", xml.getNamespace());
		if (query != null) {
			query.removeAttribute("type");
			ConfigConverter.wrapFilterConditions(query);
			for (Element block : query.getChildren("conditions", query.getNamespace())) {
				for (Element condition : block.getChildren()) {
					condition.removeAttribute("logicaloperator");
				}
			}
		}
		return xml;
	}

	protected void setDimension() {
		// no dimension present
	}

	public void configure() throws ConfigurationException {
		super.configure();
		util = new TransformConfigUtil(getXML(), getLocator(), getContext());
		setSource();
	}

	protected TransformConfigUtil getConfigUtil() {
		return util;
	}

}

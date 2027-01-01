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

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.transform.ColumnConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement.ElementType;

public class TreeTransformConfigurator extends TreeViewConfigurator implements ITransformConfigurator {

	private Row row;

	@Override
	public Row getRow() throws ComponentRuntimeException {
		return row;
	}

	@Override
	public List<IComponent> getSources() throws ConfigurationException {
		return getConfigUtil().getSources();
	}

	@Override
	public List<IComponent> getFunctions() throws ConfigurationException {
		return getConfigUtil().getFunctions();
	}

	public Views getFormat() throws ConfigurationException {
		Element sources = getXML().getChild("sources");
		if (sources != null) {
			Element source = sources.getChild("source");
			if (source != null)
				return Views.valueOf(source.getAttributeValue("format", "ea").toUpperCase());
		}
		return Views.EA;
	}

	private Element getTarget() {
		return getXML().getChild("target");
	}

	private Row setupRow() throws ConfigurationException {
		Element target = getTarget();
		if (target != null) {
			Row row = new Row();
			ColumnConfigurator conf = new ColumnConfigurator(getName());
			List<Element> columns = getChildren(getTarget(), "attribute");
			for (int j = 0; j < columns.size(); j++) {
				Element column = columns.get(j);
				String inputName = conf.getInputName(column);
				String name = conf.getColumnName(column, inputName);
				String value = conf.getInputValue(column);
				if (inputName.equals(NamingUtil.skipColumn()))
					continue;
				ElementType elementType = ElementType.ELEMENT_STRING;
				if (column.getAttributeValue("type", "string").equalsIgnoreCase("numeric")) {
					elementType = ElementType.ELEMENT_NUMERIC;
				}
				Attribute a = new Attribute(name, elementType);
				AttributeNode aNode = ColumnNodeFactory.getInstance().createAttributeNode(a, new Column(inputName));
				if (value != null)
					aNode.setValue(value);
				row.addColumn(aNode);
			}
			return row;
		}
		return null;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		row = setupRow();
	}

}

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

package com.proclos.etl.components.extract;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.ConstantTableProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeBuildProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement.ElementType;

public class ConstantTreeExtract extends TreeSource implements IExtract {

	private Element data;

	public ConstantTreeExtract() {
		setConfigurator(new TreeSourceConfigurator());
	}

	public TreeSourceConfigurator getConfigurator() {
		return super.getConfigurator();
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		IProcessor tableProc = initProcessor(new ConstantTableProcessor(data, 0), Facets.OUTPUT);
		TreeBuildProcessor treeBuilder = new TreeBuildProcessor(tableProc, Views.LEWTA);

		List<AttributeNode> attributes = new ArrayList<AttributeNode>();
		Row row = tableProc.getOutputDescription();
		for (int i = 4; i < row.size(); i++) {
			attributes.add(ColumnNodeFactory.getInstance().createAttributeNode(new Attribute(row.getColumn(i).getName(), ElementType.ELEMENT_STRING), null));
		}
		treeBuilder.setAttributes(attributes);
		initProcessor(treeBuilder, Facets.HIDDEN).run();
		setTreeManager(treeBuilder.getManager());
		return treeBuilder;
	}

	public void init() throws InitializationException {
		super.init();
		try {
			data = getConfigurator().getXML().getChild("data");
			if (data == null) {
				data = new Element("data");
				Element header = new Element("header");
				data.addContent(header);
				header.addContent(new Element("value").setText(NamingUtil.getElementnameLevel()));
				header.addContent(new Element("value").setText(NamingUtil.getElementnameElement()));
				header.addContent(new Element("value").setText(NamingUtil.getElementnameWeight()));
				header.addContent(new Element("value").setText(NamingUtil.getElementnameNodeType()));
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

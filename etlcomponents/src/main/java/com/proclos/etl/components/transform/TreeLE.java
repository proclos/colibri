/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.components.transform;

import com.proclos.etl.components.config.transform.TreeLEConfigurator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeBuildProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;

public class TreeLE extends TreePC implements ITransform {

	public TreeLE() {
		setConfigurator(new TreeLEConfigurator());
	}

	public TreeLEConfigurator getConfigurator() {
		return (TreeLEConfigurator) super.getConfigurator();
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		TreeBuildProcessor treeBuilder = new TreeBuildProcessor(getSourceProcessor(getSampleSize()), Views.LEWTA);
		treeBuilder.setAttributes(getAttributes().getColumns(AttributeNode.class));
		treeBuilder.setDefaultElement(defaultElement);
		treeBuilder.setDefaultParentElement(defaultParentElement);
		treeBuilder.setConsolidationMode(getConfigurator().getConsolidationMode());
		initProcessor(treeBuilder, Facets.HIDDEN).run();
		treeBuilder.getManager().sort(getConfigurator().getSorterDefintion(), getConfigurator().isSortPositions(), true);
		setTreeManager(treeBuilder.getManager());
		return treeBuilder;
	}

}

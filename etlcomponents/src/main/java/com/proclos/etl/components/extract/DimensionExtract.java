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

package com.proclos.etl.components.extract;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.extract.DimensionExtractConfigurator;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;
import com.proclos.etl.core.source.processor.TreeViewProcessor;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class DimensionExtract extends TreeSource implements IExtract {

	private IDimension dimension;
	private String dimensionName;
	private DimensionFilter filter;
	private DimensionFilterDefinition definition;
	private boolean withAttributes;

	private static final Logger log = LogManager.getLogger(DimensionExtract.class);

	public DimensionExtract() {
		setConfigurator(new DimensionExtractConfigurator());
	}

	public DimensionExtractConfigurator getConfigurator() {
		return (DimensionExtractConfigurator) super.getConfigurator();
	}

	public IOLAPConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IOLAPConnection))
			return (IOLAPConnection) connection;
		throw new ComponentRuntimeException("OLAP connection is needed for extract " + getName() + ".");
	}

	protected IDimension getDimensionObj() throws ComponentRuntimeException {
		if (dimension == null) {
			IDatabase d = getConnection().getDatabase(false, true);
			dimension = d.getDimensionByName(dimensionName);
			if (dimension == null) {
				throw new ComponentRuntimeException("Dimension " + dimensionName + " not found in database " + getConnection().getDatabase() + ".");
			}
		}
		return dimension;
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		log.info("Data retrieval from " + getLocator().getManager().substring(0, getLocator().getManager().length() - 1) + " " + getName());
		IDimension dimension = getDimensionObj();
		IDimension manager = null;
		if (definition.getAllConditions().size() > 0) {
			filter = new DimensionFilter(dimension, definition);
			ITreeManager treeManager = new TreeManager(dimension.getName());
			if (withAttributes)
				treeManager.addAttributes(dimension.getAttributes(), true);
			filter.configure();
			treeManager.addElements(filter.getElements(), true);
			manager = treeManager;
		} else {
			manager = dimension;
		}
		setTreeManager(manager);
		return initTreeProcessor(new TreeManagerProcessor(manager), Facets.HIDDEN);
	}

	public void setDimensionName(String dimensionName) {
		this.dimensionName = dimensionName;
	}

	public void setWithAttributes(boolean withAttributes) {
		this.withAttributes = withAttributes;
	}

	public Row getAttributes() throws ComponentRuntimeException {
		Row result = new Row();
		if (withAttributes) {
			IDimension dimension = getDimensionObj();
			for (IAttribute a : dimension.getAttributes()) {
				result.addColumn(ColumnNodeFactory.getInstance().createAttributeNode(new Attribute(a), null));
			}
		}
		return result;
	}

	public Row getOutputDescription(Views view) throws ComponentRuntimeException {
		switch (view) {
			case FH:
			case FHW:
			case FHWA: {
				return super.getOutputDescription(view);
			}
			default: {
				// We are not level dependent and thus can directly use raw dimension
				try (ITreeProcessor p = initTreeProcessor(new TreeManagerProcessor(getDimensionObj()), Facets.HIDDEN);
						ITreeProcessor v = initTreeProcessor(new TreeViewProcessor(p, view), Facets.HIDDEN)) {
					return v.getOutputDescription();
				}
			}
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			definition = getConfigurator().getDimensionFilterDefinition();
			setDimensionName(getConfigurator().getDimensionName());
			setWithAttributes(getConfigurator().hasAttributesFilter() || getConfigurator().getWithAttributes());
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}
}

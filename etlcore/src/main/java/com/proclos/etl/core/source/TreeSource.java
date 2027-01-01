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

package com.proclos.etl.core.source;

import java.time.Instant;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;
import com.proclos.etl.core.source.processor.TreeViewProcessor;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;

/**
 * Abstract base class for all sources having an internal tree representation, which can be rendered in multiple column-oriented ways using views. All concrete tree based sources
 * should inherit from this class.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class TreeSource extends TableSource implements ITreeSource {

	private IDimension nodemanager = new TreeManager("default");
	private ITreeProcessor treeProcessor;
	private Instant timestamp = null;
	private boolean preserveTreeOnInvalidate = false;

	public TreeSource() {
		setConfigurator(new TreeSourceConfigurator());
	}

	public TreeSourceConfigurator getConfigurator() {
		return (TreeSourceConfigurator) super.getConfigurator();
	}

	protected void invalidateTreeCache() {
		timestamp = null;
	}

	protected void stampTreeCache() {
		timestamp = Instant.now();
	}

	protected boolean isTreeCacheDirty() {
		return ((timestamp == null));
	}

	/**
	 * Does the actual tree building
	 * 
	 * @return the built tree
	 * @throws ComponentRuntimeException
	 */
	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		return initTreeProcessor(new TreeManagerProcessor(getTreeManager()), Facets.HIDDEN);
	}

	/**
	 * generates the internal tree representation, unless it it already built on valid (cache not expired)
	 */
	public synchronized ITreeProcessor generate() throws ComponentRuntimeException {
		if (isExecutable() && isTreeCacheDirty()) {
			boolean autocommit = getTreeManager().isAutoCommit();
			getTreeManager().setAutoCommit(false);
			// register and build via processor
			treeProcessor = buildTree();
			getTreeManager().setAutoCommit(autocommit);
			stampTreeCache();
			return initTreeProcessor(new TreeManagerProcessor(treeProcessor), Facets.OUTPUT); // return processor including actual tree build time
		}
		return initTreeProcessor(new TreeManagerProcessor(getTreeManager()), Facets.OUTPUT); // return processor from cache with no tree build time
	}

	protected Views getFormat(Views format, Views fallback) {
		return format.equals(Views.NONE) ? fallback : format;
	}

	public IProcessor getProcessor(Views view) throws ComponentRuntimeException {
		return initProcessor(new TreeViewProcessor(this, getFormat(view, Views.PC)), Facets.OUTPUT);
	}

	public IDimension getTreeManager() {
		return nodemanager;
	}

	protected ITreeProcessor getBuildTreeProcessor() throws ComponentRuntimeException {
		return (treeProcessor != null && !isTreeCacheDirty()) ? treeProcessor : generate();
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		// Tree sources should not be cached. But if they are cached, the standard processor is returned
		IProcessor processor = getProcessor(getFormat());
		processor.setLastRow(size);
		return processor;
	}

	protected void setTreeManager(IDimension manager) {
		if (manager != null) {
			nodemanager = manager;
			invalidateTreeCache();
		}
	}

	public Row getAttributes() throws ComponentRuntimeException {
		IAttribute[] attributes = getBuildTreeProcessor().getManager().getAttributes();
		Row result = new Row();
		for (IAttribute a : attributes) {
			result.addColumn(ColumnNodeFactory.getInstance().createAttributeNode(a, null));
		}
		return result;
	}

	public Row getOutputDescription(Views view) throws ComponentRuntimeException {
		Row row = getProcessor(view).getOutputDescription();
		row.setName(view.toString());
		return row;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return getOutputDescription(getFormat());
	}

	public void test() throws ComponentRuntimeException {
		generate();
	}

	public void invalidate() {
		super.invalidate();
		if (!isPreserveTreeOnInvalidate()) {
			setTreeManager(new TreeManager("default"));
			invalidateTreeCache();
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			setTreeManager(getConfigurator().getNodeManager());
			setCaching(CacheTypes.none);
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	public boolean isPreserveTreeOnInvalidate() {
		return preserveTreeOnInvalidate;
	}

	public void setPreserveTreeOnInvalidate(boolean preserveTreeOnInvalidate) {
		this.preserveTreeOnInvalidate = preserveTreeOnInvalidate;
	}
}

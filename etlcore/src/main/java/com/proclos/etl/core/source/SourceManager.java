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

import java.util.LinkedList;
import java.util.List;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Manager Class for DataSources
 * 
 * @author Christian Schwarzinger
 *
 */
public class SourceManager extends Manager {
	private LinkedList<ISource> sources = new LinkedList<ISource>();
	private boolean allowDuplicates = false;

	public void setAllowDuplicates(boolean allowDuplicates) {
		this.allowDuplicates = allowDuplicates;
	}

	/**
	 * adds a dataSource
	 * 
	 * @param datasource object
	 */
	public ISource add(IComponent datasource) throws ComponentRuntimeException {
		if (datasource instanceof ISource) {
			ISource old = (ISource) super.add(datasource);
			if (!allowDuplicates)
				sources.remove(old);
			sources.add((ISource) datasource);
			return old;
		}
		throw new ComponentRuntimeException("Failed to add non Source object");
	}

	/**
	 * gets the datasource by name
	 * 
	 * @param name the source name
	 * @return the source object (if registered)
	 */
	public ISource get(String name) {
		return (ISource) super.get(name);
	}

	public ISource remove(String name) {
		ISource source = (ISource) super.remove(name);
		if (source != null) {
			sources.remove(source);
		}
		return source;
	}

	/**
	 * gets all managed datasources
	 */
	public ISource[] getAll() {
		return sources.toArray(new ISource[sources.size()]);
	}

	/**
	 * gets processors for all registered sources. (convenience method)
	 * 
	 * @return a list of processors
	 * @throws ComponentRuntimeException
	 */
	public List<IProcessor> getProcessors(int size) throws ComponentRuntimeException {
		LinkedList<IProcessor> processors = new LinkedList<IProcessor>();
		for (ISource s : sources) {
			processors.add(s.getProcessor(size));
		}
		return processors;
	}

	/**
	 * gets all registered sources in a list. (convenience method)
	 * 
	 * @return a list of all rgistered sources
	 */
	public List<ISource> getSources() {
		LinkedList<ISource> tables = new LinkedList<ISource>();
		for (ISource s : sources) {
			tables.add(s);
		}
		return tables;
	}

	/**
	 * gets a list of all registered tree based sources.
	 * 
	 * @return a list of tree based sources
	 */
	public List<ITreeSource> getTreeSources() {
		LinkedList<ITreeSource> trees = new LinkedList<ITreeSource>();
		for (ISource s : sources) {
			if ((s instanceof ITreeSource))
				trees.add((ITreeSource) s);
		}
		return trees;
	}

	/**
	 * gets a list of all registered views
	 * 
	 * @return a list of views
	 */
	public List<IView> getViews() {
		LinkedList<IView> views = new LinkedList<IView>();
		for (ISource s : sources) {
			if ((s instanceof IView))
				views.add((IView) s);
		}
		return views;
	}

	/**
	 * gets the position of a source in this manager.
	 * 
	 * @param name the name of the source
	 * @return the source position in the internal list.
	 */
	public int indexOf(String name) {
		return sources.indexOf(get(name));
	}

	public ISource add(Element datasource) throws CreationException, ComponentRuntimeException {
		String type = datasource.getAttributeValue("type");
		ISource ds = ComponentFactory.getInstance().createExtract(type, this, getContext(), datasource);
		add(ds);
		return ds;
	}

	public String getName() {
		return ITypes.Sources;
	}

	/**
	 * invalidates all sources registered in this manager.
	 */
	public void invalidate() {
		for (ISource s : sources) {
			s.invalidate();
		}
	}

	public void clear() {
		super.clear();
		sources.clear();
	}

}

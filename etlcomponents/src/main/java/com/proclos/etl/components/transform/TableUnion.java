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

import com.proclos.etl.core.util.Errors;

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.components.config.transform.TableUnionConfigurator;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.ViewSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ListProcessorsProvider;
import com.proclos.etl.core.source.processor.LoopProcessor;
import com.proclos.etl.core.source.processor.UnionProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;

public class TableUnion extends TableSource implements ITransform {

	protected SourceManager baseManager = new SourceManager();
	protected SourceManager loopManager = new SourceManager();
	protected boolean typeWarnings = false;

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor bases = null;
		if (!loopManager.isEmpty()) { // there are loops
			IProcessor loops = initProcessor(UnionProcessor.getInstance(new ListProcessorsProvider(loopManager.getProcessors(0)), typeWarnings, null),
					Facets.HIDDEN);
			IProcessor loopProcesor = initProcessor(new LoopProcessor(loops, baseManager, size, getConfigurator().enableCrossContextCaching(), getTargetRow()),
					Facets.INPUT);
			bases = initProcessor(loopProcesor, Facets.OUTPUT);
		} else { // no loops, just a union
			IProcessor unionProcessor = initProcessor(
					UnionProcessor.getInstance(new ListProcessorsProvider(baseManager.getProcessors(size)), typeWarnings, getTargetRow()), Facets.INPUT);
			bases = initProcessor(unionProcessor, Facets.OUTPUT);
		}
		bases.setLastRow(size);
		return bases;
	}

	public TableUnion() {
		setConfigurator(new TableUnionConfigurator());
	}

	public TableUnionConfigurator getConfigurator() {
		return (TableUnionConfigurator) super.getConfigurator();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			baseManager.setAllowDuplicates(true);
			loopManager.setAllowDuplicates(true);
			// put all sources in a source manager for dependency management but additionally use different managers for base-sources and loop-sources
			SourceManager manager = new SourceManager();
			addManager(manager);
			List<IComponent> bases = getConfigurator().getSources();
			manager.addAll(bases);
			baseManager.addAll(bases);
			for (Element l : getConfigurator().getLoopElements()) {
				ISource loop = SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), this, getContext(), l);
				loopManager.add(loop);
				manager.add(loop);
			}
			typeWarnings = getConfigurator().getParameter("warnings", "false").equalsIgnoreCase("true");
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

	protected Row getTargetRow() throws ComponentRuntimeException {
		return getConfigurator().getRow() == null ? null : getConfigurator().getRow().clone();
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (getTargetRow() != null) {
			return getTargetRow();
		} else {
			return super.getOutputDescription();
		}
	}

}

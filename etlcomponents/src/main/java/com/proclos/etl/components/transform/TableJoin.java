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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.transform.TableJoinConfigurator;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.Conditions;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.JoinDefinition;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.Match;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;

public class TableJoin extends TableSource implements ITransform {

	private JoinDefinition joinDefinition;
	private CacheTypes persist = CacheTypes.none;
	private static final Logger log = LogManager.getLogger(TableJoin.class);

	public TableJoin() {
		setConfigurator(new TableJoinConfigurator());
	}

	public TableJoinConfigurator getConfigurator() {
		return (TableJoinConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		CacheTypes myCacheType = persist;
		if (myCacheType.equals(CacheTypes.disk) || myCacheType.equals(CacheTypes.memory)) {
			log.debug("Using Persistent Join");
			IProcessor processor = initProcessor(new PersistentJoin(this, joinDefinition, getSourceManager(), myCacheType, size), Facets.OUTPUT);
			return processor;
		} else {
			log.debug("Using Lookup Join");
			IProcessor p = initProcessor(new LookupJoin(this, joinDefinition, getSourceManager()), Facets.OUTPUT);
			p.setLastRow(size);
			return p;
		}
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row columns = new Row();
		for (ISource s : getSourceManager().getAll()) {
			columns.addColumns(s.getOutputDescription());
		}
		return columns;
	}

	private CacheTypes getPersistence(List<JoinDefinition> definitions) {
		boolean result = getConfigurator().persist();
		if (!result) {
			for (JoinDefinition d : definitions) {
				for (Match m : d.getMatches()) {
					if (!m.getCondition().equals(Conditions.EQ)) {
						log.debug("Join Condition " + m.getCondition().toString() + " in transform " + getName()
								+ " needs persistence. Switching to memory join.");
						return CacheTypes.memory; // so an in memory sql join
					}
				}
				if (d.getType().equalsIgnoreCase("full")) {
					log.debug("Full join in transform " + getName() + " needs persistence. Switching to memory join.");
					return CacheTypes.memory; // do an in memory sql join
				}
			}
			return CacheTypes.none; // do Lookup Join
		}
		return CacheTypes.disk; // do persistent disk join
	}

	public void init() throws InitializationException {
		super.init();
		try {
			List<JoinDefinition> definitions = getConfigurator().getJoins();
			persist = getPersistence(definitions);
			joinDefinition = definitions.get(0);
			SourceManager manager = new SourceManager();
			manager.addAll(getConfigurator().getSources());
			addManager(manager);
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}
}

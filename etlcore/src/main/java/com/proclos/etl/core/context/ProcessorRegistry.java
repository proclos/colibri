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

package com.proclos.etl.core.context;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.execution.IExecutionDetail;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

public class ProcessorRegistry {

	private LinkedHashMap<String, List<IProcessor>> registry = new LinkedHashMap<String, List<IProcessor>>();
	private Set<IProcessor> connectionProcessors = new HashSet<>();
	private Map<String, IComponent> componentMap = new HashMap<String, IComponent>();
	private static final Logger log = LogManager.getLogger(ProcessorRegistry.class);

	private String getKey(IComponent component) {
		String key = component.getClass().getCanonicalName() + "_" + component.getLocator().toString();
		return key;
	}

	private List<IProcessor> get(IComponent component) {
		return registry.get(getKey(component));
	}

	private void register(IComponent component, List<IProcessor> processors) {
		String key = getKey(component);
		registry.put(key, processors);
		componentMap.put(key, component);
	}

	public synchronized void addProcessor(IProcessor processor) {
		if (processor.getFacet().equals(Facets.CONNECTION)) {
			connectionProcessors.add(processor);
		} else {
			IComponent owner = processor.getOwner();
			List<IProcessor> list = get(owner);
			if (list == null) {
				list = new ArrayList<IProcessor>();
				register(owner, list);
			}
			if (!list.contains(processor)) {
				// check that there is only one output processor and only one input processor
				if (processor.getFacet().equals(Facets.INPUT)) {
					for (IProcessor p : list) {
						if (p.getFacet().equals(Facets.INPUT) && !p.getClass().equals(processor.getClass()))
							processor.setFacet(Facets.HIDDEN); // first registered input processor wins. all instances of this class are considered
					}
				}
				if (processor.getFacet().equals(Facets.OUTPUT)) {
					for (IProcessor p : list) {
						if (p.getFacet().equals(Facets.OUTPUT) && !p.getClass().equals(processor.getClass()))
							p.setFacet(Facets.HIDDEN); // last registered output processor wins. all instances of this class are considered
					}
				}
				list.add(processor);
			}
		}
	}

	public synchronized void addLoad(ILoad load) {
		addComponent(load);
	}

	/** A component that gets a detail row even without processors: a load, a job step, anything charged time. */
	public synchronized void addComponent(IComponent component) {
		List<IProcessor> list = get(component);
		if (list == null) {
			register(component, new ArrayList<IProcessor>());
		}
	}

	private void closeProcessor(Collection<IProcessor> processors) {
		for (IProcessor p : processors) {
			try {
				p.close();
			} catch (Exception e) {
				// SWALLOW.
			}
		}
	}

	public void close() {
		closeProcessor(connectionProcessors);
		for (List<IProcessor> processorList : registry.values()) {
			closeProcessor(processorList);
		}
	}

	public synchronized void clear() {
		close();
		registry.clear();
		componentMap.clear();
		connectionProcessors.clear();
	}

	public List<IProcessor> getProcessorsByOwner(IComponent component) {
		if (component != null) {
			List<IProcessor> result = get(component);
			return result != null ? result : new ArrayList<IProcessor>();
		} else {
			List<IProcessor> result = new ArrayList<IProcessor>();
			for (List<IProcessor> ppc : registry.values()) {
				result.addAll(ppc);
			}
			return result;
		}
	}

	private boolean isLoad(IComponent c) {
		return (c instanceof ILoad);
	}

	/** The rows a processor passed on; a tree handed over as a whole (getManager(), not iterated) counts its elements. */
	private long rows(IProcessor p) {
		int rows = p.getRowsAccepted();
		if (rows == 0 && p instanceof ITreeProcessor tree) {
			try {
				return tree.getManager() != null ? tree.getManager().getElements().length : 0;
			} catch (Exception e) {
				return 0; // a figure for the details only, never a reason to fail
			}
		}
		return rows;
	}

	private void fixMissingOutput(IExecutionDetail d, IComponent c) {
		if (c instanceof ITransform && d.getProcessedOutputRows().longValue() == 0 && !isLoad(c)) {
			d.setProcessedOutputRows(d.getProcessedInputRows()); // we have no special output processor.
			d.setOutputCalls(d.getInputCalls());
		}
	}

	/**
	 * The details per component of this context: runtime is the component's self time from its {@link ExecutionTimer}
	 * account (in microseconds), drained, so a time is reported once even if a component is registered in two contexts;
	 * rows and calls come from its input and output processors. Called once per context (Context.collectDetails).
	 */
	public synchronized Map<String, IExecutionDetail> getExecutionDetails() {
		Map<String, IExecutionDetail> result = new LinkedHashMap<String, IExecutionDetail>();
		for (String k : new ArrayList<>(registry.keySet())) { // a copy: reading an account may register its component
			IComponent c = componentMap.get(k);
			IExecutionDetail d = result.get(c.getLocator().toString());
			if (d == null) {
				d = StateManager.getInstance().provideDetail();
				d.setLocator(c.getLocator().toString());
				try {
					d.setScope(!c.getLocator().isRoot() ? ITypes.MainManagers.valueOf(c.getLocator().getManager()) : ITypes.MainManagers.connections); // fix: this may be an internal connection (drillthrough)
					d.setType(c.getConfigurator().getXML().getAttributeValue("type"));
				} catch (Exception e) {
					log.warn("Execution detail of " + c.getLocator() + " without scope or type: " + Errors.describe(e), e);
				}
				result.put(d.getLocator(), d);
			} else {
				if (d.getType() == null) // happens for View Sources
					d.setType(c.getConfigurator().getXML().getAttributeValue("type"));
			}
			ExecutionTimer.Account account = c.getTimeAccount();
			if (account != null) {
				d.setRuntime(d.getRuntime().longValue() + account.drainNanos() / 1000); // time in micro seconds
			}
			List<IProcessor> processors = new ArrayList<>(get(c)); // a copy: asking a tree that failed for its elements builds it again
			long hiddenRows = 0;
			for (IProcessor p : processors) {
				switch (p.getFacet()) {
				case INPUT: {
					d.setProcessedInputRows(d.getProcessedInputRows().longValue() + rows(p));
					d.setInputCalls(d.getInputCalls() + 1);
					break;
				}
				case OUTPUT: {
					if (!(c instanceof IView)) {
						d.setProcessedOutputRows(d.getProcessedOutputRows().longValue() + rows(p));
						d.setOutputCalls(d.getOutputCalls() + 1);
					}
					break;
				}
				default:
					hiddenRows = Math.max(hiddenRows, rows(p));
				}
			}
			if (isLoad(c) && d.getProcessedInputRows().longValue() == 0) {
				// an OLAP load reads through processors of its own that it registers as hidden (alias, element processors)
				d.setProcessedInputRows(hiddenRows);
			}
			fixMissingOutput(d, c);
		}
		/*
		 * for (ExecutionDetail d : result.values()) { d.setRuntime(d.getRuntime() / 1000000); //strip runtime to ms }
		 */
		return result;
	}

}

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

package com.proclos.etl.core.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.ViewSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.MailUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.util.TypeConversionUtil;

/**
 * Common API for all functions for convenience methods and interaction with ETL-Server functionality. Especially useful for scripting functions.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class BaseAPI extends ScriptAPI {

	private HashMap<String, IProcessor> processors = new HashMap<String, IProcessor>();
	private HashMap<String, Source> sources = new HashMap<String, Source>();
	private MailUtil mailer;

	protected class APIProcessor extends Processor {

		public APIProcessor(IProcessor processor) throws ComponentRuntimeException {
			setSourceProcessor(processor);
			setOwner(processor.getOwner());
			setFacet(Facets.HIDDEN);
			initialize();
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			return getSourceProcessor().next() != null;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return getSourceProcessor().current();
		}

		@Override
		protected void init() throws ComponentRuntimeException {
		}

		@Override
		protected void cleanUp() {
			if (!getComponentContext().equals(getOwner().getContext())) {
				// we were running in own context. clear it.
				getOwner().getContext().clear();
			}
			processors.remove(getOwner().getName());
			sources.remove(getOwner().getName());
		}

	}

	/**
	 * fast test if a given input data is numeric or not
	 * 
	 * @param inputData
	 *            the data to be tested for being numeric
	 * @return true, if numeric, false otherwise.
	 */
	public boolean isNumeric(String inputData) {
		return TypeConversionUtil.isNumeric(TypeConversionUtil.convertToNumericString(inputData));
	}

	protected Locator getContextLocator(String type, String name) {
		Locator locator = new Locator().add(getProjectName()).add(type).add(name);
		locator.setContext(getComponentContext().getName());
		return locator;
	}

	protected IContext getDynamicContext(IComponent component) throws Exception {
		boolean newContextNeeded = false;
		Properties variablesSet = getApiProperties();
		// check if source uses any variables redefined by the script
		if (!variablesSet.isEmpty()) {
			Set<String> dependentVariables = new HashSet<String>();
			dependentVariables.addAll(component.getConfigurator().getResolvedVariables());
			for (IComponent c : component.getDependencies()) {
				dependentVariables.addAll(c.getConfigurator().getResolvedVariables());
			}
			for (String v : dependentVariables) {
				if (variablesSet.containsKey(v)) {
					newContextNeeded = true;
				}
			}
		}
		if (newContextNeeded) {
			IContext dynamicContext = ContextManager.getInstance().provide(getComponentContext(), getProjectName(), getComponentContext().getState());
			dynamicContext.addVariables(variablesSet);
			return dynamicContext;
		} else {
			return getComponentContext();
		}
	}

	/**
	 * sets up a new {@link IProcessor Processor} for access to a {@link ISource Source}. Variables for usage within the source can be set via {@link #setProperty(String, String)}
	 * 
	 * @param source
	 *            the name of the source
	 * @param format
	 *            the format of the processor for tree sources. Ignored for table sources.
	 * @param size
	 *            the size of the processor
	 * @return a new processor for this source
	 * @throws ComponentRuntimeException
	 */
	protected IProcessor setupProcessor(@Scanable(type = ITypes.Managers.sources) String name, String format, int size) throws ComponentRuntimeException {
		try {
			IProcessor processor = null;
			Locator l = getContextLocator(ITypes.Sources, name);
			ISource source = (ISource) getComponentContext().getConfigManager().getComponent(l, getComponentContext().getName());
			IContext processorContext = getDynamicContext(source);
			source = new ViewSource(l, processorContext, format);
			processor = new APIProcessor(source.getProcessor(size));
			// check if this processor replaces a processor with the same name and close old processor if so.
			IProcessor oldProcessor = processors.remove(name);
			if (oldProcessor != null) {
				oldProcessor.close();
			}
			processors.put(name, processor);
			return processor;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	/**
	 * sets up a new {@link IProcessor Processor} for access to a {@link ISource Source}. Variables for usage within the source can be set via {@link #setProperty(String, String)}
	 * 
	 * @param source
	 *            the name of the source
	 * @return a new processor for this source
	 * @throws ComponentRuntimeException
	 */
	protected IProcessor setupProcessor(@Scanable(type = ITypes.Managers.sources) String name) throws ComponentRuntimeException {
		return setupProcessor(name, null, 0);
	}

	/**
	 * gets a {@link IProcessor Processor} for access to a {@link ISource Source}. If no processor exists for this source, a new one is created via {@link #setupProcessor(String)}.
	 * Else the existing processor is returned.
	 * 
	 * @param source
	 *            the name of the source
	 * @return the processor processing this source
	 * @throws ComponentRuntimeException
	 */
	protected IProcessor getProcessor(@Scanable(type = ITypes.Managers.sources) String name) throws ComponentRuntimeException {
		IProcessor processor = processors.get(name);
		if (processor == null)
			processor = setupProcessor(name);
		return processor;
	}

	public Source initSource(@Scanable(type = ITypes.Managers.sources) String name, String format, int size) {
		Source source;
		try {
			source = new Source(setupProcessor(name, format, size), this::fail);
		} catch (Exception e) {
			fail("Could not initialise source " + name + ": " + Errors.describe(e), Errors.internal(e));
			return null;
		}
		sources.put(name, source);
		return source;
	}

	public Source initSource(@Scanable(type = ITypes.Managers.sources) String name) {
		return initSource(name, null, 0);
	}

	public Source getSource(@Scanable(type = ITypes.Managers.sources) String name) {
		Source source = sources.get(name);
		if (source == null)
			source = initSource(name);
		return source;
	}

	// is done by end of execution
	public void close() {
		ArrayList<IProcessor> list = new ArrayList<>();
		list.addAll(processors.values());
		for (IProcessor p : list)
			p.close();
		sources.clear();
		processors.clear();
		mailer = null;
		super.close();
	}

	public MailUtil getMailer() {
		if (mailer == null)
			mailer = new MailUtil();
		return mailer;
	}

	public String getLocalFilesDir() {
		return Settings.getInstance().getDataDir();
	}

	public SSLModes getSSLMode(String mode) {
		return SSLModes.valueOf(mode);
	}

}

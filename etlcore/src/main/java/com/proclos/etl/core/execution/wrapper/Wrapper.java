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

package com.proclos.etl.core.execution.wrapper;

import java.util.ArrayList;
import java.util.Properties;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

/**
 * Abstract wrapper class for providing the {@link IExecutable} Interface for components initially not implementing it and / or enabling them to perform some runtime action in a
 * save {@link Execution} environment. This runtime action is arbitrary and has to be defined by implementing classes in the {@link #execute()} method.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Wrapper implements IExecutable {

	private IComponent component;

	public Wrapper(IComponent component) {
		this.component = component;
	}

	protected IComponent getComponent() {
		return component;
	}

	/**
	 * here the desired runtime functionality should be implemented, typically by delegation to another method.
	 */
	public abstract void execute();

	public ExecutionState getState() {
		return getContext().getState();
	}

	public boolean isExecutable() {
		return getState().isExecutable();
	}

	/*
	 * public void setState(ExecutionState state) { this.state = state; }
	 */

	public IConfigurator getConfigurator() {
		return component.getConfigurator();
	}

	public ArrayList<IComponent> getDependencies() {
		ArrayList<IComponent> result = component.getDependencies();
		result.add(0, component);
		return result;
	}

	public ArrayList<IComponent> getDependencies(ArrayList<IComponent> list, boolean recursive) {
		return component.getDependencies(list, recursive);
	}

	public IManager getManager(String type) {
		return component.getManager(type);
	}

	public IManager[] getManagers() {
		return component.getManagers();
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return component.getOutputDescription();
	}

	public void initialize() throws InitializationException {
		component.initialize();
	}

	public boolean isDirty(boolean checkDependencies) {
		return component.isDirty(checkDependencies);
	}

	public void setDirty() {
		component.setDirty();
	}

	public void test() throws ComponentRuntimeException {
		component.test();
	}

	public IContext getContext() {
		return component.getContext();
	}

	public String getContextName() {
		return component.getContextName();
	}

	public Locator getLocator() {
		return component.getLocator();
	}

	public String getName() {
		return component.getName();
	}

	public Properties getParameter() {
		return component.getParameter();
	}

	public void setLocator(Locator locator, IContext locatable) {
		component.setLocator(locator, locatable);
	}

	public Element getComponentDescription() throws ConfigurationException {
		return component.getComponentDescription();
	}

	public void setConfigurator(IConfigurator configurator) {
		component.setConfigurator(configurator);
	}

	public int compareTo(IComponent argument) {
		return component.compareTo(argument);
	}

	public IProcessor initProcessor(IProcessor processor, Facets facet) throws ComponentRuntimeException {
		return component.initProcessor(processor, facet);
	}

	public ITreeProcessor initTreeProcessor(ITreeProcessor processor, Facets facet) throws ComponentRuntimeException {
		return component.initTreeProcessor(processor, facet);
	}
}

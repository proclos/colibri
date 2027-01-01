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

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.ViewSourceConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeBuildProcessor;
import com.proclos.etl.core.source.processor.TreeViewProcessor;
import com.proclos.joc.IDimension;

/**
 * A Source proxy class implementing the view interface to unify the access to table and tree based sources. Uses its own cache for sorting the results of the underlying source, if
 * specified so.
 * 
 * @author Christian Schwarzinger
 *
 */
public class ViewSource extends TreeSource implements IView {

	private static final Logger log = LogManager.getLogger(ViewSource.class);
	private ISource baseSource;

	public ViewSource() {
		notifyRetrieval = false;
		setConfigurator(new ViewSourceConfigurator());
	}

	/**
	 * returns a minimal static ComponentDescriptor for this view. Since Views are not defined in any component.xml files this is necessary for using factories to create this source
	 * with a given xml snipped from a project definition.
	 * 
	 * @return the Component Descriptor describing this Source for Factories.
	 */
	public static ComponentDescriptor getViewDescriptor() {
		return new ComponentDescriptor("view", null, ViewSource.class.getCanonicalName(), ITypes.Sources, false, null, null, null, null);
	}

	/**
	 * Constructor to directly create a ViewSource without the help of a factory and a xml-configuration
	 * 
	 * @param locator
	 *            the locator of the underlying base source
	 * @param context
	 *            the context of this source
	 * @param format
	 *            the view format to use to render the output
	 * @throws InitializationException
	 */
	public ViewSource(Locator locator, IContext context, String format) throws InitializationException {
		notifyRetrieval = false;
		Element xml = new Element("source");
		xml.setAttribute("nameref", locator.getName());
		if (format != null)
			xml.setAttribute("format", format);
		ViewSourceConfigurator configurator = new ViewSourceConfigurator();
		configurator.setLocator(locator.clone().reduce(), context);
		configurator.setXML(xml, new ArrayList<String>());
		setConfigurator(configurator);
		initialize();
	}

	public ViewSourceConfigurator getConfigurator() {
		return (ViewSourceConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public IConnection getConnection() {
		// view source has no connection;
		return null;
	}

	public Views getFormat() {
		return (super.getFormat().equals(Views.NONE)) ? getBaseSource().getFormat() : super.getFormat();
	}

	public Row getAttributes() throws ComponentRuntimeException {
		if (getBaseSource() instanceof ITreeSource)
			return ((ITreeSource) getBaseSource()).getAttributes();
		return new Row();
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		// take the appropriate processor in table format from the source
		// this method is not called, when direct rendering can be made. This is the case with TreeSources
		// this method is called, when the source format is identical to the target format (direct throughput).
		IProcessor result = null;
		if (getBaseSource() instanceof ITreeSource) {
			// get source processor in view format.
			result = ((ITreeSource) getBaseSource()).getProcessor(getFormat());
			result.setLastRow(size);
		} else {
			result = getBaseSource().getProcessor(size);
		}
		return result;
	}

	public ITreeProcessor renderTree(IView.Views format) throws ComponentRuntimeException {
		if (isTreeBased()) {
			return generate();
		} else { // do implicit conversion with format, which is disabled in standard generate method
			ITreeProcessor processor = initTreeProcessor(new TreeBuildProcessor(getProcessor(getSampleSize()), format), Facets.OUTPUT);
			processor.run();
			setTreeManager(processor.getManager());
			return processor;
		}
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		if (isTreeBased()) {
			ITreeSource source = (ITreeSource) getBaseSource();
			// Directly take tree. Do not call getSourceProcessor to convert to a table.
			source.setPreserveTreeOnInvalidate(isPreserveTreeOnInvalidate());
			ITreeProcessor sourceProcessor = source.generate();
			IDimension manager = sourceProcessor.getManager();
			setTreeManager(manager);
			return sourceProcessor;
		} else {
			throw new ComponentRuntimeException("Source " + getBaseSource().getName() + " does not support views, since it implements no tree representation.");
		}
	}

	public ISource getBaseSource() {
		return baseSource;
	}

	public IProcessor getProcessor() throws ComponentRuntimeException {
		return getProcessor(getFormat());
	}

	public IProcessor getProcessor(Views view) throws ComponentRuntimeException {
		IProcessor processor = null;
		if (isTreeBased()) {
			// processor will call the generate method of this view to return an appropriate tree. The generate method holds all logic necessary
			processor = initProcessor(new TreeViewProcessor(this, view), Facets.OUTPUT);
			processor.setLastRow(getSampleSize());
		} else {// deliver implicit format as is
				// use standard variant with callback an getSourceProcessor and caching mechanism if needed.
			processor = getProcessor(getSampleSize());
		}
		return processor;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (isTreeBased()) {
			ITreeSource source = (ITreeSource) getBaseSource();
			return source.getOutputDescription(getFormat());
		} else {
			return getBaseSource().getOutputDescription(); // pass through from source
		}
	}

	public boolean isTreeBased() {
		// source is a tree source
		return ((getBaseSource() instanceof ITreeSource));
	}

	public boolean isCachingExplicit() {
		return getBaseSource().isCachingExplicit();
	}

	protected String getPersistentSignature(boolean explicitCache, Logger log) throws ComponentRuntimeException {
		String baseSignature = super.getPersistentSignature(explicitCache, log);
		if (isTreeBased() && !Views.NONE.equals(getFormat())) {
			return "View" + getFormat().toString() + baseSignature; // prepend discriminator for tree sources
		}
		return baseSignature;
	}

	protected void postInit() throws InitializationException {
		super.postInit();
		if (isTreeBased() && !Views.NONE.equals(getFormat())) {// cschw only tweak locator if treebased and multiple view may exists on tree. if tablebased base source persistence can be used thus!
			getLocator().setPersistentSchema(getContextName() + "View" + getFormat().toString());
		} else {// Erase all base source schema information and force context as schema
			getLocator().setPersistentSchema(null);
		}
	}

	public void test() throws ComponentRuntimeException {
		if (isTreeBased()) {
			super.test();
		} else {
			getBaseSource().test();
		}
	}

	public void execute() {
		if (isTreeBased() && Views.NONE.equals(super.getFormat())) {
			try {
				setPreserveTreeOnInvalidate(true);
				generate();
			} catch (Exception e) {
				getContext().fail(log, "Failed to generate tree from source " + getName() + " : " + Errors.describe(e), e);
			}
		} else {
			super.execute();
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			addManager(new SourceManager());
			baseSource = getConfigurator().getSource();
			// reset locator to source locator
			setLocator(baseSource.getLocator().clone(), getContext());
			getSourceManager().add(baseSource);
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}
}

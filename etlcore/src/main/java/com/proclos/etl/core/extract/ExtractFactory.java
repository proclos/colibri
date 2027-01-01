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

package com.proclos.etl.core.extract;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.source.SourceFactory;

/**
 * Factory class for the creation of {@link IExtract Extracts}
 * 
 * @author Christian Schwarzinger
 *
 */
public class ExtractFactory extends SourceFactory {

	private static final ExtractFactory instance = new ExtractFactory();

	public ExtractFactory() {
	}

	/**
	 * gets the static instance
	 * 
	 * @return the singleton Factory instance
	 */
	public static ExtractFactory getInstance() {
		return instance;
	}

	/**
	 * creates a new {@link IExtract Extract} from a config
	 * 
	 * @param descriptor the descriptor holding static component information from a component.xml
	 * @param parent     the parent object of this connection, usually a {@link ExtractManager}
	 * @param context    the context to use for extract creation
	 * @param config     the XML configuration of the extract
	 * @return a newly created extract
	 * @throws CreationException, if anything goes wrong in this process
	 */
	public IExtract newExtract(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		// add here some extra things when needed. for now it is just a source
		return (IExtract) newSource(descriptor, parent, context, config);
	}

}

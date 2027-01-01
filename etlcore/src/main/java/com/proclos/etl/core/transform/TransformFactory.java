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

package com.proclos.etl.core.transform;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.source.SourceFactory;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class TransformFactory extends SourceFactory {

	private static final TransformFactory instance = new TransformFactory();

	public TransformFactory() {
	}

	/**
	 * gets the static instance
	 * 
	 * @return the TransformFactory
	 */
	public static TransformFactory getInstance() {
		return instance;
	}

	/**
	 * creates a new Pipeline
	 * 
	 * @param properties the data necessary for DataSource creation and initialization
	 * @return
	 */
	public ITransform newTransform(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		// add here some extra things when needed. for now it is just a source
		return (ITransform) newSource(descriptor, parent, context, config);
	}

}

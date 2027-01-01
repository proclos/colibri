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

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.SourceManager;

/**
 * Manager Class for {@link IExtract Extracts}
 * 
 * @author Christian Schwarzinger
 *
 */
public class ExtractManager extends SourceManager {

	public ExtractManager() {
	}

	/**
	 * Adds an Extract by receiving its configuration as xml, delegating the creating process to
	 * {@link ComponentFactory#createExtract(String, com.proclos.etl.core.component.ILocatable, com.proclos.etl.core.context.IContext, Element)}
	 */
	public IExtract add(Element config) throws CreationException, ComponentRuntimeException {
		String type = config.getAttributeValue("type");
		IExtract extractObject = ComponentFactory.getInstance().createExtract(type, this, getContext(), config);
		add(extractObject);
		return extractObject;
	}

	public String getName() {
		return ITypes.Extracts;
	}

}

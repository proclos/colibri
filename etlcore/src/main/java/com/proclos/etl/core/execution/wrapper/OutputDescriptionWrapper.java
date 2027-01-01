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

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.IExecutable;

import org.apache.logging.log4j.LogManager;

/**
 * Wrapper class to provide the {@link IExecutable} Interface for components to deliver the component output description in runtime via the {@link Execution} mechanism.
 * 
 * @author Christian Schwarzinger
 *
 */
public class OutputDescriptionWrapper extends Wrapper {

	private static final Logger log = LogManager.getLogger(OutputDescriptionWrapper.class);

	public OutputDescriptionWrapper(IComponent component) {
		super(component);
	}

	/**
	 * Delegates execution to the processing of the component output description.
	 */
	public void execute() {
		try {
			getState().setMetadata(getOutputDescription());
		} catch (ComponentRuntimeException e) {
			log.error(Errors.describe(e));
			getState().fail(Errors.describe(e));
		}
	}

}

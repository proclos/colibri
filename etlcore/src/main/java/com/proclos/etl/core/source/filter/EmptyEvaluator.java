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

package com.proclos.etl.core.source.filter;

import com.proclos.etl.core.component.ConfigurationException;

/**
 * Evaluates if a number lies within a specific numeric range
 * 
 * @author Christian Schwarzinger
 *
 */
public class EmptyEvaluator implements IEvaluator {

	public EmptyEvaluator(Object object) throws ConfigurationException {
		if (object != null)
			throw new ConfigurationException("No value allowed for isEmpty Operator.");
	}

	public boolean evaluate(Object value) {

		if (value == null || value.toString().trim().isEmpty())
			return true;

		return false;
	}

	@Override
	public boolean isIgnoreCase() {
		return true;
	}

}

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

package com.proclos.etl.components.config.job;

import java.util.ArrayList;
import java.util.List;
import org.jdom2.Element;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.IExecutable;

public class ParallelJobConfigurator extends DefaultJobConfigurator {

	private List<String> parallelLocator = new ArrayList<String>();

	protected void addLocator(Locator loc, Element executableRef) {
		super.addLocator(loc, executableRef);
		if (executableRef.getAttributeValue("parallel") != null && executableRef.getAttributeValue("parallel").equalsIgnoreCase("true"))
			parallelLocator.add(loc.toString());
	}

	public List<String> getParallelLocators() {
		return parallelLocator;
	}

	public boolean isParallel(IExecutable e) {
		return getParallelLocators().contains(e.getLocator().toString());
	}

}

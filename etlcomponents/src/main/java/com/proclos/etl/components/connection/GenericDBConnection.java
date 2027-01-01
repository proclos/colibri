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

package com.proclos.etl.components.connection;

import java.util.Arrays;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;

public class GenericDBConnection extends RelationalConnection {

	private static final Logger log = LogManager.getLogger(GenericDBConnection.class);

	public String getServerName() {
		ComponentDescriptor cp = getEquivalentComponentDescriptor();
		if (cp != null) {
			return cp.getName();
		}
		return super.getServerName();

	}

	public String getPersistorClassName() {
		ComponentDescriptor cp = getEquivalentComponentDescriptor();
		if (cp != null) {
			return cp.getPersistorClassName();
		}
		return null;
	}

	/** The known type with this driver, else the one whose URLs start like this one: drivers have changed their class names. */
	private ComponentDescriptor getEquivalentComponentDescriptor() {
		String driver = getDriver();
		ComponentDescriptor byUrl = null;
		for (ComponentDescriptor cd : ComponentFactory.getInstance().getComponentDescriptors("connections")) {
			try {
				for (String d : cd.getAllDrivers()) {
					if (d != null && d.equals(driver)) {
						return cd;
					}
				}
			} catch (Exception e) {
				log.debug("No equivalent component descriptor: " + Errors.describe(e));
			}
			if (byUrl == null && cd.getPersistorClassName() != null && isUrlOf(cd)) {
				byUrl = cd;
			}
		}
		return byUrl;
	}

	private boolean isUrlOf(ComponentDescriptor cd) {
		String url = getURL();
		return url != null && Arrays.stream(cd.getAllProtocols()).anyMatch(p -> p != null && url.startsWith("jdbc:" + p.trim().split(":")[0] + ":"));
	}

}

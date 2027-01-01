/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.components.config.extract;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.*;

public class NumberExtractConfigurator extends TableSourceConfigurator {

	private int start = -1;
	private int end = -1;
	private int step = 1;
	private String alias = "Numbers";

	public int getStart() {
		return start;
	}

	public int getEnd() {
		return end;
	}

	public int getStep() {
		return step;
	}

	public String getAlias() {
		return alias;
	}

	public void configure() throws ConfigurationException {
		super.configure();
		start = Integer.parseInt(getXML().getChild("start").getValue());
		end = Integer.parseInt(getXML().getChild("end").getValue());
		if (getXML().getChild("step") != null)
			step = Integer.parseInt(getXML().getChild("step").getValue());
		if (getXML().getChild("alias") != null)
			alias = getXML().getChild("alias").getValue();
		if (step == 0)
			throw new ConfigurationException("Step 0 is not allowed.");
	}
}

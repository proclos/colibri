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

package com.proclos.etl.components.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.config.source.TreeSourceConfigurator;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.ViewSource;

public class TreeJoinConfigurator extends TreeSourceConfigurator {

	public class Hook {
		public String node;
		public double weight;
		public IView source;
	}

	public ArrayList<Hook> getHooks() throws ConfigurationException {
		ArrayList<Hook> hooks = new ArrayList<Hook>();
		List<Element> sources = getChildren(getXML(), "source");
		for (int j = 0; j < sources.size(); j++) {
			Element source = sources.get(j);
			try {
				ISource viewSource = SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), this, getContext(), source);
				String root = source.getAttributeValue("root", "");
				Hook hook = new Hook();
				hook.node = root;
				hook.source = (IView) viewSource;
				hook.weight = Double.parseDouble(source.getAttributeValue("weight", "1"));
				hooks.add(hook);
			} catch (CreationException ex) {
				throw new ConfigurationException(Errors.describe(ex), ex);
			}
		}
		return hooks;
	}

}

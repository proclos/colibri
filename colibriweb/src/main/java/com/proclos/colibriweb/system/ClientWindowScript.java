/*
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

package com.proclos.colibriweb.system;

import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIOutput;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.AbortProcessingException;
import jakarta.faces.event.SystemEvent;
import jakarta.faces.event.SystemEventListener;

/**
 * Adds {@code js/clientwindow.js} to every page that loads PrimeFaces' core.js: it keeps PrimeFaces' client window check from rendering a
 * page twice (see the script). It has to run after core.js and before PrimeFaces' client window init, which the HeadRenderer writes after
 * all head resources; added before rendering, it is the last of them. Here and not in a template: the portal theme's page shell has a
 * head of its own. Registered in faces-config.xml for PreRenderViewEvent.
 */
public class ClientWindowScript implements SystemEventListener {

	private static final String HEAD = "head";
	private static final String LIBRARY = "js";
	private static final String NAME = "clientwindow.js";

	@Override
	public boolean isListenerForSource(Object source) {
		return source instanceof UIViewRoot;
	}

	@Override
	public void processEvent(SystemEvent event) throws AbortProcessingException {
		FacesContext context = event.getFacesContext();
		if (context.getPartialViewContext().isAjaxRequest()) {
			return;
		}
		UIViewRoot root = (UIViewRoot) event.getSource();
		boolean core = false;
		for (UIComponent resource : root.getComponentResources(context, HEAD)) {
			Object library = resource.getAttributes().get("library");
			Object name = resource.getAttributes().get("name");
			if (LIBRARY.equals(library) && NAME.equals(name)) {
				return;
			}
			core |= "primefaces".equals(library) && "core.js".equals(name);
		}
		if (!core) {
			return;
		}
		UIOutput script = new UIOutput();
		script.setRendererType("jakarta.faces.resource.Script");
		script.getAttributes().put("library", LIBRARY);
		script.getAttributes().put("name", NAME);
		root.addComponentResource(context, script, HEAD);
	}
}

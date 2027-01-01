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

import java.io.IOException;

import io.quarkus.logging.Log;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.lifecycle.ClientWindow;
import jakarta.faces.render.ResponseStateManager;

public class Redirect {
	
	public static void redirect(String viewId)
	{
		FacesContext context = FacesContext.getCurrentInstance();
        ExternalContext externalContext = context.getExternalContext();

        // Perform the redirect to logout
        try {
			externalContext.redirect(withClientWindow(externalContext, viewId));
		} catch (IOException e) {
			Log.error("Unable to redirect to: "+viewId,e);
		}
	}

	/**
	 * Keeps the current client window id (jfwid) on redirects to pages of this application. Without it the target is rendered under a newly
	 * generated window id, and the client then reloads it under its own one - every redirect (e.g. a scope switch) rendered the page twice.
	 */
	private static String withClientWindow(ExternalContext externalContext, String url) {
		ClientWindow window = externalContext.getClientWindow();
		if (url == null || !url.startsWith("/") || window == null || window.getId() == null
				|| url.contains(ResponseStateManager.CLIENT_WINDOW_URL_PARAM + "=")) {
			return url;
		}
		return url + (url.contains("?") ? "&" : "?") + ResponseStateManager.CLIENT_WINDOW_URL_PARAM + "=" + window.getId();
	}

}

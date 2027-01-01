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

import java.io.Serializable;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.logging.Log;
import jakarta.enterprise.context.RequestScoped;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Named;

@Named("logoutHandler")
@RequestScoped
public class LogoutHandler implements Serializable {

	/**
	 * 
	 */
	private static final long serialVersionUID = -4806413780999800425L;

	@ConfigProperty(name = "quarkus.oidc.logout.path")
	private String logoutPath;

	public String getLogoutPath() {
		return logoutPath;
	}

	public void logout() {
		// Delegate RP-initiated logout to Quarkus' configured logout endpoint.
		try {
			FacesContext context = FacesContext.getCurrentInstance();
			ExternalContext externalContext = context.getExternalContext();

			// Perform the redirect to logout
			externalContext.redirect(logoutPath);
			context.responseComplete();
		} catch (Exception e) {
			Log.error("Unable to logout:", e);
		}

	}

}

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

package com.proclos.colibriweb.security.token;

import java.io.Serializable;
import java.util.List;

import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.UserSession;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * The "Access tokens" section of the account panel (userinfo.xhtml), shown to KJUB users only: the user's keys,
 * making one (the key is shown once, until the panel is opened again) and revoking one; and the LibreOffice connector
 * for download, which the build puts on the classpath ({@value #LIBREOFFICE_CONNECTOR}).
 */
@Named("accessTokenPanel")
@ViewScoped
public class AccessTokenPanel implements Serializable {

	private static final long serialVersionUID = 1L;

	/** The LibreOffice extension (colibriweb's pom.xml, build-libreoffice-connector). */
	static final String LIBREOFFICE_CONNECTOR = "colibri/clients/fluxolap.oxt";

	@Inject
	AccessTokenService service;

	@Inject
	UserSession userSession;

	private String name;
	private int expiryDays = AccessTokenService.DEFAULT_EXPIRY_DAYS;
	private String createdKey;
	private String createdName;
	private List<AccessToken> tokens;

	public boolean isAvailable() {
		ColibriUser user = userSession.getCurrentUser();
		return user != null && service.mayHoldTokens(user);
	}

	/** On opening the panel: forget a key shown before, read the list again. */
	public void reset() {
		createdKey = null;
		createdName = null;
		name = null;
		tokens = null;
	}

	public List<AccessToken> getTokens() {
		if (tokens == null) {
			tokens = isAvailable() ? service.list(userSession.getCurrentUser()) : List.of();
		}
		return tokens;
	}

	public void create() {
		try {
			AccessTokenService.Created created = service.create(userSession.getCurrentUser(), name, expiryDays, List.of(AccessToken.SCOPE_OLAP_READ));
			createdKey = created.key();
			createdName = created.token().getName();
			name = null;
			tokens = null;
		} catch (IllegalArgumentException e) {
			FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, e.getMessage(), e.getMessage()));
		}
	}

	public void revoke(AccessToken token) {
		service.revoke(token.getId(), userSession.getCurrentUser(), false);
		if (createdKey != null && token.getName().equals(createdName)) {
			createdKey = null;
		}
		tokens = null;
	}

	/** Whether the build packed the LibreOffice connector (not with -Dconnector.skip=true). */
	public boolean isLibreOfficeConnectorAvailable() {
		return Thread.currentThread().getContextClassLoader().getResource(LIBREOFFICE_CONNECTOR) != null;
	}

	/** The LibreOffice connector for p:fileDownload; only for users who may hold keys. */
	public StreamedContent getLibreOfficeConnector() {
		if (!isAvailable() || !isLibreOfficeConnectorAvailable()) {
			return null;
		}
		return DefaultStreamedContent.builder().name("fluxolap.oxt").contentType("application/vnd.openofficeorg.extension")
				.stream(() -> Thread.currentThread().getContextClassLoader().getResourceAsStream(LIBREOFFICE_CONNECTOR)).build();
	}

	/** What the list shows for a key: revoked, expired, or until when it is valid. */
	public String state(AccessToken token) {
		if (token.isRevoked()) {
			return "revoked";
		}
		if (token.isExpired()) {
			return "expired";
		}
		return "valid";
	}

	public List<Integer> getExpiryOptions() {
		return AccessTokenService.EXPIRY_DAYS;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public int getExpiryDays() {
		return expiryDays;
	}

	public void setExpiryDays(int expiryDays) {
		this.expiryDays = expiryDays;
	}

	public String getCreatedKey() {
		return createdKey;
	}

	public String getCreatedName() {
		return createdName;
	}
}

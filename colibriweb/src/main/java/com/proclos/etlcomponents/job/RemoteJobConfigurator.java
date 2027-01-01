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

package com.proclos.etlcomponents.job;

import org.jdom2.Element;

import com.proclos.etl.components.config.job.ExternalJobConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.util.XMLUtil;

public class RemoteJobConfigurator extends ExternalJobConfigurator {

	protected void isRunnable() throws ConfigurationException {
		// nothing to do
	}

	protected void setLocators() throws ConfigurationException {
		this.addLocator(Locator.parse(getXML().getChildTextNormalize("locator")), null);
	}

	public String getHost() {
		return getXML().getChildTextNormalize("host");
	}

	public String getPort() {
		return getXML().getChildTextNormalize("port");
	}

	public String getUser() {
		return getXML().getChildTextNormalize("user");
	}

	public String getPassword() throws ConfigurationException {
		Element passwordElement = getXML().getChild("password");
		String password = "";
		if (passwordElement != null) {
			try {
				password = XMLUtil.parseEncryptedElement(passwordElement);
			} catch (Exception e) {
				throw new ConfigurationException("Decryption of password for connection " + getName() + " failed.", e);
			}
		}
		return password;
	}

	public String getClientId() {
		return getXML().getChildTextNormalize("clientId");
	}

	public String getOidcRealm() {
		return getXML().getChildTextNormalize("oidcRealm");
	}

	public String getClientSecret() throws ConfigurationException {
		Element clientSecretElement = getXML().getChild("clientSecret");
		String clientSecret = "";
		if (clientSecretElement != null) {
			try {
				clientSecret = XMLUtil.parseEncryptedElement(clientSecretElement);
			} catch (Exception e) {
				throw new ConfigurationException("Decryption of clientSecret for connection " + getName() + " failed.", e);
			}
		}
		return clientSecret;
	}

	public RemoteConfig getRemoteConfig() {
		RemoteConfig config = new RemoteConfig();
		config.setHost(getHost());
		config.setPort(getPort());
		config.setUsername(getUser());
		config.setClientId(getClientId());
		config.setOidcServer(getOidcRealm());
		try {
			config.setSslMode(SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.verify.toString())));
			config.setPassword(getPassword());
			config.setClientSecret(getClientSecret());
		} catch (ConfigurationException e) {
			throw new RuntimeException(e);
		}
		return config;
	}

}

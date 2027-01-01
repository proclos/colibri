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

import com.proclos.etl.core.util.Errors;

import java.util.Properties;

import javax.naming.Context;
import javax.naming.NamingException;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.ILDAPConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.source.processor.IProcessor;

public class LDAPConnection extends Connection implements ILDAPConnection {

	DirContext initialCtx = null;
	private static final Logger log = LogManager.getLogger(LDAPConnection.class);

	private String getConnectionString() {
		StringBuffer p = new StringBuffer();
		p.append(getDBType() + "://");
		String host = getHost();
		if (host == null)
			host = "localhost";
		p.append(host);
		String port = getPort();
		if (port == null)
			port = "389";
		p.append(":" + port + "/");
		return p.toString();
	}

	/**
	 * Internal connection creation
	 * 
	 * @param prop
	 * @return
	 */
	private DirContext connect2LDAP() throws ComponentRuntimeException {
		log.debug("Opening connection " + getName());
		Properties environment = new Properties();
		environment.setProperty(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
		environment.setProperty(Context.PROVIDER_URL, getConnectionString());
		if (getUser() == null || getUser().isEmpty()) {
			environment.setProperty(Context.SECURITY_AUTHENTICATION, "none");
		} else {
			environment.setProperty(Context.SECURITY_AUTHENTICATION, "simple");
			environment.setProperty(Context.SECURITY_PRINCIPAL, getUser());
			environment.setProperty(Context.SECURITY_CREDENTIALS, getPassword() == null ? "" : getPassword());
		}
		try {
			DirContext context = new InitialDirContext(environment);
			log.debug("Connection " + getName() + " is open.");
			return context;
		} catch (NamingException e) {
			throw new ComponentRuntimeException("Failed to open LDAP connection: " + getName() + ". Please check your connection specification. " + Errors.describe(e), e);
		}
	}

	public DirContext open() throws ComponentRuntimeException {
		if (initialCtx == null)
			initialCtx = connect2LDAP();
		return initialCtx;
	}

	public void close() {
		log.debug("Closing connection " + getName());
		try {
			if (!isKept() && (initialCtx != null)) {
				initialCtx.close();
				initialCtx = null;
			}
		} catch (Exception e) {
			// closing is best effort
		}
		;
	}

	public String getServerName() {
		return "ldap";
	}

	public MetadataCriteria[] getMetadataCriterias() {
		return null;
	}

	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

}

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

package com.proclos.etl.components.config.extract;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import javax.naming.directory.SearchControls;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;

public class LDAPExtractConfigurator extends TableSourceConfigurator {

	private static final Logger log = LogManager.getLogger(LDAPExtractConfigurator.class);

	public static enum ScopeType {
		BASE, ONE, SUBTREE
	}

	public String[] getClasses() throws ConfigurationException {
		String classes = getXML().getChildTextTrim("classes");
		if (classes == null || classes.isEmpty())
			return new String[0];
		else
			return classes.split("\\s+");
	}

	/** The attributes wanted as columns, in their order; empty for all. */
	public String[] getAttributes() throws ConfigurationException {
		String attributes = getXML().getChildTextTrim("attributes");
		return attributes == null || attributes.isEmpty() ? new String[0] : attributes.split("[\\s,;]+");
	}

	public int getScope() throws ConfigurationException {
		ScopeType scopeType = ScopeType.SUBTREE;
		String sScope = getXML().getChildTextTrim("scope");
		if (sScope != null) {
			try {
				scopeType = ScopeType.valueOf(sScope.toUpperCase());
			} catch (Exception e) {
				log.warn("Unknown LDAP scope " + sScope + ", the default is used: " + Errors.describe(e), e);
			}
			;
		}
		switch (scopeType) {
		case BASE:
			return SearchControls.OBJECT_SCOPE;
		case ONE:
			return SearchControls.ONELEVEL_SCOPE;
		case SUBTREE:
			return SearchControls.SUBTREE_SCOPE;
		}
		throw new ConfigurationException("Invalid scope type.");
	}

	public String getBase() throws ConfigurationException {
		String base = getXML().getChildTextTrim("base");
		if (base == null) {
			base = "";
		}
		return base;
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}
}

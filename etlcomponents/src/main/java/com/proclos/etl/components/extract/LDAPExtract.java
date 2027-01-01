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

package com.proclos.etl.components.extract;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.extract.LDAPExtractConfigurator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.ILDAPConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.Errors;

public class LDAPExtract extends TableSource implements IExtract {

	private static final Logger log = LogManager.getLogger(LDAPExtract.class);

	private static final String DN = "dn";

	private class LDAPProcessor extends Processor {

		private final int size;
		private Row row;
		private Iterator<Map<String, Object>> data;

		LDAPProcessor(int size) {
			this.size = size;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			if (!data.hasNext()) {
				return false;
			}
			Map<String, Object> entry = data.next();
			for (IColumn column : row.getColumns()) {
				column.setValue(entry.get(column.getName()));
			}
			return true;
		}

		@Override
		protected Row getRow() {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			List<Map<String, Object>> entries = getResultInternal(size);
			row = getColumns(entries);
			data = entries.iterator();
		}

		@Override
		protected void cleanUp() {
			// nothing to close
		}
	}

	public LDAPExtract() {
		super();
		setConfigurator(new LDAPExtractConfigurator());
	}

	public LDAPExtractConfigurator getConfigurator() {
		return (LDAPExtractConfigurator) super.getConfigurator();
	}

	public ILDAPConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof ILDAPConnection))
			return (ILDAPConnection) connection;
		throw new ComponentRuntimeException("LDAP connection is needed for extract: " + getName() + ".");
	}

	/**
	 * KNOWN LIMITATION (stop/interrupt contract): this reads the entire LDAP search result into memory in one loop
	 * before any row is returned to the {@code Processor} pipeline, with no {@code isExecutable()} check, and JNDI
	 * network I/O is not interruptible by {@code Thread.interrupt()}. A stop/forceStop request against the owning
	 * execution has no effect while this is running - it can only be stopped by the query itself finishing (or the
	 * LDAP server timing out). Fixing this would require paging the search (e.g. via paged results controls) and
	 * checking {@code isExecutable()} between pages.
	 */
	private List<Map<String, Object>> getResultInternal(int size) throws ComponentRuntimeException {
		List<Map<String, Object>> data = new ArrayList<>();
		try {
			StringBuilder query = new StringBuilder(getConfigurator().getQuery());
			for (String oc : getConfigurator().getClasses()) {
				query.append("(objectClass=").append(oc).append(")");
			}
			if (getConfigurator().getClasses().length != 0) {
				query.insert(0, "(&").append(")");
			}
			log.info("LDAP Search filter: " + query);
			SearchControls sc = new SearchControls();
			sc.setSearchScope(getConfigurator().getScope());
			if (getConfigurator().getAttributes().length > 0) {
				sc.setReturningAttributes(getConfigurator().getAttributes());
			}
			NamingEnumeration<SearchResult> found = getConnection().open().search(getConfigurator().getBase(), query.toString(), sc);
			try {
				while ((size == 0 || data.size() < size) && found.hasMore()) {
					SearchResult entry = found.next();
					Map<String, Object> row = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); // as LDAP compares the names of attributes
					NamingEnumeration<? extends Attribute> attributes = entry.getAttributes().getAll();
					while (attributes.hasMore()) {
						Attribute attribute = attributes.next();
						if (attribute.size() > 0) {
							Object value = attribute.get();
							row.put(attribute.getID(), value instanceof byte[] bytes ? Base64.getEncoder().encodeToString(bytes) : value);
						}
					}
					row.put(DN, entry.getNameInNamespace());
					data.add(row);
				}
			} finally {
				found.close();
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to query ldap: " + Errors.describe(e), e);
		}
		return data;
	}

	/** The columns: the attributes asked for, else those the schema has for the classes, else those of the entries found; dn is always there. */
	private Row getColumns(List<Map<String, Object>> data) throws ComponentRuntimeException {
		Set<String> names = new LinkedHashSet<>();
		try {
			names.addAll(Arrays.asList(getConfigurator().getAttributes()));
			if (names.isEmpty()) {
				Set<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
				if (getConfigurator().getClasses().length > 0) {
					DirContext schema = getConnection().open().getSchema("");
					for (String name : getConfigurator().getClasses()) {
						addClassAttributes(schema, name, all, new HashSet<>());
					}
				} else {
					data.forEach(row -> all.addAll(row.keySet()));
				}
				all.remove(DN);
				names.addAll(all);
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("The columns of the LDAP result can't be read: " + Errors.describe(e), e);
		}
		if (names.stream().noneMatch(DN::equalsIgnoreCase)) {
			names.add(DN);
		}
		Row row = new Row();
		names.forEach(name -> row.addColumn(new Column(name)));
		return row;
	}

	/** The attributes of an object class and of the classes it is derived from. */
	private static void addClassAttributes(DirContext schema, String name, Set<String> names, Set<String> done) throws NamingException {
		if (!done.add(name.toLowerCase(Locale.ROOT))) {
			return;
		}
		Attributes definition = ((DirContext) schema.lookup("ClassDefinition/" + name)).getAttributes("");
		for (String kind : new String[] { "MUST", "MAY" }) {
			for (String attribute : values(definition.get(kind))) {
				names.add(attribute);
			}
		}
		for (String parent : values(definition.get("SUP"))) {
			addClassAttributes(schema, parent, names, done);
		}
	}

	private static List<String> values(Attribute attribute) throws NamingException {
		List<String> result = new ArrayList<>();
		if (attribute != null) {
			NamingEnumeration<?> values = attribute.getAll();
			while (values.hasMore()) {
				result.add((String) values.next());
			}
		}
		return result;
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new LDAPProcessor(size), Facets.OUTPUT);
		return processor;
	}

	public void init() throws InitializationException {
		super.init();

	}

}

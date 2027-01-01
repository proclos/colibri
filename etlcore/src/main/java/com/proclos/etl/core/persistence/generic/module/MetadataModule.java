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

package com.proclos.etl.core.persistence.generic.module;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import com.proclos.etl.core.util.Errors;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Hashtable;
import java.util.Map;

import org.apache.logging.log4j.LogManager;

import com.proclos.etl.core.component.ComponentRuntimeException;

public class MetadataModule extends PersistenceModule {

	private Hashtable<String, String> dataTypeLookup = new Hashtable<String, String>();
	private Hashtable<String, Integer> sqlConstantLookup = new Hashtable<String, Integer>();
	private Hashtable<String, String> dbTypeLookup = new Hashtable<String, String>();
	private final Set<String> reported = ConcurrentHashMap.newKeySet();
	private String databaseName;
	private String quote;

	private final org.apache.logging.log4j.Logger log = LogManager.getLogger(MetadataModule.class);

	public MetadataModule(DatabaseMetaData meta, Map<String, String> lookup) throws ComponentRuntimeException {
		dataTypeLookup.putAll(lookup);
		// initialize the db type lookup (java type to db type)
		for (String javaType : lookup.keySet()) {
			// get DB Type without precision quatifiers
			String dbmsName = lookup.get(javaType);
			int pos = dbmsName.indexOf("(");
			if (pos > 0)
				dbmsName = dbmsName.substring(0, pos);
			dbTypeLookup.put(javaType, dbmsName.toLowerCase().trim());
		}
		try {
			databaseName = meta.getDatabaseProductName();
			quote = meta.getIdentifierQuoteString();
			// initialize the sql type lookup (db type to sql type code) table used for fillStatement
			ResultSet rs = meta.getTypeInfo();
			while (rs.next()) {
				int codeNumber = rs.getInt("DATA_TYPE");
				String dbmsName = rs.getString("TYPE_NAME");
				sqlConstantLookup.put(dbmsName.toLowerCase().trim(), codeNumber);
			}
		} catch (SQLException e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	/** Once per type, not for every value of a load. */
	private void reportUnmapped(String javaName) {
		if (reported.add(javaName)) {
			log.warn("Java type " + javaName + " not mapped by adaptor for backend " + databaseName);
		}
	}

	public String getDataType(String javaName, int scale) {
		String result = dataTypeLookup.get(javaName);
		if (result != null)
			result = result.replaceAll("\\?", "" + scale);
		if (result == null) {
			reportUnmapped(javaName);
			result = dataTypeLookup.get("default");
			if (result == null)
				log.error("Adaptor for backend " + databaseName + " does not provide a default type mapping.");
		}
		return result;
	}

	public Integer getSQLConstant(String javaName) {
		String defaultType = dbTypeLookup.get("default");
		String type = dbTypeLookup.get(javaName);
		if (type == null) {
			reportUnmapped(javaName);
			type = defaultType;
			if (type == null) {
				log.error("Adaptor for backend " + databaseName + " does not provide a default type mapping.");
				return null;
			}
		}
		Integer defaultSQLType = sqlConstantLookup.get(defaultType); // default fallback type, if lookup fails
		Integer sqlType = sqlConstantLookup.get(type);
		if (sqlType == null) {// fallback if there is no mapping
			reportUnmapped(javaName);
			sqlType = defaultSQLType;
			if (sqlType == null) {
				log.error("Adaptor for backend " + databaseName + " does not provide a default type mapping.");
			}
		}
		return sqlType;
	}

	public String getQuote() {
		return quote;
	}

}

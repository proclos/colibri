/*
 * Copyright (C) 2008-2016 Jedox AG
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

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.extract.RelationalTableConfigurator;
import com.proclos.etl.components.config.extract.RelationalTableConfigurator.OutputColumn;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.components.config.extract.TableFilterConfig;

public class RelationalTable extends SQLExtract {

	RelationalTableConfigurator conf;

	private static final Logger log = LogManager.getLogger(RelationalTable.class);

	public RelationalTable() {
		setConfigurator(new RelationalTableConfigurator());
		conf = getConfigurator();
	}

	public RelationalTableConfigurator getConfigurator() {
		return (RelationalTableConfigurator) super.getConfigurator();
	}

	protected String getQuerySource() throws ComponentRuntimeException {
		String whereClause;
		String havingClause;
		String sortClause;
		TableFilterConfig tfc = new TableFilterConfig(false, getQuote(), "<>", false);
		try {
			whereClause = tfc.getWhereClause(getConfigurator().getXML());
			sortClause = tfc.getSorterClause(getConfigurator().getXML());
			havingClause = tfc.getHavingClause(getConfigurator().getXML());

		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException("Filter or sorting of " + getName() + " not valid: " + Errors.describe(e), e);
		}

		StringBuffer sb = new StringBuffer();
		sb.append("SELECT ");
		if (conf.isDisctinct())
			sb.append("DISTINCT ");
		if ((conf.getCoordinates().size() + conf.getMeasures().size()) >= 1) {
			for (OutputColumn io : conf.getCoordinates()) {
				sb.append(escape(io.name) + ", ");
			}

			for (OutputColumn io : conf.getMeasures()) {
				if (io.aggregate.endsWith("_DISTINCT")) {
					String aggregate = io.aggregate;
					aggregate = aggregate.substring(0, aggregate.indexOf("_DISTINCT"));
					sb.append(aggregate + "( DISTINCT " + escape(io.name) + "), ");
				} else
					sb.append(io.aggregate + "(" + escape(io.name) + "), ");
			}
			sb.deleteCharAt(sb.length() - 2);
		} else {
			sb.append("*");
		}

		sb.append(" FROM ");
		if (conf.getSchemaName() != null)
			sb.append(escape(conf.getSchemaName()) + ".");
		sb.append(escape(conf.getTableName()));

		sb.append(whereClause);

		if (!conf.getMeasures().isEmpty() && !conf.getCoordinates().isEmpty()) {
			sb.append(" GROUP BY ");
			for (OutputColumn io : conf.getCoordinates()) {
				sb.append(escape(io.name) + ", ");
			}
			sb = sb.deleteCharAt(sb.length() - 2);
		}

		sb.append(havingClause);
		sb.append(sortClause);

		if (conf.getQuerySuffix() != null)
			sb.append(" " + conf.getQuerySuffix());

		log.info("SQL-Query: " + sb.toString());
		return sb.toString();
	}

	protected String getQuote() throws ComponentRuntimeException {
		if (conf.getFixQuote() != null)
			return conf.getFixQuote();
		else
			return getConnection().getIdentifierQuote();
	}

	protected String escape(String name) throws ComponentRuntimeException {
		if (name.equals("*"))
			return name;
		return NamingUtil.escape(name, getQuote());
	}

	public void init() throws InitializationException {
		super.init();
		try {
			// Validate the Table Query in Initialisation phase using IdentifierQuote "
			TableFilterConfig tfc = new TableFilterConfig(false, "\"", "<>", false);
			tfc.getWhereClause(getConfigurator().getXML());
			tfc.getSorterClause(getConfigurator().getXML());
			tfc.getHavingClause(getConfigurator().getXML());

		} catch (ConfigurationException e) {
			invalidate();
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}

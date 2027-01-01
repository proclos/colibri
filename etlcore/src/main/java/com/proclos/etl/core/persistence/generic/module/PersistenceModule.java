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

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Hashtable;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

public abstract class PersistenceModule {

	private static final Tracer TRACER = GlobalOpenTelemetry.getTracer("etl.persistence");
	private static final Logger log = LogManager.getLogger(PersistenceModule.class);
	private Hashtable<String, PreparedStatement> lookup = new Hashtable<String, PreparedStatement>();
	private Hashtable<PreparedStatement, Integer> batchMap = new Hashtable<PreparedStatement, Integer>();
	private int bulkSize = 100;
	private int logbulkSize = 50000; // Minimal number of records without log messages
	private boolean isLogging = false;

	protected void addStatement(String persistentName, PreparedStatement statement) {
		lookup.put(persistentName, statement);
		batchMap.put(statement, 0);
	}

	public PreparedStatement getStatement(String persistentName) {
		return lookup.get(persistentName);
	}

	public PreparedStatement removeStatement(String persistentName) {
		PreparedStatement statement = lookup.remove(persistentName);
		if (statement != null)
			batchMap.remove(statement);
		return statement;
	}

	public void closeStatement(String persistentName) throws SQLException {
		PreparedStatement statement = getStatement(persistentName);
		if (statement != null) {
			try {
				flush(statement);
			} finally {
				removeStatement(persistentName);
				statement.close();
			}
		}
	}

	private static void commit(PreparedStatement statement) throws SQLException {
		if (!statement.getConnection().getAutoCommit()) { // with auto commit there is nothing to commit, and drivers refuse it
			statement.getConnection().commit();
		}
	}

	public int addBatch(PreparedStatement statement) throws SQLException {

		Integer recordCount = batchMap.get(statement);
		batchMap.put(statement, ++recordCount);

		if (bulkSize >= 2) {

			statement.addBatch();
			if ((recordCount % bulkSize) == 0) {
				Span span = TRACER.spanBuilder("db.write").setSpanKind(SpanKind.CLIENT).setAttribute("db.operation", "batch_insert")
						.setAttribute("db.batch.size", bulkSize).startSpan();
				try (Scope scope = span.makeCurrent()) {
					statement.executeBatch();
					commit(statement);
				} catch (SQLException e) {
					span.recordException(e);
					throw e;
				} finally {
					span.end();
				}
				if (isLogging && (bulkSize >= logbulkSize || recordCount % logbulkSize < bulkSize))
					// For a small bulksize set the minimal blocksize for logs to logbulksize
					log.info("Records loaded to table: " + recordCount);
			}
			return recordCount;
		} else {
			Span span = TRACER.spanBuilder("db.write").setSpanKind(SpanKind.CLIENT).setAttribute("db.operation", "insert").startSpan();
			try (Scope scope = span.makeCurrent()) {
				statement.executeUpdate();
				commit(statement);
			} catch (SQLException e) {
				span.recordException(e);
				throw e;
			} finally {
				span.end();
			}
			return recordCount;
		}
	}

	public void flush(PreparedStatement statement) throws SQLException {
		Integer batchSize = batchMap.get(statement);
		if (batchSize != null && batchSize > 0) {
			Span span = TRACER.spanBuilder("db.write").setSpanKind(SpanKind.CLIENT).setAttribute("db.operation", "flush")
					.setAttribute("db.batch.size", batchSize).startSpan();
			try (Scope scope = span.makeCurrent()) {
				if (bulkSize >= 2)
					statement.executeBatch();
				if (!statement.getConnection().getAutoCommit())
					statement.getConnection().commit();
			} catch (SQLException e) {
				span.recordException(e);
				throw e;
			} finally {
				span.end();
			}
			if (isLogging) {
				log.info("Records loaded to table: " + batchSize);
			}
		}
	}

	public void setBulkSize(int bulkSize) {
		this.bulkSize = bulkSize;
	}

	public void setLogging(boolean isLogging) {
		this.isLogging = isLogging;
	}

}

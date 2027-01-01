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

package com.proclos.etlcomponents.connection;

import java.sql.SQLException;
import java.util.Properties;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.connection.ConnectionConfigurator;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.source.processor.IProcessor;

public abstract class DelegateConnection extends Component implements IRelationalConnection {

	protected IRelationalConnection delegate;

	public DelegateConnection() {
		setConfigurator(new ConnectionConfigurator());
	}

	public ConnectionConfigurator getConfigurator() {
		return (ConnectionConfigurator) super.getConfigurator();
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		return delegate.getMetadata(properties);
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return delegate.getMetadataCriterias();
	}

	@Override
	public java.sql.Connection open() throws ComponentRuntimeException {
		return delegate.open();
	}

	@Override
	public IProcessor getProcessor(String query, Boolean onlyHeader, int size) throws ComponentRuntimeException {
		return delegate.getProcessor(query, onlyHeader, size);
	}

	@Override
	public IProcessor getProcessor(String query, IAliasMap aliasMap, Boolean onlyHeader, Boolean ignoreInternalKey, int size) throws ComponentRuntimeException {
		return delegate.getProcessor(query, aliasMap, onlyHeader, ignoreInternalKey, size);
	}

	@Override
	public IProcessor getCatalogs() throws ComponentRuntimeException {
		return delegate.getCatalogs();
	}

	@Override
	public IProcessor getSchemas() throws ComponentRuntimeException {
		return delegate.getSchemas();
	}

	@Override
	public IProcessor getTables(String catalogPattern, String schemaPattern, String tablePattern, String types) throws ComponentRuntimeException {
		return delegate.getTables(catalogPattern, schemaPattern, tablePattern, types);
	}

	@Override
	public IProcessor getColumns(String catalogPattern, String schemaPattern, String tablePattern, String columnPattern) throws ComponentRuntimeException {
		return delegate.getColumns(catalogPattern, schemaPattern, tablePattern, columnPattern);
	}

	@Override
	public IProcessor getProcedureParameters(String catalogPattern, String schemaPattern, String procedurePattern, String columnPattern)
			throws ComponentRuntimeException {
		return delegate.getProcedureParameters(catalogPattern, schemaPattern, procedurePattern, columnPattern);
	}

	@Override
	public IProcessor getProcedures(String catalogPattern, String schemaPattern, String procedurePattern) throws ComponentRuntimeException {
		return delegate.getProcedures(catalogPattern, schemaPattern, procedurePattern);
	}

	@Override
	public String getConnectionUrl() throws ComponentRuntimeException {
		return delegate.getConnectionUrl();
	}

	@Override
	public String getIdentifierQuote() throws ComponentRuntimeException {
		return delegate.getIdentifierQuote();
	}

	@Override
	public boolean isSingleton() {
		return delegate.isSingleton();
	}

	@Override
	public boolean isSchemaSupported() {
		return delegate.isSchemaSupported();
	}

	@Override
	public boolean autoCreateSchemata() {
		return delegate.autoCreateSchemata();
	}

	@Override
	public void commit() throws ComponentRuntimeException {
		delegate.commit();
	}

	@Override
	public void setReadOnlySession(boolean readOnlySession) {
		delegate.setReadOnlySession(readOnlySession);
	}

	@Override
	public boolean allowInRelationalSP() {
		return delegate.allowInRelationalSP();
	}

	@Override
	public int getMaxInStatement() {
		return delegate.getMaxInStatement();
	}

	@Override
	public boolean checkDrop(boolean doDrop) {
		return delegate.checkDrop(doDrop);
	}

	@Override
	public String getPersistorClassName() {
		return delegate.getPersistorClassName();
	}

	@Override
	public String getDefaultSchema() {
		return delegate.getDefaultSchema();
	}

	@Override
	public java.sql.Connection getConnectionFromDriver(String connectionString, String user, String password) throws SQLException {
		return delegate.getConnectionFromDriver(connectionString, user, password);
	}

	@Override
	public void close() {
		delegate.close();
	}

	@Override
	public void setDriver(String driver) {
	}

	@Override
	public void setProtocol(String jdbc) {
	}

	@Override
	public String getEncoding() {
		return delegate.getEncoding();
	}

	@Override
	public String getDatabase() {
		return delegate.getDatabase();
	}

	@Override
	public String getServerName() {
		return delegate.getServerName();
	}

	@Override
	public MetadataCriteria getMetadataCriteria(String name) {
		return delegate.getMetadataCriteria(name);
	}

	@Override
	public void keep(boolean keepOpen) {
		delegate.keep(keepOpen);
	}

	@Override
	public String getDriver() {
		return delegate.getDriver();
	}

	@Override
	public String getUser() {
		return delegate.getUser();
	}

	@Override
	public String getPassword() {
		return delegate.getPassword();
	}

	@Override
	public FetchModes getFetchMode() throws ComponentRuntimeException {
		return delegate.getFetchMode();
	}

	@Override
	public Properties getConnectionParameters() {
		return delegate.getConnectionParameters();
	}

	protected abstract IRelationalConnection getDelegate() throws ConfigurationException;

	public void init() throws InitializationException {
		try {
			super.init();
			delegate = getDelegate();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}

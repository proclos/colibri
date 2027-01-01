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

import java.util.Properties;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;

import com.proclos.etl.components.connection.PostgresqlConnection;
import com.proclos.etl.core.component.InitializationException;

public class ColibriConnection extends PostgresqlConnection {

	private String user;
	private String password;
	private String host;
	private String port;
	private String database;

	public Properties getConnectionParameters() {
		Properties props = new Properties();
		props.put("readOnly", "true");
		props.put("readOnlyMode", "always");
		return props;
	}

	public String getUser() {
		return user;
	}

	public String getPassword() {
		return password;
	}

	protected String getConnectionString(String parameter) {
		String connectionString = "jdbc:postgresql://" + host + ":" + port + "/" + database;
		if (parameter.length() > 0) {
			connectionString += "?" + parameter.replaceAll(";", "&");
		}
		return connectionString;
	}

	public void init() throws InitializationException {
		super.init();
		Config config = ConfigProvider.getConfig();
		user = config.getConfigValue("colibri.pg.user").getValue();
		password = config.getConfigValue("colibri.pg.password").getValue();
		host = config.getConfigValue("colibri.pg.host").getValue();
		port = config.getConfigValue("colibri.pg.port").getValue();
		database = config.getConfigValue("colibri.pg.dbname").getValue();
	}
}

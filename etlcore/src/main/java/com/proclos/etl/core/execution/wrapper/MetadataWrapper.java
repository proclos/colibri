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

package com.proclos.etl.core.execution.wrapper;

import com.proclos.etl.core.util.Errors;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.util.MetadataWriter;

public class MetadataWrapper extends Wrapper {

	public enum MetadataSelectors {
		selectorname, selectorfilter
	}

	private static final Logger log = LogManager.getLogger(MetadataWrapper.class);
	private Properties properties;

	public MetadataWrapper(IComponent component, Properties properties) {
		super(component);
		this.properties = properties;
	}

	private StringWriter getSelectorWriter(IConnection connection) throws ComponentRuntimeException {
		// get all possible criterias from a connection
		StringWriter out = new StringWriter();
		PrintWriter writer = new PrintWriter(out);
		try {
			writer.println("Criteria");
			for (MetadataCriteria c : connection.getMetadataCriterias()) {
				writer.println(c.getName());
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get Metadata: " + Errors.describe(e), e);
		}
		return out;
	}

	private StringWriter getSelectorFilterWriter(IConnection connection, String selector) throws ComponentRuntimeException {
		// get all possible filters of a criteria from a connection
		MetadataCriteria criteria = connection.getMetadataCriteria(selector);
		if (criteria == null)
			throw new ComponentRuntimeException("Given selector " + selector + " is not valid");
		StringWriter out = new StringWriter();
		MetadataWriter writer = new MetadataWriter(out);
		try {
			writer.println(Arrays.asList("Filter"));
			for (String filter : criteria.getFilters()) {
				writer.println(Arrays.asList(filter));
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get Metadata: " + Errors.describe(e), e);
		}
		return out;
	}

	public void execute() {
		try {
			if (getComponent() instanceof IConnection) {
				IConnection connection = ((IConnection) getComponent());
				String selector = properties.getProperty("selector");
				MetadataSelectors sel;
				try {
					sel = MetadataSelectors.valueOf(selector);
				} catch (Exception e) {
					// this is normal processing!!! special cases handled below
					StringWriter out = new StringWriter();
					MetadataWriter writer = new MetadataWriter(out);
					writer.write(connection.getMetadata(properties));
					getState().setData(out.toString());
					return;
				}
				;
				switch (sel) {
				case selectorname:
					getState().setData(getSelectorWriter(connection).toString());
					break;
				case selectorfilter:
					getState().setData(getSelectorFilterWriter(connection, properties.getProperty("selectorname")).toString());
					break;
				}
			} else
				throw new ComponentRuntimeException("Component " + getComponent().getLocator().toString() + " is not a connection.");
		} catch (ComponentRuntimeException e) {
			log.error(Errors.describe(e), e);
			getState().fail(Errors.describe(e));
		}
	}

}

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

package com.proclos.etl.components.config.load;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.load.LoadConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.extract.IRelationalExtract;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.persistence.PersistorDefinition.AggregateModes;
import com.proclos.etl.core.source.ISource;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class CubeConfigurator extends LoadConfigurator {

	public static enum SplashModes {
		DEFAULT, ADD, SET, DISABLED
	}

	public static enum Aggregations {
		NONE, SUM
	}

	/*
	 * default type decide how to react to cells that dont belong to the cube in its currect status warning (default): only give a warning if this happens mapDefault (before
	 * defaultBase): the missing dimension element is replaced by the "default" element createElement (before defaultConsolidate): the missing dimension element is created and
	 * consolidated under default element in defaultBase and defaultConsolidate: default element should already exist in the dimension, otherwise a warning
	 *
	 */
	public static enum DefaultType {
		WARNING, MAPTODEFAULT, CREATEUNDERDEFAULT, ERROR, INFO
	}

	public class DrillthroughDescription {
		public IRelationalConnection connection;
		public AggregateModes aggregation;
		public String schemaName;
		public String tableName;
		public List<String> columns = new ArrayList<String>();
		public ISource directSource;
		public int drillThroughBulksSize = -1;
		/**
		 * Configured via {@code <drillthrough ids="true">}. If true, the drillthrough table stores each dimension coordinate as the element's
		 * <b>numeric OLAP id</b> ({@link com.proclos.joc.IElement#getId()}) instead of its name. The table then only stays
		 * consistent with the cube for as long as those ids stay stable -- see {@link CubeProcessorBuilder} for the mechanism and
		 * the stability requirement on the OLAP backend (relevant when migrating Palo databases to fluxolap).
		 */
		public boolean useIds = false;
	}

	private DrillthroughDescription drillthrough;
	private DefaultType defaultType = DefaultType.WARNING;
	private String defaultValue;
	private Map<String, String> dimensions;

	public void configure() throws ConfigurationException {
		super.configure();
		setDefaultMode();
		setDrillthroughDescription();
		setDimensions();
	}

	private void setDefaultMode() throws ConfigurationException {
		Element defaultElement = getXML().getChild("default");
		if (defaultElement != null) {
			defaultValue = defaultElement.getTextTrim();
			String defType = defaultElement.getAttributeValue("type");
			// for backwards compatibility to 3.3
			defaultType = DefaultType.valueOf(defType.toUpperCase());
			if (defaultValue.equals("") && (defaultType.equals(DefaultType.MAPTODEFAULT) || defaultType.equals(DefaultType.CREATEUNDERDEFAULT)))
				throw new ConfigurationException("Default element has to be specified for default type " + defaultType.toString() + ".");
		}
	}

	public String getDefaultValue() {
		return defaultValue;
	}

	public DefaultType getDefaultType() {
		return defaultType;
	}

	public String getCubeName() throws ConfigurationException {
		String name = getName();
		Element cube = getXML().getChild("cube");
		if (cube != null) {
			name = cube.getAttributeValue("name", name).trim();
		}
		return name;
	}

	private void setDrillthroughDescription() throws ConfigurationException {
		Element cube = getXML().getChild("cube");
		if (cube != null) {
			Element drill = cube.getChild("drillthrough");
			if (drill != null) {
				drillthrough = new DrillthroughDescription();
				String connectionID = drill.getAttributeValue("connection");
				drillthrough.drillThroughBulksSize = getDrillThroughBulksSize();
				if (connectionID == null) { // assume internal connection
					try {
						drillthrough.connection = InternalConnectionManager.getInstance().getDrillthroughConnectionInstance();
						drillthrough.connection.setLocator(drillthrough.connection.getLocator(), getContext());
					} catch (ComponentRuntimeException e) {
						throw new ConfigurationException(e);
					}
				} else {// get external connection
					IConnection connection = (IConnection) getContext()
							.getComponent(getLocator().getRootLocator().add(ITypes.Connections).add(connectionID.trim()));
					if (connection instanceof IRelationalConnection)
						drillthrough.connection = (IRelationalConnection) connection;
					else
						throw new ConfigurationException("Connection '" + connectionID + "' does not refer to a relational Connection.");
				}
				// Direct Drillthrough with a Relational Extract defining the SQL-Query for the Drillthrough request
				String directextract = drill.getAttributeValue("directextract");
				if (directextract != null && !directextract.isEmpty()) {
					drillthrough.directSource = (ISource) getContext()
							.getComponent(getLocator().getRootLocator().add(ITypes.Extracts).add(directextract.trim()));
					if (!(drillthrough.directSource instanceof IRelationalExtract))
						throw new ConfigurationException(
								"Source " + drillthrough.directSource.getName() + " has to be a Relational Extract in order to use direct drillthrough");
					// For direct drillthrough Aliases are allowed but no Mappings to default values
					if (drillthrough.directSource.getAliasMap().hasDefaultValues())
						throw new ConfigurationException("Source " + drillthrough.directSource.getName()
								+ " must not contain an alias map with default values in order to be used for direct drillthrough");
				}

				drillthrough.aggregation = (getMode().equals(Modes.INSERT) ? AggregateModes.bulk : AggregateModes.none);

				List<Element> annexes = drill.getChildren();
				if (!annexes.isEmpty())
					throw new ConfigurationException("Obsolete annex definition used.");

				drillthrough.tableName = drill.getAttributeValue("tablename");
				drillthrough.schemaName = drill.getAttributeValue("schemaname");
				if ((drillthrough.tableName != null || drillthrough.schemaName != null) && drillthrough.directSource != null) {
					throw new ConfigurationException("Direct drillthrough can not be used with parameters table name and schema name.");
				}

				if (drillthrough.schemaName != null && !drillthrough.connection.isSchemaSupported()) {
					throw new ConfigurationException("Schemas can not be defined for connection " + drillthrough.connection.getName()
							+ ", the corresponding database type does not allow both database and schema levels.");
				}
				drillthrough.useIds = Boolean.parseBoolean(drill.getAttributeValue("ids", "false"));
			}
		}
	}

	private void setDimensions() throws ConfigurationException {
		dimensions = new LinkedHashMap<String, String>();
		Element cube = getXML().getChild("cube");
		if (cube != null) {
			Element dimensionsElement = cube.getChild("dimensions");
			if (dimensionsElement != null) {
				List<Element> dims = dimensionsElement.getChildren();
				for (int i = 0; i < dims.size(); i++) {
					Element dimensionElement = dims.get(i);
					String inputValue = dimensionElement.getAttributeValue("input");
					String name = dimensionElement.getAttributeValue("name");
					if (drillthrough != null) {
						drillthrough.columns.add(name != null ? name : inputValue);
					}
					// If no name is given the input column is skipped
					if (name != null) {
						dimensions.put(inputValue, dimensionElement.getAttributeValue("name", inputValue));
						if (drillthrough != null && drillthrough.directSource != null && !dimensions.get(inputValue).equalsIgnoreCase(inputValue)) {
							throw new ConfigurationException(
									"The input " + inputValue + " should have the same name as the dimension if direct drillthrough is used.");
						}
					}
				}
			}
		}
	}

	public Map<String, String> getDimensions() {
		return dimensions;
	}

	public String getTimeDimension() {
		Element cube = getXML().getChild("cube");
		if (cube != null) {
			Element dimensionElement = cube.getChild("timeDimension");
			if (dimensionElement != null)
				return dimensionElement.getAttributeValue("name");
		}
		return null;
	}

	public String getMeasureDimension() {
		Element cube = getXML().getChild("cube");
		if (cube != null) {
			Element dimensionElement = cube.getChild("measureDimension");
			if (dimensionElement != null)
				return dimensionElement.getAttributeValue("name");
		}
		return null;
	}

	public DrillthroughDescription getDrillthroughDescription() throws ConfigurationException {
		return drillthrough;
	}

	public SplashModes getSplashMode() throws ConfigurationException {
		Element cube = getXML().getChild("cube");
		try {
			if (cube != null) {
				return SplashModes.valueOf(cube.getAttributeValue("splash", "disabled").toUpperCase());
			}
		} catch (IllegalArgumentException e) {
			throw new ConfigurationException("Illegal Splash Mode", e);
		}
		return SplashModes.DEFAULT;
	}

	public int getBulkSize() throws ConfigurationException {
		String bulksize = getXML().getChildTextTrim("bulksize");
		if (bulksize == null) {
			bulksize = getParameter("bulkSize", String.valueOf(100000));
		}
		return Integer.parseInt(bulksize);
	}

	public int getAutoFlush() throws ConfigurationException {
		String autoflush = getXML().getChildTextTrim("autoflush");
		if (autoflush == null) {
			autoflush = getParameter("autoFlush", String.valueOf(0));
		}
		return Integer.parseInt(autoflush);
	}

	public int getDrillThroughBulksSize() throws ConfigurationException {
		return Integer.parseInt(getParameter("drillThroughBulkSize", String.valueOf(10000)));
	}

	public Boolean getDeactivateRules() throws ConfigurationException {
		Element cube = getXML().getChild("cube");
		return Boolean.valueOf((cube.getAttributeValue("deactivateRules", "false")));
	}

	public Boolean useEventProcessor() throws ConfigurationException {
		Element cube = getXML().getChild("cube");
		boolean deactivateSVS = Boolean.valueOf((cube.getAttributeValue("deactivateSVS", "false")));
		return !deactivateSVS;
	}

	public Boolean getCompleteLocking() throws ConfigurationException {
		Element cube = getXML().getChild("cube");
		boolean locking = Boolean.valueOf((cube.getAttributeValue("completelock", "false")));

		if (locking == true && defaultType.equals(DefaultType.CREATEUNDERDEFAULT)) {
			throw new ConfigurationException("Locking can not be used with default type " + DefaultType.CREATEUNDERDEFAULT + ".");
		}

		if (locking == true && !getSplashMode().equals(SplashModes.DISABLED)) {
			throw new ConfigurationException("Locking can only be done when writing bases cells, therefore splashing should be disabled.");
		}

		if (locking == true && !getMode().equals(Modes.INSERT)) {
			throw new ConfigurationException("Locking can only be done with mode \"insert\", since no aggregating is possible when the cube is locked..");
		}

		return locking;
	}

	public boolean isFailSave() {
		Element cube = getXML().getChild("cube");
		return Boolean.valueOf((cube.getAttributeValue("failSave", "false")));
	}

}

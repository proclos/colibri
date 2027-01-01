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

package com.proclos.etl.core.connection;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.StringListProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.joc.IAttribute;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement.ElementType;

public abstract class AbstractOLAPConnection extends Connection implements IOLAPConnection {

	private static final Logger log = LogManager.getLogger(AbstractOLAPConnection.class);

	public enum MetadataSelectors {
		database, cube, dimension, attribute
	}

	public abstract boolean isOpen();

	public abstract com.proclos.joc.IConnection open() throws ComponentRuntimeException;

	private String getBit(boolean value) {
		if (value)
			return "1";
		return "0";
	}

	private boolean matches(String key, String mask) {
		for (int i = 0; i < Math.min(key.length(), mask.length()); i++) {
			if (key.charAt(i) > mask.charAt(i))
				return false;
		}
		return true;
	}

	public IProcessor getDatabases(String mask) throws ComponentRuntimeException {
		if ((mask == null) || mask.equals("*"))
			mask = "111";
		// not closed here: the component's owner closes it (the execution's context, KJUB's holder of external connections),
		// and an external server's session is shared while it is open
		try {
			IDatabase[] dbs = open().getDatabases();
			String header[] = { "Id", "Name", "isNormalDatabase", "isSystemDatabase", "isUserInfoDatabase" };
			StringListProcessor p = new StringListProcessor(Arrays.asList(header));
			p.setType("Id", Integer.class);
			for (IDatabase db : dbs) {
				String key = getBit(db.getType().equals(DatabaseType.DATABASE_NORMAL)) + getBit(db.getType().equals(DatabaseType.DATABASE_SYSTEM))
						+ getBit(db.getType().equals(DatabaseType.DATABASE_USERINFO));
				if (matches(key, mask)) {
					List<String> fields = new ArrayList<>();
					fields.add(String.valueOf(db.getId()));
					fields.add(String.valueOf(db.getName()));
					fields.add(String.valueOf(db.getType().equals(DatabaseType.DATABASE_NORMAL)));
					fields.add(String.valueOf(db.getType().equals(DatabaseType.DATABASE_SYSTEM)));
					fields.add(String.valueOf(db.getType().equals(DatabaseType.DATABASE_USERINFO)));
					p.addData(fields);
				}
			}
			return initProcessor(p, Facets.HIDDEN);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get OLAP-Databases: " + Errors.describe(e), e);
		}
	}

	public IProcessor getCubes(String database, String dimensionName, String mask) throws ComponentRuntimeException {
		if ((mask == null) || mask.equals("*"))
			mask = "11111";
		// Support Cube Masks before 3.2 with 4 digits, without first digit for type normal. Signification for Userinfo and GPU changed
		if (mask.length() == 4)
			mask = "1" + mask;

		String dbName = null;
		try (IOLAPConnection c = this) {
			dbName = (database != null ? database : c.getDatabase());
			IDatabase db = getDatabase(dbName, false, true, c.open(), getName());
			ICube[] cubes = db.getCubes();
			String header[] = { "Id", "Name", "isNormalCube", "isAttributeCube", "isUserInfoCube", "isSystemCube", "isGpuCube" };
			StringListProcessor p = new StringListProcessor(Arrays.asList(header));
			p.setType("Id", Integer.class);
			for (ICube cube : cubes) {
				if (dimensionName != null) {
					if (cube.getDimensionByName(dimensionName) == null)
						continue;
				}
				CubeType cubeType = cube.getType();
				String key = getBit(cubeType.equals(CubeType.CUBE_NORMAL)) + getBit(cubeType.equals(CubeType.CUBE_ATTRIBUTE))
						+ getBit(cubeType.equals(CubeType.CUBE_USERINFO)) + getBit(cubeType.equals(CubeType.CUBE_SYSTEM))
						+ getBit(cubeType.equals(CubeType.CUBE_GPU));
				// Cell properties Cubes are Attribute Cubes from Server, currently not used and so considered as System cubes
				if (cube.getName().startsWith("#_CELL_PROPERTIES")) {
					key = "00010";
				}
				if (matches(key, mask)) {
					List<String> fields = new ArrayList<>();
					fields.add(String.valueOf(cube.getId()));
					fields.add(cube.getName());
					fields.add(String.valueOf(cubeType.equals(CubeType.CUBE_NORMAL)));
					fields.add(String.valueOf(cubeType.equals(CubeType.CUBE_ATTRIBUTE)));
					fields.add(String.valueOf(cubeType.equals(CubeType.CUBE_USERINFO)));
					fields.add(String.valueOf(cubeType.equals(CubeType.CUBE_SYSTEM)));
					fields.add(String.valueOf(cubeType.equals(CubeType.CUBE_GPU)));
					p.addData(fields);
				}
			}
			return initProcessor(p, Facets.HIDDEN);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get OLAP-Cubes for database " + dbName + ": " + Errors.describe(e), e);
		}
	}

	protected abstract DimensionMetadataUtil.DimensionTypes getDimensionType(IDimension dimension);

	protected abstract String getRestrictionAttribute(IDimension dimension);

	private IProcessor printDimensions(IDimension[] dims, String mask) throws ComponentRuntimeException {
		String header[] = { "Id", "Name", "maxDepth", "maxLevel", "isNormalDimension", "isAttributeDimension", "isSystemDimension", "isUserInfoDimension",
				"isSystemIdDimension", "contentType", "restrictionAttribute" };
		StringListProcessor p = new StringListProcessor(Arrays.asList(header));
		p.setType("Id", Integer.class);
		for (IDimension dim : dims) {
			String key = getBit(dim.getType().equals(DimensionType.DIMENSION_NORMAL)) + getBit(dim.getType().equals(DimensionType.DIMENSION_ATTRIBUTE))
					+ getBit(dim.getType().equals(DimensionType.DIMENSION_SYSTEM)) + getBit(dim.getType().equals(DimensionType.DIMENSION_USERINFO))
					+ getBit(dim.getType().equals(DimensionType.DIMENSION_SYSTEM_ID));
			if (matches(key, mask)) {
				List<String> fields = new ArrayList<>();
				fields.add(String.valueOf(dim.getId()));
				fields.add(dim.getName());
				fields.add(String.valueOf(dim.getDimensionInfo().getMaximumDepth()));
				fields.add(String.valueOf(dim.getDimensionInfo().getMaximumLevel()));
				fields.add(String.valueOf(dim.getType().equals(DimensionType.DIMENSION_NORMAL)));
				fields.add(String.valueOf(dim.getType().equals(DimensionType.DIMENSION_ATTRIBUTE)));
				fields.add(String.valueOf(dim.getType().equals(DimensionType.DIMENSION_SYSTEM)));
				fields.add(String.valueOf(dim.getType().equals(DimensionType.DIMENSION_USERINFO)));
				fields.add(String.valueOf(dim.getType().equals(DimensionType.DIMENSION_SYSTEM_ID)));
				fields.add(getDimensionType(dim).toString().toLowerCase());
				fields.add(getRestrictionAttribute(dim));
				p.addData(fields);
			}
		}
		return initProcessor(p, Facets.HIDDEN);
	}

	private IProcessor printAttributes(IAttribute[] attrs) throws ComponentRuntimeException {
		String[] header = { "Name", "type" };
		StringListProcessor p = new StringListProcessor(Arrays.asList(header));
		String[] element = { "", ElementType.ELEMENT_STRING.toString() };
		p.addData(Arrays.asList(element));
		for (IAttribute a : attrs) {
			p.addData(Arrays.asList(new String[] { a.getName(), a.getType().toString() }));
		}
		return initProcessor(p, Facets.HIDDEN);
	}

	public IProcessor getDimensions(String database, String mask) throws ComponentRuntimeException {
		if ((mask == null) || mask.equals("*"))
			mask = "11111";
		if (mask.length() == 4) // Support Dimension Masks before 5.0 without SystemID-type
			mask = mask.concat("0");
		if (mask.length() == 3)
			mask = "1" + mask;
		String dbName = null;
		try (IOLAPConnection c = this) {
			dbName = (database != null ? database : c.getDatabase());
			IDatabase db = getDatabase(dbName, false, true, c.open(), getName());
			IDimension[] dims = db.getDimensions();
			return printDimensions(dims, mask);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get OLAP-Dimensions for database " + dbName + ": " + Errors.describe(e), e);
		}
	}

	public IProcessor getCubeDimensions(String database, String cube, String mask) throws ComponentRuntimeException {
		if ((mask == null) || mask.equals("*"))
			mask = "11111";
		if (mask.length() == 4) // Support Dimension Masks before 5.0 without SystemID-type.
			mask = mask.concat("1"); // By default show cube dimensions of all types

		String dbName = null;
		try (IOLAPConnection conn = this) {
			dbName = (database != null ? database : conn.getDatabase());
			IDatabase db = getDatabase(dbName, false, true, conn.open(), getName());
			ICube c = db.getCubeByName(cube);
			if (c == null) {
				throw new ComponentRuntimeException("Cube " + cube + " is not found in database " + dbName);
			}
			IDimension[] dims = c.getDimensions();
			return printDimensions(dims, mask);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get OLAP-Dimensions for database " + dbName + " Cube " + cube + ": " + Errors.describe(e), e);
		}
	}

	public MetadataCriteria[] getMetadataCriterias() {
		String[] databaseFilters = { "mask" };
		String[] cubeFilters = { "database", "dimension", "mask" };
		String[] dimensionFilters = { "database", "cube", "mask" };
		String[] attributeFilter = { "dimension" };

		ArrayList<MetadataCriteria> criterias = new ArrayList<MetadataCriteria>();
		for (MetadataSelectors s : MetadataSelectors.values()) {
			MetadataCriteria c = new MetadataCriteria(s.toString());
			switch (s) {
			case database: {
				c.setFilters(databaseFilters);
				break;
			}
			case cube: {
				c.setFilters(cubeFilters);
				break;
			}
			case dimension: {
				c.setFilters(dimensionFilters);
				break;
			}
			case attribute: {
				c.setFilters(attributeFilter);
				break;
			}
			}
			criterias.add(c);
		}
		return criterias.toArray(new MetadataCriteria[criterias.size()]);
	}

	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");
		String database = properties.getProperty("database");
		String mask = properties.getProperty("mask");
		String cube = properties.getProperty("cube");
		String dimension = properties.getProperty("dimension");
		MetadataSelectors sel;
		try {
			sel = MetadataSelectors.valueOf(selector);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Property 'selector' must be one of: " + getMetadataSelectorValues(), e);
		}
		switch (sel) {
		case database:
			return getDatabases(mask);
		case cube:
			return getCubes(database, dimension, mask);
		case dimension: {
			if (cube != null)
				return getCubeDimensions(database, cube, mask);
			else
				return getDimensions(database, mask);
		}
		case attribute: {
			if (dimension == null) {
				throw new ComponentRuntimeException("Property 'dimension' is needed for the attributes.");
			}
			IDimension dim = getDatabase(false, true).getDimensionByName(dimension);
			if (dim == null) {
				throw new ComponentRuntimeException("Dimension " + dimension + " is not found in database " + getDatabase());
			}
			return printAttributes(dim.getAttributes());
		}
		default:
			return null;
		}
	}

	/** The {@code ssl} option: {@code verify} (default), {@code trust} (the driver accepts an https server's certificate unchecked) or {@code off}. */
	protected SSLModes getSSLMode() throws ComponentRuntimeException {
		try {
			String ssl = getParameter("ssl", SSLModes.verify.toString());
			try {
				return SSLModes.valueOf(ssl);
			} catch (IllegalArgumentException e) {
				throw new ComponentRuntimeException("ssl must be one of verify, trust, off: " + ssl, e);
			}
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public IDatabase getDatabase(boolean createIfExists, boolean throwExceptionIfNotExists) throws ComponentRuntimeException {
		return getDatabase(getDatabase(), createIfExists, throwExceptionIfNotExists, open(), getName());
	}

	private static synchronized IDatabase getDatabase(String dbName, boolean createIfExists, boolean throwExceptionIfNotExists,
			com.proclos.joc.IConnection connection, String name) throws ComponentRuntimeException {
		IDatabase db = null;
		try {
			db = connection.getDatabaseByName(dbName);
			if (db != null) {
				return db;
			} else {
				if (createIfExists) {
					log.info("Creating database " + dbName);
					db = connection.addDatabase(dbName);
					return db;
				} else {
					if (throwExceptionIfNotExists)
						throw new Exception("Database " + dbName + " does not exist in connection " + name);
					else
						return null;
				}
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}

	}

	public void init() throws InitializationException {
		super.init();
	}

}

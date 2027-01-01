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

package com.proclos.colibriweb.entity.etl;

import org.apache.logging.log4j.Logger;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.apache.logging.log4j.LogManager;
import org.hibernate.Hibernate;
import org.hibernate.annotations.SQLOrder;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.ExternalOlapConnections;
import com.proclos.colibriweb.olap.ExternalOlapLease;
import com.proclos.colibriweb.olap.ManagedDimensionSync;
import com.proclos.colibriweb.olap.OlapSession;
import com.proclos.colibriweb.util.ContextUtil;
import com.proclos.etl.components.connection.OLAPDriverConnection;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import jakarta.persistence.CascadeType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Transient;
import jakarta.transaction.Transactional;

@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorValue(ComponentTypes.CONNECTION_Value)
public class Connection extends Component implements ICopyable<Connection> {

	private static final Logger log = LogManager.getLogger(Connection.class);

	/**
	 * 
	 */
	private static final long serialVersionUID = 6240532211474824651L;
	public static final String OLAPCONNECTIONTYPE = "Olap";

	@OneToMany(mappedBy = "connection", fetch = FetchType.EAGER, cascade = CascadeType.REFRESH)
	@SQLOrder(value = "friendlyName asc")
	private List<ManagedDimension> dimensions = new ArrayList<>();
	@Transient
	private IOLAPConnection etlOlapConnection;
	private Integer sortOrder;
	@Transient
	private boolean allowEdit = true;
	@Transient
	private boolean allowDelete = true;

	public Connection() {
		setdType(ComponentTypes.CONNECTION);
	}

	/** An OLAP connection: the installation's engine ({@code Olap}) or an external OLAP server ({@link #isExternalOlap()}). */
	public boolean isOlap() {
		return OLAPCONNECTIONTYPE.equals(getType()) || isExternalOlap();
	}

	/**
	 * A connection to an external OLAP server: an ETL type registered with {@code OLAPDriverConnection} ({@code Palo},
	 * {@code OlapXmla}, {@code Lucanet}). Its connection is held by {@link ExternalOlapConnections}.
	 */
	public boolean isExternalOlap() {
		return getType() != null && externalOlapTypes().contains(getType());
	}

	private static volatile Set<String> externalOlapTypes;

	/** The ETL types of external OLAP servers: the connection registrations whose class is an {@code OLAPDriverConnection}. */
	public static Set<String> externalOlapTypes() {
		Set<String> result = externalOlapTypes;
		if (result == null) {
			Set<String> types = new LinkedHashSet<>();
			try {
				for (ComponentDescriptor d : ComponentFactory.getInstance().getComponentDescriptors(ITypes.Connections)) {
					try {
						if (OLAPDriverConnection.class.isAssignableFrom(Class.forName(d.getClassName(), false, Connection.class.getClassLoader()))) {
							types.add(d.getName());
						}
					} catch (ClassNotFoundException | LinkageError e) {
						// a registration without its class: not an OLAP type
					}
				}
			} catch (RuntimeException e) {
				return Set.of(); // registry not loaded yet: ask again later
			}
			result = Set.copyOf(types);
			externalOlapTypes = result;
		}
		return result;
	}

	/** Every OLAP type: {@code Olap} and the external ones. For queries ({@code c.type in :types}). */
	public static List<String> olapTypes() {
		List<String> result = new ArrayList<>();
		result.add(OLAPCONNECTIONTYPE);
		result.addAll(externalOlapTypes());
		return result;
	}

	/** This connection in its current configuration, as {@link ExternalOlapConnections} keys it. */
	public ExternalOlapConnections.Key externalKey() {
		return new ExternalOlapConnections.Key(getId(), getComponentXML());
	}

	public List<ManagedDimension> getDimensions() {
		return dimensions;
	}

	public void setDimensions(List<ManagedDimension> dimensions) {
		this.dimensions = dimensions;
	}

	public ManagedDimension getDimensionByName(String name, boolean createIfPossible) {
		for (ManagedDimension md : getDimensions()) {
			if (Objects.equals(md.getName(), name)) {
				return md;
			}
		}
		if (createIfPossible) {
			try {
				if (getDatabase().getDimensionByName(name) != null) {
					ManagedDimension md = new ManagedDimension();
					md.setConnection(this);
					md.setName(name);
					md.setFriendlyName(name);
					return md;
				}
			} catch (Exception e) {
				log.debug("Dimension not found in the OLAP database: " + Errors.describe(e));
			}
		}
		return null;
	}

	/**
	 * The option of this connection's XML that names its database (catalog): {@code database}, or what the type's
	 * registration says ({@code #catalog}, Lucanet: {@code virtualDB}).
	 */
	public String catalogOption() {
		try {
			ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(getType(), ITypes.Connections);
			String option = d == null ? null : d.getParameters().getProperty(OLAPDriverConnection.CATALOG);
			return option == null || option.isBlank() ? "database" : option.trim();
		} catch (RuntimeException e) {
			return "database";
		}
	}

	/**
	 * The stored managed dimension of the name, for showing data (Views, dashboards, the client API). A connection that
	 * lacks managed dimensions (set up in the ETL part or through the ETL API, its KJUB project page never opened) gets
	 * them stored first ({@link ManagedDimensionSync}); if that fails, an unsaved one as {@code getDimensionByName(name,
	 * true)} gives, null if the database has no such dimension.
	 */
	public ManagedDimension managedDimension(String name) {
		ManagedDimension md = getDimensionByName(name, false);
		if (md == null && getId() != null) {
			try {
				for (ManagedDimension added : ManagedDimensionSync.addMissing(this)) {
					added.setConnection(this); // not the instance of the sync's own, closed transaction
					if (getDimensionByName(added.getName(), false) == null) {
						getDimensions().add(added);
					}
				}
				md = getDimensionByName(name, false);
			} catch (Exception e) {
				LogManager.getLogger(Connection.class).warn("Could not store the managed dimensions of connection " + getName() + ": " + e.getMessage());
			}
		}
		return md != null ? md : getDimensionByName(name, true);
	}

	public String getDatabaseName() {
		try {
			Element xml = XMLUtil.stringTojdom(getComponentXML());
			return xml.getChildText(catalogOption());
		} catch (Exception e) {
			log.debug("Database name of the connection not read: " + Errors.describe(e));
		}
		return getName();
	}

	public IDatabase getDatabase() throws ComponentRuntimeException {
		if (isOlap()) {
			return getEtlOlapConnection().open().getDatabaseByName(getEtlOlapConnection().getDatabase());
		}
		return null;
	}

	/**
	 * The ETL connection component of this OLAP connection. For the installation's engine ({@code Olap}) kept on this
	 * entity (the engine's connection itself is shared); for an external server the shared, open one of
	 * {@link ExternalOlapConnections}, held for the current page ({@link ExternalOlapLease}) and closed once no page
	 * holds it and it has been idle for a while.
	 */
	public synchronized IOLAPConnection getEtlOlapConnection() throws ComponentRuntimeException {
		if (isExternalOlap()) {
			ExternalOlapConnections.Key key = externalKey();
			IOLAPConnection connection = ExternalOlapConnections.getInstance().get(key, this::createEtlOlapConnection);
			ExternalOlapLease.holdForCurrentPage(key); // the page keeps it open until it is left
			return connection;
		}
		if (etlOlapConnection == null && isOlap()) {
			etlOlapConnection = createEtlOlapConnection();
		}
		return etlOlapConnection;
	}

	private IOLAPConnection createEtlOlapConnection() throws ComponentRuntimeException {
		String projectName = getProjectName();
		if ((projectName == null || projectName.isBlank()) && getProject() != null) {
			// Avoid lazy initialization outside an active Hibernate session.
			if (Hibernate.isInitialized(getProject()) || getProject().getId() == null) {
				projectName = getProject().getName();
			}
		}
		if (projectName != null && !projectName.isBlank()) {
			return ContextUtil.createEtlOlapConnection(projectName, getComponentXML());
		}
		throw new ComponentRuntimeException("Cannot create OLAP connection: project name is unavailable (detached or uninitialized project proxy).");
	}

	@Transactional
	public void onDatabaseChanged() throws ComponentRuntimeException {
		// this will clear (on remove on persist) all no longer present managed dimensions and create new one for the new database. Handle with care!
		Map<String, ManagedDimension> dimMap = new HashMap<>();
		for (ManagedDimension d : getDimensions()) {
			dimMap.put(d.getName(), d);
		}
		getDimensions().clear();
		etlOlapConnection = null;

		for (IDimension d : getDatabase().getDimensions(false)) {
			ManagedDimension md = dimMap.get(d.getName());
			if (md != null) {
				getDimensions().add(md);
			}
		}

	}

	@Override
	public Connection copyOf() {
		return copyOf(new Connection());
	}

	@Override
	public <S extends Connection> S shallowCopyOf(S copy) {
		copy = super.copyOf(copy);
		if (copy.isNew()) {
			copy.getDimensions().clear();
			copy.getDimensions().addAll(getDimensions());
		}
		return copy;
	}

	@Override
	public <S extends Connection> S copyOf(S copy) {
		copy = super.copyOf(copy);
		copy.getDimensions().clear();
		for (ManagedDimension d : getDimensions()) {
			ManagedDimension cd = d.copyOf();
			cd.setConnection(copy);
			copy.getDimensions().add(cd);
		}
		return copy;
	}

	public DynamicElementCache getDynamicElementCache() {
		return OlapSession.instance().getDynamicElementCache();
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2: {
			getComponentXML(); // ensure database name is available for dimension initialization
			for (ManagedDimension d : getDimensions()) {
				d.initialize(2);
			}
		}
		case 1:
		case 0:
		default:
			break;
		}
	}

	@Override
	public String getTypeLabel() {
		return getTypeLabel(ITypes.Connections);
	}

	public Integer getSortOrder() {
		return sortOrder;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	public boolean isAllowEdit() {
		return allowEdit;
	}

	public void setAllowEdit(boolean allowEdit) {
		this.allowEdit = allowEdit;
	}

	public boolean isAllowDelete() {
		return allowDelete;
	}

	public void setAllowDelete(boolean allowDelete) {
		this.allowDelete = allowDelete;
	}

	@Override
	public Connection getConnection() {
		return null;
	}

	@Override
	public void setConnection(Connection connection) {
	}

	public void preparePersist(EntityManager manager) {
		for (ManagedDimension d : this.getDimensions()) {
			for (DimensionAccess a : d.getDimensionAccess()) {
				HibernateUtil.checkMerge(manager, a);
			}
			for (DynamicElement de : d.getDynamicElements()) {
				HibernateUtil.checkMerge(manager, de);
			}
			for (ManagedAttribute a : d.getSyntheticAttributes()) {
				HibernateUtil.checkMerge(manager, a);
			}
			HibernateUtil.checkMerge(manager, d);
		}
		HibernateUtil.checkMerge(manager, this);
	}

	public void initOlapDimensions() {
		if (isOlap()) {
			try {
				IDatabase database = getDatabase();
				if (database == null) { // not on this server (maintenance plan 31): say so instead of a NullPointerException
					LogManager.getLogger(Connection.class).warn("Connection " + getName() + ": database " + getDatabaseName() + " not found on the OLAP server");
					return;
				}
				Arrays.asList(database.getDimensions(false))
						.forEach(d -> CompletableFuture.supplyAsync(() -> database.getDimensionByName(d.getName()), Executor.getIoPool()));
			} catch (Exception e) {
				log.warn("OLAP dimensions of the connection not read: " + Errors.describe(e), e);
			}
		}
	}

}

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

import java.time.Instant;
import java.util.Set;

import org.hibernate.Hibernate;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.persistence.Datastore;
import com.proclos.etl.core.persistence.PersistorDefinition;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "storeinfo_project_id_idx", columnList = "project_id") }) // foreign keys: deletes and lookups without a full scan
public class StoreInfo extends Datastore implements IBaseEntity, IAccessControlled {
	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;
	private String connector;
	private String locator;
	private String schemaName;
	private String tableName;
	private Integer version;
	private String key;
	private Boolean active = Boolean.TRUE;
	private Instant modificationDate;
	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriUser creator;
	@ManyToOne(fetch = FetchType.LAZY)
	private Project project;
	@Column(columnDefinition = "TEXT")
	private String sqlQuery;
	private String persistentName;
	private Boolean distributed = Boolean.FALSE;

	public StoreInfo() {
	}

	public StoreInfo(PersistorDefinition definition) throws ComponentRuntimeException {
		super(definition);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (obj == null) {
			return false;
		}
		if (getClass() != obj.getClass()) {
			return false;
		}
		IBaseEntity other = (IBaseEntity) obj;
		if (id == null) {
			if (other.getId() != null) {
				return false;
			}
			// transient equality check
			if (key != null && other instanceof StoreInfo) {
				StoreInfo otherStore = (StoreInfo) other;
				return key.equals(otherStore.getKey());
			}
		} else if (!id.equals(other.getId())) {
			return false;
		}
		return true;
	}

	protected boolean equalsObject(Object o1, Object o2) {
		if (o1 == null && o2 == null) {
			return true;
		}
		if (o1 != null) {
			return o1.equals(o2);
		}
		return false;
	}

	@Override
	@UIDisplay(pos = 400, display = "act", visible = false, styleClass = "gma-align-center", area = "right", type = "checkbox", style = "text-align:center;")
	public Boolean getActive() {
		return active;
	}

	public int getConnectionMaxInStatements() {
		try (IRelationalConnection c = getConnectionObject()) {
			return c.getMaxInStatement();
		} catch (Exception e) {
			return Integer.MAX_VALUE;
		}
	}

	/**
	 * gets the Locator string of the connection to use.
	 * 
	 * @return the connector
	 */
	@Override
	@UIDisplay(pos = 4, display = "Connector", visible = true, styleClass = "gma-align-left", area = "center")
	public String getConnector() {
		return connector;
	}

	@Override
	public Instant getCreationDate() {
		return modificationDate;
	}

	@Override
	@UIDisplay(pos = 202, display = "Creator", area = "right", visible = false, sort = "creatorName", additionalSortValues = { "account;creator.username" })
	public ColibriUser getCreator() {
		return creator;
	}

	@Override
	@UIDisplay(pos = 0, display = "ID", styleClass = "gma-align-right", area = "left", visible = false, width = "60px", style = "text-align:right;")
	public Long getId() {
		return id;
	}

	@Override
	public String getKey() {
		return key;
	}

	/**
	 * gets the string representation of the locator of this Datastore.
	 * 
	 * @return the Datastore locator string
	 */
	@Override
	public String getLocator() {
		return locator;
	}

	@Override
	public Locator getLocatorObject() {
		Locator locatorObject = super.getLocatorObject();
		if (locatorObject == null) { // build from perstent properties
			locatorObject = Locator.parse(getLocator());
			locatorObject.setPersistentSchema(getSchemaName());
			locatorObject.setPersistentTable(getTableName());
		}
		return locatorObject;
	}

	@Override
	@UIDisplay(pos = 101, format = "dd.MM.yyyy HH:mm", display = "modified", styleClass = "gma-align-right", area = "right", visible = false, style = "text-align:center;", searchable = true)
	public Instant getModificationDate() {
		return modificationDate;
	}

	@Override
	public ColibriUser getModificator() {
		return getCreator();
	}

	@UIDisplay(pos = 1, link = true, area = "left", display = "Store", searchable = true, searchField = "locator")
	public String getName() {
		return getLocator();
	}

	@UIDisplay(pos = 2, display = "Project", styleClass = "gma-align-left", area = "left", visible = true, width = "200px", style = "text-align:left;")
	public Project getProject() {
		return project;
	}

	/**
	 * gets the name of the relational database schema, where this Datastore is stored in.
	 * 
	 * @return the schema name.
	 */
	@Override
	public String getSchemaName() {
		return schemaName;
	}

	@Override
	public String getSqlQuery() {
		return sqlQuery;
	}

	/**
	 * @return the tableName
	 */
	@Override
	public String getTableName() {
		return tableName;
	}

	@Version
	public Integer getVersion() {
		return version;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		Object unique = (id != null ? id : key);
		result = prime * result + ((unique == null) ? 0 : unique.hashCode());
		return result;
	}

	@Override
	public void initialize(int level) {
		Hibernate.initialize(getCreator());
		Hibernate.initialize(getProject());
	}

	@Override
	public boolean isInternalConnection() {
		return !(getConnectorType().equals(ConnectorTypes.PERSISTED_EXTERN) || getConnectorType().equals(ConnectorTypes.DIRECT));
	}

	/**
	 * determines if the names used for schema, table and columns are non-escaped.
	 * 
	 * @return true, if non-escaped.
	 */
	@Override
	public Boolean isPlain() {
		return false;
	}

	@Override
	public void setActive(Boolean active) {
		this.active = active;
	}

	/**
	 * sets the Locator String of the connection to use. This String (as Locator) must reference a valid external connection available to the ETL-Server. Set NULL to use the global
	 * internal {#link com.proclos.etl.core.connection.DrillthroughConnection Drillthrough Connection}
	 * 
	 * @param con the string representation of the locator of a external connection or NULL for internal Drillthrough Connection.
	 */
	public void setConnector(String con) {
		this.connector = con;
	}

	public void setCreator(ColibriUser creator) {
		this.creator = creator;
	}

	@Override
	public void setDefinition(PersistorDefinition definition) {
		super.setDefinition(definition);
		setLocator(super.getLocator());
		setSchemaName(super.getSchemaName());
		setTableName(super.getTableName());
		setConnector(super.getConnector());
		setKey(super.getKey());
		setPersistentName(super.getPersistentName());
	}

	@Override
	public void setId(Long id) {
		this.id = id;
	}

	public void setKey(String key) {
		this.key = key;
	}

	/**
	 * sets the string representation of the locator of this Datastore serving as external id.
	 * 
	 * @param loc the locator string
	 */
	public void setLocator(String loc) {
		this.locator = loc;
	}

	public void setModificationDate(Instant modificationDate) {
		this.modificationDate = modificationDate;
	}

	public void setProject(Project project) {
		this.project = project;
	}

	/**
	 * sets the name of the relational database schema, where this Datastore is stored in.
	 * 
	 * @param schema the schema name
	 */
	public void setSchemaName(String schema) {
		this.schemaName = schema;
	}

	public void setSqlQuery(String sqlQuery) {
		this.sqlQuery = sqlQuery;
	}

	/**
	 * @param tableName the tableName to set
	 */
	public void setTableName(String tableName) {
		this.tableName = tableName;
	}

	public void setVersion(Integer version) {
		this.version = version;
	}

	@Override
	public String getPersistentName() {
		return persistentName;
	}

	public void setPersistentName(String persistentName) {
		this.persistentName = persistentName;
	}

	@Override
	public Boolean getDistributed() {
		return distributed;
	}

	public void setDistributed(Boolean distributed) {
		this.distributed = distributed;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		return getProject().getAllowedUsers();
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return getProject() != null && getProject().isAllowed(user);
	}

	public String getStatusColor() {
		switch (getConnectorType()) {
		case DIRECT:
			return "#f0ad4e"; // orange
		case PERSISTED_INTERN:
			return "#5cb85c"; // green
		default:
			return "#5bc0de"; // blue
		}
	}

}

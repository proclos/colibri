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

package com.proclos.colibriweb.olap.transfer;

import com.proclos.colibriweb.entity.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * The sharing state of one of this installation's own OLAP databases: whether other installations may take a copy of it
 * (plan {@code olap-transfer.md}). A database without a row is shareable; only private ones need one. Per installation, not in
 * projects and not in the engine; by database name.
 */
@Entity
@Table(name = "olapsharing", indexes = { @Index(name = "olapsharing_databasename_key", columnList = "databaseName", unique = true) })
public class OlapSharing extends BaseEntity {

	private static final long serialVersionUID = 1L;

	@Column(nullable = false)
	private String databaseName;

	/** Never leaves this installation. */
	private boolean privateDatabase;

	public String getDatabaseName() {
		return databaseName;
	}

	public void setDatabaseName(String databaseName) {
		this.databaseName = databaseName;
	}

	public boolean isPrivateDatabase() {
		return privateDatabase;
	}

	public void setPrivateDatabase(boolean privateDatabase) {
		this.privateDatabase = privateDatabase;
	}

	public String getLabel() {
		return databaseName;
	}
}

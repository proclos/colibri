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

import java.time.Instant;

import com.proclos.colibriweb.entity.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * An OLAP database of this installation that is a copy taken from a source installation (plan {@code olap-transfer.md}): read-only,
 * refreshed when it is read after its cooldown and the source has a newer version. One row per database name; the row goes when the
 * copy is detached (made an own database again) or the database is deleted.
 */
@Entity
@Table(name = "olaptransfer", indexes = { @Index(name = "olaptransfer_databasename_key", columnList = "databaseName", unique = true) })
public class OlapTransfer extends BaseEntity {

	private static final long serialVersionUID = 1L;

	public enum State {
		/** The copy is the source's version as far as the last check knows. */
		CURRENT,
		/** A transfer or refresh is running. */
		TRANSFERRING,
		/** The last transfer or check failed ({@link #getError()}); the copy is as it was. */
		FAILED,
		/** The source set the database private: the copy stays as it is and is not checked any more. */
		NOT_SHARED,
		/** The source has no such database any more: the copy stays as it is and is not checked any more. */
		GONE
	}

	@Column(nullable = false)
	private String databaseName;

	/** The source installation's name as configured ({@code colibri.olap.transfer.source.name}). */
	private String source;

	/** The source's modification time of the database when the copy was taken (unix seconds, the source's clock). */
	private Long sourceModified;

	private Instant transferredAt;

	/** When the source was last asked about this database. */
	private Instant checkedAt;

	/** The size of the transferred backup in bytes. */
	private Long size;

	@Column(length = 64)
	private String sha256;

	@Enumerated(EnumType.STRING)
	@Column(length = 16)
	private State state;

	@Column(length = 2000)
	private String error;

	/** This copy's cooldown in minutes, or null for the default ({@code colibri.olap.transfer.cooldown}). */
	private Integer cooldownMinutes;

	public String getDatabaseName() {
		return databaseName;
	}

	public void setDatabaseName(String databaseName) {
		this.databaseName = databaseName;
	}

	public String getSource() {
		return source;
	}

	public void setSource(String source) {
		this.source = source;
	}

	public Long getSourceModified() {
		return sourceModified;
	}

	public void setSourceModified(Long sourceModified) {
		this.sourceModified = sourceModified;
	}

	public Instant getTransferredAt() {
		return transferredAt;
	}

	public void setTransferredAt(Instant transferredAt) {
		this.transferredAt = transferredAt;
	}

	public Instant getCheckedAt() {
		return checkedAt;
	}

	public void setCheckedAt(Instant checkedAt) {
		this.checkedAt = checkedAt;
	}

	public Long getSize() {
		return size;
	}

	public void setSize(Long size) {
		this.size = size;
	}

	public String getSha256() {
		return sha256;
	}

	public void setSha256(String sha256) {
		this.sha256 = sha256;
	}

	public State getState() {
		return state;
	}

	public void setState(State state) {
		this.state = state;
	}

	public String getError() {
		return error;
	}

	public void setError(String error) {
		this.error = error == null || error.length() <= 2000 ? error : error.substring(0, 2000);
	}

	public Integer getCooldownMinutes() {
		return cooldownMinutes;
	}

	public void setCooldownMinutes(Integer cooldownMinutes) {
		this.cooldownMinutes = cooldownMinutes;
	}

	public String getLabel() {
		return databaseName;
	}
}

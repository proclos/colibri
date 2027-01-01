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

package com.proclos.colibriweb.olap.plan;

import java.time.Instant;

import com.proclos.colibriweb.entity.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * One planning action (OLAP planning): a cell written, a version copied, a session committed or undone. The audit trail: who
 * changed which cell of which variant, from what to what. Written by {@link PlanService}.
 */
@Entity
@Table(name = "planwrite", indexes = { @Index(name = "planwrite_cube_idx", columnList = "databaseName, cubeName, at") })
public class PlanWrite extends BaseEntity {

	private static final long serialVersionUID = 1L;

	public enum Kind {
		WRITE, COPY, COMMIT, UNDO,
		/** A lock released by hand (OLAP explorer, API) or rolled back as an orphan; the column has no check since M40. */
		RELEASE
	}

	@Enumerated(EnumType.STRING)
	@Column(length = 8)
	private Kind kind;

	private String username;

	private Instant at;

	private String databaseName;

	private String cubeName;

	private String variant;

	/** The cell's elements, in the cube's dimension order, separated by " / "; for a copy the source element. */
	@Column(length = 2000)
	private String cell;

	/** The cell before (a write; null when it was empty). */
	private Double oldValue;

	/** The value written (a write) or the factor (a copy). */
	private Double newValue;

	/** How: the splash mode of a write ({@code ICube.PlanWriteMode}, with "LIKE …" for a reference), a copy's value kind. 16 until M42. */
	@Column(length = 200)
	private String mode;

	public Kind getKind() {
		return kind;
	}

	public void setKind(Kind kind) {
		this.kind = kind;
	}

	public String getUsername() {
		return username;
	}

	public void setUsername(String username) {
		this.username = username;
	}

	public Instant getAt() {
		return at;
	}

	public void setAt(Instant at) {
		this.at = at;
	}

	public String getDatabaseName() {
		return databaseName;
	}

	public void setDatabaseName(String databaseName) {
		this.databaseName = databaseName;
	}

	public String getCubeName() {
		return cubeName;
	}

	public void setCubeName(String cubeName) {
		this.cubeName = cubeName;
	}

	public String getVariant() {
		return variant;
	}

	public void setVariant(String variant) {
		this.variant = variant;
	}

	public String getCell() {
		return cell;
	}

	public void setCell(String cell) {
		this.cell = cell == null || cell.length() <= 2000 ? cell : cell.substring(0, 2000);
	}

	public Double getOldValue() {
		return oldValue;
	}

	public void setOldValue(Double oldValue) {
		this.oldValue = oldValue;
	}

	public Double getNewValue() {
		return newValue;
	}

	public void setNewValue(Double newValue) {
		this.newValue = newValue;
	}

	public String getMode() {
		return mode;
	}

	public void setMode(String mode) {
		this.mode = mode;
	}

	public String getLabel() {
		return kind + " " + cubeName;
	}
}

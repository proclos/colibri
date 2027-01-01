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

package com.proclos.colibriweb.undo;

import java.time.Instant;
import java.util.List;

import org.hibernate.annotations.BatchSize;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * One change a user made: what one save, delete or bulk action changed, in one transaction (plan undo-core.md). Written by
 * {@link UndoRecorder} with JDBC, read here. The table is not part of project backups.
 */
@Entity
@Table(name = "objectchange", indexes = { @Index(name = "objectchange_username_idx", columnList = "username, id"), @Index(name = "objectchange_at_idx", columnList = "at") })
public class ObjectChange {

	/** Where a change was made. */
	public enum Source {
		WEB, REST, MCP
	}

	/** What kind of change it was. */
	public enum Action {
		CREATED("created"), CHANGED("changed"), DELETED("deleted"), UNDONE("undone"), REDONE("redone"),
		/** Written by an editor before its save (a View added to a dashboard): becomes part of that save, never listed. */
		DRAFT("draft");

		private final String word;

		Action(String word) {
			this.word = word;
		}

		public String getWord() {
			return word;
		}
	}

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "objectchange_seq")
	@SequenceGenerator(name = "objectchange_seq", sequenceName = "objectchange_seq", allocationSize = 1)
	private Long id;

	@Column(nullable = false)
	private Instant at;

	@Column(nullable = false)
	private String username;

	/** A {@link Source}; text, so that a new one needs no constraint changed. */
	@Column(nullable = false, length = 20)
	private String source;

	/** An {@link Action}. */
	@Column(nullable = false, length = 20)
	private String action;

	/** The scope whose changes it belongs to: {@code etl} or {@code kjub}. */
	@Column(nullable = false, length = 40)
	private String scope;

	/** The change an undo or redo took back or repeated. */
	private Long undoes;

	/** The undo that took this change back; null while it stands, and again after a redo. */
	private Long undoneBy;

	@OneToMany(mappedBy = "change", fetch = FetchType.LAZY)
	@OrderBy("id")
	@BatchSize(size = 100)
	private List<ObjectChangeItem> items;

	public Long getId() {
		return id;
	}

	public Instant getAt() {
		return at;
	}

	public String getUsername() {
		return username;
	}

	public Source getSource() {
		return Source.valueOf(source);
	}

	public Action getAction() {
		return Action.valueOf(action);
	}

	public String getScope() {
		return scope;
	}

	public Long getUndoes() {
		return undoes;
	}

	public Long getUndoneBy() {
		return undoneBy;
	}

	void setUndoneBy(Long undoneBy) {
		this.undoneBy = undoneBy;
	}

	public boolean isUndone() {
		return undoneBy != null;
	}

	public List<ObjectChangeItem> getItems() {
		return items;
	}
}

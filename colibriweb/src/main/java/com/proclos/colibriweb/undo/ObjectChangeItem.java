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

import com.proclos.colibriweb.undo.ObjectChange.Action;

import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/** One object an {@link ObjectChange} changed, with its state before ({@link Rows}). */
@Entity
@Table(name = "objectchangeitem", indexes = { @Index(name = "objectchangeitem_change_id_idx", columnList = "change_id"),
		@Index(name = "objectchangeitem_object_idx", columnList = "objectType, objectId") })
public class ObjectChangeItem {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "objectchangeitem_seq")
	@SequenceGenerator(name = "objectchangeitem_seq", sequenceName = "objectchangeitem_seq", allocationSize = 1)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	private ObjectChange change;

	/** An {@link ObjectType}. */
	@Column(nullable = false, length = 40)
	private String objectType;

	@Column(nullable = false)
	private Long objectId;

	/** What happened to this object: CREATED, CHANGED or DELETED. */
	@Column(nullable = false, length = 20)
	private String action;

	private String name;

	/** For a component its scope ({@code extracts}), else null. */
	@Column(length = 40)
	private String kind;

	private Long projectId;

	private String projectName;

	/** The runs a delete took with it: they don't come back. */
	private Integer runs;

	/** The object's rows before the change; null when the change created it. Lazy: large. */
	@Basic(fetch = FetchType.LAZY)
	@Column(columnDefinition = "TEXT")
	private String stateBefore;

	/** {@link Rows#hash} of the object before the change and after it, "" for no object. */
	@Column(nullable = false, length = 64)
	private String hashBefore;

	@Column(nullable = false, length = 64)
	private String hashAfter;

	public Long getId() {
		return id;
	}

	public ObjectChange getChange() {
		return change;
	}

	public ObjectType getObjectType() {
		return ObjectType.valueOf(objectType);
	}

	public Long getObjectId() {
		return objectId;
	}

	public Action getAction() {
		return Action.valueOf(action);
	}

	public String getName() {
		return name;
	}

	public String getKind() {
		return kind;
	}

	public Long getProjectId() {
		return projectId;
	}

	public String getProjectName() {
		return projectName;
	}

	public Integer getRuns() {
		return runs;
	}

	String getStateBefore() {
		return stateBefore;
	}

	String getHashBefore() {
		return hashBefore;
	}

	String getHashAfter() {
		return hashAfter;
	}

	ObjectType.Ref ref() {
		return new ObjectType.Ref(getObjectType(), objectId);
	}

	/** The object in words: "View Sales", "Test.extracts.Orders", "Test variable x". */
	public String getLabel() {
		return label(getObjectType(), projectName, kind, name);
	}

	static String label(ObjectType type, String project, String kind, String name) {
		return switch (type) {
		case COMPONENT -> project + "." + kind + "." + name;
		case VARIABLE -> project + " variable " + name;
		default -> type.label + (name == null ? "" : " " + name);
		};
	}
}

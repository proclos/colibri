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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;
import org.hibernate.annotations.BatchSize;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.persistence.IStore;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "executioninfo_component_id_idx", columnList = "component_id") }) // foreign keys: deletes and lookups without a full scan
public class ExecutionInfo extends ExecutionState implements IBaseEntity, Comparable<ExecutionInfo>, IAccessControlled {
	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;
	private int errors = 0;
	private int warnings = 0;
	private Instant startDate;
	private Instant stopDate;
	@Enumerated(EnumType.STRING)
	private Codes status = Codes.statusQueued;
	private String project;
	private String type;
	private String name;
	@Column(columnDefinition = "TEXT")
	private String firstErrorMessage;
	@Enumerated(EnumType.STRING)
	private ExecutionTypes executionType;
	private Long parentId;
	@ManyToOne(fetch = FetchType.LAZY, optional = true)
	private Component component;
	@ManyToOne(fetch = FetchType.LAZY, optional = true)
	private ColibriUser creator;
	private Instant modificationDate;
	private Boolean active = Boolean.TRUE;
	@OneToMany(mappedBy = "executionInfo", fetch = FetchType.LAZY, cascade = { CascadeType.REFRESH, CascadeType.REMOVE }, orphanRemoval = true)
	@BatchSize(size = 1000)
	private List<ExecutionMessage> executionMessages = new ArrayList<ExecutionMessage>();
	@OneToMany(mappedBy = "executionInfo", fetch = FetchType.LAZY, cascade = { CascadeType.REFRESH, CascadeType.REMOVE }, orphanRemoval = true)
	@BatchSize(size = 10)
	private List<ExecutionDetail> executionDetails = new ArrayList<ExecutionDetail>();
	@Transient
	private boolean transientState = false;

	public ExecutionInfo() {
	}

	public void copyRuntimeFrom(ExecutionState state) {
		this.errors = state.getErrors();
		this.warnings = state.getWarnings();
		this.startDate = state.getStartDate();
		this.stopDate = state.getStopDate();
		this.status = state.getStatus();
		this.project = state.getProject();
		this.type = state.getType();
		this.name = state.getName();
		this.firstErrorMessage = state.getFirstErrorMessage();
		this.executionType = state.getExecutionType();
		this.parentId = state.getParentId();
	}

	public ExecutionInfo(Locator locator) {
		setProject(locator.getRootName());
		setType(locator.getManager());
		setName(locator.getName());
		setStartDate(Instant.now());
	}

	@Override
	public synchronized void addErrors(int errors) {
		this.errors += errors;
	}

	@Override
	public synchronized void addWarnings(int warnings) {
		this.warnings += warnings;
	}

	@Override
	public void cleanUp() {
		// try to commit any stores to remove locks
		for (IStore s : getStoresToClose()) {
			try {
				if (s.isWriteable()) {
					s.commit();
				}
			} catch (ComponentRuntimeException e) {
			}
		}
		if (parentId != null) { // do full cleanup of dependent states, since they are not saved and their
								// properties are passed to parent state by ParallelExecutor
			super.cleanUp();
		}

	}

	@Override
	public int compareTo(ExecutionInfo ex) {
		if (this.startDate == null && ex.startDate == null) {
			return 0;
		}
		if (this.startDate == null) {
			return -1;
		}
		if (ex.startDate == null) {
			return 1;
		}
		return this.startDate.compareTo(ex.startDate);
	}

	public void doCleanUp() { // this is delayed cleanup called
		if (parentId == null) {// main state. do full cleanup
			super.cleanUp();
		}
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

	public Component getComponent() {
		return component;
	}

	@Override
	@UIDisplay(pos = 201, display = "created", styleClass = "gma-align-right", area = "right", visible = false, style = "text-align:center;")
	public Instant getCreationDate() {
		return getModificationDate();
	}

	@Override
	@UIDisplay(pos = 202, display = "Creator", area = "right", visible = false, sort = "creatorName", additionalSortValues = { "account;creator.username" })
	public ColibriUser getCreator() {
		return creator;
	}

	public String getDisplayType() {
		return type.substring(0, 1).toUpperCase() + type.substring(1, type.length() - 1);
	}

	@Override
	public int getErrors() {
		return errors;
	}

	public List<ExecutionDetail> getExecutionDetails() {
		return executionDetails;
	}

	public List<ExecutionMessage> getExecutionMessages() {
		return executionMessages;
	}

	@Override
	public ExecutionTypes getExecutionType() {
		return executionType;
	}

	@Override
	public String getFirstErrorMessage() {
		return firstErrorMessage;
	}

	@Override
	@UIDisplay(pos = 0, display = "ID", styleClass = "gma-align-right", area = "left", visible = false, width = "60px", style = "text-align:right;")
	public Long getId() {
		return id;
	}

	@Override
	@UIDisplay(pos = 101, format = "dd.MM.yyyy HH:mm", display = "modified", styleClass = "gma-align-right", area = "right", visible = false, style = "text-align:center;", searchable = true)
	public Instant getModificationDate() {
		return modificationDate;
	}

	@Override
	@UIDisplay(pos = 102, display = "Modificator", area = "right", visible = false, sort = "modificatorName", additionalSortValues = {
			"account;modificator.username" }, searchable = false)
	public ColibriUser getModificator() {
		return getCreator();
	}

	@Override
	@UIDisplay(pos = 1, link = true, area = "left", display = "Execution", width = "300px", searchable = true)
	public String getName() {
		return name;
	}

	@Override
	public Long getParentId() {
		return parentId;
	}

	@Override
	@UIDisplay(pos = 2, link = true, area = "center", display = "Project", searchable = true)
	public String getProject() {
		return project;
	}

	@Override
	@UIDisplay(pos = 50, format = "dd.MM.yyyy HH:mm", display = "start", styleClass = "gma-align-right", area = "right", visible = true, style = "", width = "100px")
	public Instant getStartDate() {
		return startDate;
	}

	@UIDisplay(pos = 3, area = "center", display = "Status")
	public String getStateString() {
		return ResultCodes.getString(getStatus());
	}

	@Override
	public Codes getStatus() {
		return status;
	}

	@Override
	@UIDisplay(pos = 51, format = "dd.MM.yyyy HH:mm", display = "stop", styleClass = "gma-align-right", area = "right", visible = true, style = "", width = "100px")
	public Instant getStopDate() {
		return stopDate;
	}

	@Override
	public String getType() {
		return type;
	}

	@Override
	public String getUserName() {
		if (getCreator() != null) {
			return getCreator().getUsername();
		} else {
			return super.getUserName();
		}
	}

	@Override
	public int getWarnings() {
		return warnings;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((id == null) ? 0 : id.hashCode());
		return result;
	}

	@Override
	public void initialize(int level) {
		Hibernate.initialize(getCreator());
		Hibernate.initialize(getComponent());
		Hibernate.initialize(getComponent().getProject());
		Hibernate.initialize(getDetails());
		Hibernate.initialize(getExecutionMessages());
	}

	@Override
	public void setActive(Boolean active) {
		this.active = active;
	}

	public void setComponent(Component component) {
		this.component = component;
	}

	public void setCreator(ColibriUser creator) {
		this.creator = creator;
	}

	public void setErrors(int errors) {
		this.errors = errors;
	}

	public void setExecutionDetails(List<ExecutionDetail> executionDetails) {
		this.executionDetails = executionDetails;
	}

	public void setExecutionMessages(List<ExecutionMessage> executionMessages) {
		this.executionMessages = executionMessages;
	}

	public void setExecutionType(ExecutionTypes executionType) {
		this.executionType = executionType;
	}

	@Override
	public void setFirstErrorMessage(String error) {
		this.firstErrorMessage = error;
	}

	@Override
	public void setId(Long id) {
		this.id = id;
	}

	public void setModificationDate(Instant modificationDate) {
		this.modificationDate = modificationDate;
	}

	public void setName(String name) {
		this.name = name;
	}

	@Override
	public void setParentId(Long parentId) {
		this.parentId = parentId;
	}

	public void setProject(String project) {
		this.project = project;
	}

	@Override
	public void setStartDate(Instant startDate) {
		this.startDate = startDate;
	}

	@Override
	public void setStatus(Codes status) {
		this.status = status;
	}

	@Override
	public void setStopDate(Instant stopDate) {
		this.stopDate = stopDate;
	}

	public void setType(String type) {
		this.type = type;
	}

	public void setWarnings(int warnings) {
		this.warnings = warnings;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		return new HashSet<>(Arrays.asList(getCreator()));
	}

	@Override
	public boolean hasAccess(ColibriScope scope, ColibriUser user) {
		return getComponent().getProject().isAllowed(user);
	}

	public String getStatusColor() {
		switch (getStatus()) {
		case statusRunning:
			return "#f0ad4e"; // orange
		case statusOK:
			return "#5cb85c"; // green
		case statusAborted:
		case statusFailed:
			return "#d9534f"; // red
		case statusQueued:
			return "#ffffff"; // white
		case statusWarnings:
			return "#f7ecb5"; // yellow
		default:
			return "#5bc0de"; // blue
		}
	}

	public boolean isTransientState() {
		return transientState;
	}

	public void setTransientState(boolean transientState) {
		this.transientState = transientState;
	}

}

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

package com.proclos.colibriweb.entity;

import java.io.Serializable;
import java.time.Instant;

import org.hibernate.Hibernate;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.util.StringWrapUtil;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.CascadeType;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;

@MappedSuperclass
public abstract class BaseEntity extends PanacheEntityBase implements Serializable, IBaseEntity {
	/**
	 * 
	 */
	private static final long serialVersionUID = 4835772647508196108L;
	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, cascade = CascadeType.REFRESH)
	private ColibriUser creator;
	@ManyToOne(fetch = FetchType.LAZY, cascade = CascadeType.REFRESH)
	private ColibriUser modificator;
	private Instant creationDate;
	private Instant modificationDate;
	private Boolean active = Boolean.TRUE;
	@Transient
	private Boolean updateModificationDate = Boolean.TRUE;
	@Transient
	private Boolean updateUsers = Boolean.TRUE;
	@Version
	private Integer version;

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
		BaseEntity other = (BaseEntity) obj;
		if (id == null) {
			if (other.id != null) {
				return false;
			}
		} else if (!id.equals(other.id)) {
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
	@UIDisplay(pos = 400, display = "act", visible = false, styleClass = "gma-align-center", area = "right", type = "checkbox", width = "20px", style = "text-align:center;")
	public Boolean getActive() {
		return active;
	}

	@Override
	@UIDisplay(pos = 201, format = "yyyy-MM-dd HH:mm", display = "created", styleClass = "gma-align-right number", area = "right", visible = false, style = "text-align:center;", searchable = true)
	public Instant getCreationDate() {
		return creationDate;
	}

	@Transient
	public String getIconTitle() {
		return "";
	}

	@Override
	@UIDisplay(pos = 0, display = "ID", styleClass = "gma-align-right number", area = "left", visible = false, width = "60px", style = "text-align:right;")
	public Long getId() {
		return id;
	}

	@Override
	@UIDisplay(pos = 101, format = "yyyy-MM-dd HH:mm", display = "modified", styleClass = "gma-align-right number", area = "right", visible = false, style = "text-align:center;", searchable = true)
	public Instant getModificationDate() {
		return modificationDate;
	}

	@Override
	@UIDisplay(pos = 102, display = "Modificator", area = "right", visible = false)
	public ColibriUser getModificator() {
		return modificator;
	}

	public Boolean getUpdateModificationDate() {
		return updateModificationDate;
	}

	public Integer getVersion() {
		return version;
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
		Hibernate.initialize(this);
		level = Math.max(0, level);
		initializeEntity(level);
	}

	protected void initializeEntity(int level) {
	}

	@PrePersist
	@PreUpdate
	public void prePersist() {
		if (creationDate == null) {
			creationDate = Instant.now();
		}
		if ((modificationDate == null || modificationDate.isBefore(Instant.now()) && updateModificationDate)) {
			modificationDate = Instant.now();
		}
		if (active == null) {
			active = Boolean.TRUE;
		}
		if (!Boolean.TRUE.equals(updateModificationDate)) {
			updateModificationDate = true;
		}
	}

	@Override
	public void setActive(Boolean active) {
		this.active = active;
	}

	public void setCreationDate(Instant creationDate) {
		this.creationDate = creationDate;
	}

	@Override
	public void setId(Long id) {
		this.id = id;
	}

	public void setModificationDate(Instant modificationDate) {
		this.modificationDate = modificationDate;
	}

	public void setModificator(ColibriUser modificator) {
		this.modificator = modificator;
	}

	public void setUpdateModificationDate(Boolean updateModificationDate) {
		this.updateModificationDate = updateModificationDate;
	}

	@Version
	public void setVersion(Integer version) {
		this.version = version;
	}

	@Override
	@UIDisplay(pos = 202, display = "Creator", area = "right", visible = false, sort = "creatorName", additionalSortValues = { "account;creator.username" })
	public ColibriUser getCreator() {
		return creator;
	}

	public void setCreator(ColibriUser creator) {
		this.creator = creator;
	}

	public String limitString(String string, Integer limit) {
		return StringWrapUtil.limitString(string, limit);
	}

	public Boolean getUpdateUsers() {
		return updateUsers;
	}

	public void setUpdateUsers(Boolean updateUsers) {
		this.updateUsers = updateUsers;
	}

}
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

package com.proclos.colibriweb.entity.user;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.hibernate.annotations.Formula;

import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.SelectionItem;
import com.proclos.colibriweb.entity.UIDisplay;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;

@Entity
public class ColibriRole extends SelectionItem implements Comparable<ColibriRole>, ICopyable<ColibriRole> {
	/**
	 * 
	 */
	private static final long serialVersionUID = 4894815003632262600L;

	@ManyToMany(fetch = FetchType.LAZY, mappedBy = "roles")
	private List<ColibriUser> colibriuser = new ArrayList<>();
	@Formula("(select u.username from colibriuser u where u.id = creator_id)")
	private String creatorName;
	@Formula("(select u.username from colibriuser u where u.id = modificator_id)")
	private String modificatorName;
	private String scope;
	private Integer accessLevel;
	@OneToMany(mappedBy = "owner", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
	private List<RolePermission> permissions = new ArrayList<>();

	@UIDisplay(pos = 1, display = "User Role", area = "left", link = true, width = "200px")
	@Override
	public String getName() {
		return super.getName();
	}

	@UIDisplay(pos = 2, display = "User Group", area = "left", width = "200px", visible = false, searchable = true)
	@Override
	public String getLabel() {
		return super.getLabel();
	}

	@UIDisplay(pos = 99, area = "right", visible=false, searchable = true)
	@Override
	public String getDescription() {
		return super.getDescription();
	}

	public List<ColibriUser> getColibriuser() {
		return colibriuser;
	}

	public void setColibriuser(List<ColibriUser> users) {
		this.colibriuser = users;
	}

	@Override
	public int compareTo(ColibriRole o) {
		return getName().compareToIgnoreCase(o.getName());
	}

	public String getCreatorName() {
		return creatorName;
	}

	public void setCreatorName(String creatorName) {
		this.creatorName = creatorName;
	}

	public String getModificatorName() {
		return modificatorName;
	}

	public void setModificatorName(String modificatorName) {
		this.modificatorName = modificatorName;
	}

	private List<ColibriUser> getActiveUsers() {
		List<ColibriUser> activeUsers = new ArrayList<>();
		for (ColibriUser cu : colibriuser) {
			if (cu.getActive()) {
				activeUsers.add(cu);
			}
		}
		return activeUsers;
	}

	@UIDisplay(pos = 3, display = "#Users", styleClass = "gma-align-right", width = "60px", style = "text-align:center;")
	public Integer getAttachedUserQuantity() {
		return getActiveUsers().size();
	}

	@UIDisplay(pos = 4, display = "attached Users", area = "center")
	public String getAttachedUsers() {
		List<ColibriUser> users = getActiveUsers();
		String ret = "";
		int i = 0;
		Collections.sort(users);
		for (ColibriUser u : users) {
			ret += u.getUsername();
			if (i++ < users.size() - 1) {
				ret += ", ";
			}
		}
		return ret;
	}

	public List<ColibriUser> getAttachedUserList() {
		return getActiveUsers();
	}

	@Override
	public ColibriRole copyOf() {
		return copyOf(new ColibriRole());
	}

	@Override
	public <S extends ColibriRole> S copyOf(S copy) {
		copy.setName(getName());
		copy.setLabel(getLabel());
		copy.setDescription(getDescription());
		copy.setScope(getScope());
		copy.setAccessLevel(getAccessLevel());
		return copy;
	}

	@UIDisplay(pos = 5, display = "Scope", area = "center", width = "50px")
	public String getScope() {
		return scope;
	}

	public void setScope(String scope) {
		this.scope = scope;
	}

	public Integer getAccessLevel() {
		return accessLevel;
	}

	public void setAccessLevel(Integer accessLevel) {
		this.accessLevel = accessLevel;
	}

	public List<RolePermission> getPermissions() {
		return permissions;
	}

	public void setPermissions(List<RolePermission> permissions) {
		this.permissions = permissions;
	}

}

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
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.hibernate.validator.constraints.Length;
import org.jdom2.Element;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.system.config.ColibriScope;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

@Entity
// usernames are unique whatever their case; the parentheses make Hibernate take the entry as an expression, not a column name
@Table(indexes = @Index(name = "colibriuser_username_lower_key", columnList = "(lower(username))", unique = true))
public class ColibriUser extends BaseEntity implements IAccessControlled, ITransferableEntity, Comparable<ColibriUser>, ICopyable<ColibriUser> {
	/**
	 * 
	 */
	private static final long serialVersionUID = 268491769905183600L;

	private String username;
	private String title;
	private String firstname;
	private String lastname;
	@Length(max = 255)
	private String email;
	private String jobtitle;
	/** The user whose name scheduled jobs and services run under (TaskController); it gives no roles, those come from the login token. */
	private Boolean adminUser;
	@ManyToMany(fetch = FetchType.LAZY)
	private List<ColibriRole> roles = new ArrayList<ColibriRole>();
	@ManyToMany(fetch = FetchType.LAZY)
	private List<ColibriGroup> groups = new ArrayList<ColibriGroup>();
	@OneToMany(mappedBy = "creator", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
	private List<UserFile> userFiles = new ArrayList<UserFile>();

	private String computeCompleteName() {
		StringBuilder sb = new StringBuilder();
		if (!StringUtils.isEmpty(title)) {
			sb.append(title);
			sb.append(" ");
		}
		if (!StringUtils.isEmpty(firstname)) {
			sb.append(firstname);
			sb.append(" ");
		}
		if (!StringUtils.isEmpty(lastname)) {
			sb.append(lastname);
		}
		if (sb.length() == 0) {
			sb.append(username);
		}
		return sb.toString();
	}

	@Override
	public boolean equals(Object obj) {

		if (this == obj) {
			return true;
		}
		if (obj == null) {
			return false;
		}
		if (!(obj instanceof ColibriUser)) {
			return false;
		}
		ColibriUser other = (ColibriUser) obj;
		if (getId() == null) {
			if (other.getId() != null) {
				return false;
			}
		} else if (!getId().equals(other.getId())) {
			return false;
		}
		if (getUsername() == null) {
			if (other.getUsername() != null) {
				return false;
			}
		} else if (!getUsername().equals(other.getUsername())) {
			return false;
		}
		return true;
	}

	@UIDisplay(pos = 2, display = "Name", width = "200px", searchable = false)
	public String getCompleteName() {
		return computeCompleteName();
	}

	public String getDisplayName() {
		return getLastname() + " " + getFirstname();
	}

	@UIDisplay(pos = 3, style = "width:100px;", visible = false)
	public String getEmail() {
		return email;
	}

	@UIDisplay(pos = 5, display = "First Name", width = "100px", visible = false, searchable = true)
	public String getFirstname() {
		return firstname;
	}

	@UIDisplay(pos = 7, display = "Job Title", width = "100px", visible = false, searchable = true)
	public String getJobtitle() {
		return jobtitle;
	}

	public String getLabel() {
		return getCompleteName();
	}

	@UIDisplay(pos = 6, display = "Last Name", width = "100px", visible = false, searchable = true)
	public String getLastname() {
		return lastname;
	}

	public List<ColibriRole> getRoles() {
		return roles;
	}

	@UIDisplay(pos = 11, display = "assigned User Roles", area = "center")
	public String getRolesString() {
		String ret = "";
		int i = 0;
		// sort a copy: sorting the mapped list itself made Hibernate rewrite the user's roles and the user (new version)
		// on every list that showed this column, and two such requests at once failed on the version (stale state)
		List<ColibriRole> sortedRoles = new ArrayList<>(roles);
		Collections.sort(sortedRoles);
		for (ColibriRole r : sortedRoles) {
			ret += r.getName();
			if (i++ < sortedRoles.size() - 1) {
				ret += ", ";
			}
		}
		return ret;
	}

	public List<ColibriGroup> getGroups() {
		return groups;
	}

	@UIDisplay(pos = 9, display = "assigned User Groups", area = "center")
	public String getGroupsString() {
		String ret = "";
		int i = 0;
		List<ColibriGroup> sortedGroups = new ArrayList<>(groups);
		Collections.sort(sortedGroups);
		for (ColibriGroup g : sortedGroups) {
			ret += g.getName();
			if (i++ < sortedGroups.size() - 1) {
				ret += ", ";
			}
		}
		return ret;
	}

	@UIDisplay(pos = 4, width = "80px", visible = false)
	public String getTitle() {
		return title;
	}

	public List<UserFile> getUserFiles() {
		return userFiles;
	}

	@UIDisplay(pos = 1, display = "User", area = "left", link = true, width = "200px", searchable = true)
	public String getUsername() {
		return username;
	}

	public String getName() {
		return username;
	}

	/**
	 * The user with this username, ignoring case: Keycloak delivers usernames in lower case, older users may be
	 * stored in mixed case. Every lookup that decides whether a user already exists goes through here.
	 */
	public static ColibriUser findByUsername(EntityManager manager, String username) {
		if (StringUtils.isBlank(username)) {
			return null;
		}
		return manager.createQuery("from ColibriUser where lower(username) = :name order by id", ColibriUser.class)
				.setParameter("name", username.toLowerCase()).setMaxResults(1).getResultStream().findFirst().orElse(null);
	}

	public String getDescription() {
		return username;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((getId() == null) ? 0 : getId().hashCode());
		result = prime * result + ((getUsername() == null) ? 0 : getUsername().hashCode());
		return result;
	}

	public boolean hasRole(String roleName) {
		for (ColibriRole role : getRoles()) {
			if (role.getName().equalsIgnoreCase(roleName)) {
				return true;
			}
		}
		return false;
	}

	public boolean hasAnyRole(Collection<String> roleNames) {
		for (ColibriRole role : getRoles()) {
			if (roleNames.contains(role.getName())) {
				return true;
			}
		}
		return false;
	}

	public boolean hasRoleForScope(ColibriScope scope) {
		return hasRole(scope.getAdminRole()) || hasRole(scope.getCustomerAdminRole()) || hasRole(scope.getUserRole()) || hasRole(scope.getGuestRole());
	}

	/** Whether the user is in the group (by id), as this object holds the user's groups (see {@link #isInAnyGroup}). */
	public boolean isMemberOf(ColibriGroup group) {
		if (group == null || group.getId() == null) {
			return false;
		}
		for (ColibriGroup g : getGroups()) {
			if (group.getId().equals(g.getId())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether the user is in one of the groups. Reads the groups this object holds: for a web login those synced from
	 * its token and stored, for an API or MCP call those of its token for that request only (never stored). Access checks
	 * use this, not the groups' stored member lists, so both kinds of login are judged by their own token.
	 */
	public boolean isInAnyGroup(Collection<ColibriGroup> groups) {
		if (groups != null) {
			for (ColibriGroup g : groups) {
				if (isMemberOf(g)) {
					return true;
				}
			}
		}
		return false;
	}

	public boolean hasGroup(String groupName) {
		for (ColibriGroup group : getGroups()) {
			if (group.getName().equalsIgnoreCase(groupName)) {
				return true;
			}
		}
		return false;
	}

	public boolean isEnabled() {
		return Boolean.TRUE.equals(getActive());
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public void setEnabled(boolean enabled) {
		this.setActive(enabled);
	}

	public void setFirstname(String firstname) {
		this.firstname = firstname;
	}

	public void setJobtitle(String jobtitle) {
		this.jobtitle = jobtitle;
	}

	public void setLastname(String lastname) {
		this.lastname = lastname;
	}

	public void setRoles(List<ColibriRole> roles) {
		this.roles = roles;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	public void setUserFiles(List<UserFile> userFiles) {
		this.userFiles = userFiles;
	}

	public void setUsername(String username) {
		this.username = username;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		Set<ColibriUser> result = new HashSet<>();
		result.add(this); // allow access to own user object
		return result;
	}

	@Override
	public boolean hasAccess(ColibriScope scope, ColibriUser user) {
		if (user.hasRole(scope.getCustomerAdminRole())) {
			// the user itself or a member of one of its groups
			return user.equals(this) || user.isInAnyGroup(getGroups());
		}
		return IAccessControlled.super.hasAccess(scope, user);
	}

	public void setGroups(List<ColibriGroup> groups) {
		this.groups = groups;
	}

	@Override
	public Element toXml() throws ExportException {
		Element user = new Element("user");
		user.setAttribute("username", getUsername());
		if (getTitle() != null) {
			user.setAttribute("title", getTitle());
		}
		if (getFirstname() != null) {
			user.setAttribute("firstname", getFirstname());
		}
		if (getLastname() != null) {
			user.setAttribute("lastname", getLastname());
		}
		if (getEmail() != null) {
			user.setAttribute("email", getEmail());
		}
		user.setAttribute("active", String.valueOf(getActive()));
		Element roles = new Element("roles");
		user.addContent(roles);
		for (ColibriRole r : getRoles()) {
			Element role = new Element("role");
			role.setAttribute("name", r.getName());
			if (r.getLabel() != null) {
				role.setAttribute("label", r.getLabel());
			}
			role.setAttribute("active", String.valueOf(r.getActive()));
			roles.addContent(role);
		}
		Element groups = new Element("groups");
		user.addContent(groups);
		for (ColibriGroup g : getGroups()) {
			Element group = new Element("group");
			group.setAttribute("name", g.getName());
			if (g.getLabel() != null) {
				group.setAttribute("label", g.getLabel());
			}
			if (g.getDescription() != null) {
				group.setAttribute("description", g.getDescription());
			}
			group.setAttribute("active", String.valueOf(g.getActive()));
			groups.addContent(group);
		}
		return user;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		setUsername(element.getAttributeValue("username"));
		setTitle(element.getAttributeValue("title"));
		setFirstname(element.getAttributeValue("firstname"));
		setLastname(element.getAttributeValue("lastname"));
		setEmail(element.getAttributeValue("email"));
		setActive(Boolean.valueOf(element.getAttributeValue("active")));
		getRoles().clear();
		getGroups().clear();
		// adding of roles / groups has to be done with manager
		Element roles = element.getChild("roles");
		if (roles != null) {
			for (Element r : roles.getChildren()) {
				ColibriRole role = ColibriRole.find("name", r.getAttributeValue("name")).firstResult();
				if (role == null) {
					role = new ColibriRole();
					role.setName(r.getAttributeValue("name"));
					role.setLabel(r.getAttributeValue("label"));
					role.setDescription(r.getAttributeValue("description"));
					role.setActive(Boolean.valueOf(r.getAttributeValue("active")));
					manager.persist(role);
				}
				getRoles().add(role);
			}
		}
		Element groups = element.getChild("groups");
		if (groups != null) {
			for (Element g : groups.getChildren()) {
				ColibriGroup group = ColibriGroup.find("name", g.getAttributeValue("name")).firstResult();
				if (group == null) {
					group = new ColibriGroup();
					group.setName(g.getAttributeValue("name"));
					group.setLabel(g.getAttributeValue("label"));
					group.setDescription(g.getAttributeValue("description"));
					group.setActive(Boolean.valueOf(g.getAttributeValue("active")));
					manager.persist(group);
				}
				getGroups().add(group);
			}
		}

	}

	@Override
	public int compareTo(ColibriUser o) {
		return getUsername().compareToIgnoreCase(o.getUsername());
	}

	@UIDisplay(pos = 8, display = "#Groups", styleClass = "gma-align-right", width = "80px", style = "text-align:center;")
	public Integer getGroupQuantity() {
		return getGroups().size();
	}

	@UIDisplay(pos = 10, display = "#Roles", styleClass = "gma-align-right", width = "80px", style = "text-align:center;")
	public Integer getRoleQuantity() {
		return getRoles().size();
	}

	@Override
	public ColibriUser copyOf() {
		return copyOf(new ColibriUser());
	}

	@Override
	public <S extends ColibriUser> S copyOf(S copy) {
		copy.setUsername(getUsername());
		copy.setFirstname(getFirstname());
		copy.setLastname(getLastname());
		copy.setJobtitle(getJobtitle());
		copy.setTitle(getTitle());
		copy.setGroups(getGroups());
		copy.setRoles(getRoles());
		copy.setUserFiles(getUserFiles());
		return copy;
	}

	public boolean isAdminUser() {
		return Boolean.TRUE.equals(getAdminUser());
	}

	public Boolean getAdminUser() {
		return adminUser;
	}

	public void setAdminUser(Boolean adminUser) {
		this.adminUser = adminUser;
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
			case 2: {
				for (UserFile f : getUserFiles()) {
					Hibernate.initialize(f);
				}
			}
			case 1: { // fallthrough
				for (ColibriGroup g : getGroups()) {
					Hibernate.initialize(g);
				}
				for (ColibriRole r : getRoles()) {
					for (RolePermission p : r.getPermissions()) {
						Hibernate.initialize(p);
					}
				}
			}
			case 0: // nothing
		}
	}

	@Override
	public void setName(String name) {
		setUsername(name);
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		// nothing to do
	}
}

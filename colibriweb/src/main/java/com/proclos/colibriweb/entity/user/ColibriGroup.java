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

import com.proclos.etl.core.util.Errors;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Hibernate;
import org.hibernate.annotations.Formula;
import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.SelectionItem;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.olap.StakeholderType;
import com.proclos.colibriweb.extension.Extensions;
import com.proclos.colibriweb.extension.GroupMembers;
import com.proclos.colibriweb.system.config.ColibriScope;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

@Entity
@Table(name = "colibrigroup")
@Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
public class ColibriGroup extends SelectionItem
		implements Comparable<ColibriGroup>, ICopyable<ColibriGroup>, ITransferableEntity, IPortalRole, IAccessControlled {

	/**
	 * 
	 */
	private static final long serialVersionUID = 8894563444743452199L;
	private static final Logger log = LogManager.getLogger(ColibriGroup.class);
	@ManyToMany(fetch = FetchType.LAZY, mappedBy = "groups")
	private List<ColibriUser> users = new ArrayList<>();
	private Boolean demo = false;
	private Boolean unrestricted = false;
	private String voucherTenant;
	private String tenant;
	private String externalId;
	/**
	 * The members' ids, read when first asked for or when the group is initialized: a portal role's restrictions use
	 * them in threads without a session (AsyncDashboardLoader). Which members a group has is not core's business
	 * ({@link GroupMembers}); null: not read yet.
	 */
	@Transient
	private transient GroupMembers.Ids members;
	@Enumerated(EnumType.STRING)
	private StakeholderType type;
	@Column(columnDefinition = "BOOLEAN DEFAULT true")
	private Boolean accessAnalytics = true;
	@Column(columnDefinition = "BOOLEAN DEFAULT true")
	private Boolean accessEvents = true;
	@Column(columnDefinition = "BOOLEAN DEFAULT false")
	private Boolean accessBillings = false;
	@Column(columnDefinition = "BOOLEAN DEFAULT true")
	private Boolean accessProfile = true;
	@Formula("(select u.username from colibriuser u where u.id = creator_id)")
	private String creatorName;
	@Formula("(select u.username from colibriuser u where u.id = modificator_id)")
	private String modificatorName;

	private void initFromXML(ColibriGroup group, Element element) {
		String groupName = element.getAttributeValue("name");
		String groupType = element.getAttributeValue("type");
		String voucherTenant = element.getAttributeValue("voucherTenant");
		group.setActive(true);
		group.setName(groupName);
		if (groupType != null) {
			group.setType(StakeholderType.valueOf(groupType));
		}
		group.setVoucherTenant(voucherTenant);
		group.setDescription(element.getChildText("description"));
		group.setExternalId(element.getAttributeValue("externalId"));
		group.setDemo(Boolean.valueOf(element.getChildText("demo")));
		group.setUnrestricted(Boolean.valueOf(element.getChildText("unrestricted")));
		group.setAccessAnalytics(Boolean.valueOf(element.getChildText("analytics")));
		group.setAccessEvents(Boolean.valueOf(element.getChildText("events")));
		group.setAccessBillings(Boolean.valueOf(element.getChildText("billings")));
		group.setAccessProfile(Boolean.valueOf(element.getChildText("profile")));
		group.setTenant(element.getChildText("tenant"));
	}

	public List<ColibriUser> getUsers() {
		return users;
	}

	public void setUsers(List<ColibriUser> users) {
		this.users = users;
	}

	@Transient
	@Override
	public Element toXml() throws ExportException {
		return toXml(null);
	}

	/** The group's XML with its members ({@link GroupMembers#writeXml}), read with the entity manager given (null: the request's). */
	@Transient
	public Element toXml(EntityManager manager) throws ExportException {

		log.info("exporting ColibriGroup " + getName());

		Element element = null;
		try {
			element = new Element("producer");
			element.setAttribute("name", getName());
			element.setAttribute("type", getType().toString());

			if (getDescription() != null) {
				Element description = new Element("description");
				element.addContent(description);
				description.addContent(XMLUtil.cdata(getDescription()));
			}

			if (getVoucherTenant() != null && !getVoucherTenant().isEmpty()) {
				element.setAttribute("voucherTenant", getVoucherTenant());
			}

			if (getExternalId() != null && !getExternalId().isEmpty()) {
				element.setAttribute("externalId", getExternalId());
			}

			Extensions.groupMembers().writeXml(this, element, manager);

			createXMLElement("demo", String.valueOf(getDemo()), element);
			createXMLElement("unrestricted", String.valueOf(getUnrestricted()), element);
			createXMLElement("analytics", String.valueOf(getAccessAnalytics()), element);
			createXMLElement("events", String.valueOf(getAccessEvents()), element);
			createXMLElement("billings", String.valueOf(getAccessBillings()), element);
			createXMLElement("profile", String.valueOf(getAccessProfile()), element);
			if (getTenant() != null) {
				createXMLElement("tenant", getTenant(), element);
			}
		} catch (Exception e) {
			log.warn("ColibriGroup.toXml failed: " + Errors.describe(e), e);
			throw new ExportException(e.getMessage());
		}

		return element;
	}

	@Transient
	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		initFromXML(this, element);
		Extensions.groupMembers().readXml(this, element, manager);
		members = null;
	}

	@UIDisplay(pos = 1, display = "User Group", area = "left", link = true, width = "200px", searchable = true)
	@Override
	public String getName() {
		return super.getName();
	}

	private List<ColibriUser> getActiveUsers() {
		List<ColibriUser> activeUsers = new ArrayList<>();
		for (ColibriUser cu : users) {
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

	@UIDisplay(pos = 2, display = "User Group", area = "left", width = "200px", visible = false, searchable = true)
	@Override
	public String getLabel() {
		return super.getLabel();
	}

	@UIDisplay(pos = 99, area = "right", visible = false, searchable = true)
	@Override
	public String getDescription() {
		return super.getDescription();
	}

	@Override
	public int compareTo(ColibriGroup o) {
		if (getName() != null && o != null) {
			try {
				String a = Normalizer.normalize(getName(), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
				String b = Normalizer.normalize(o.getName(), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
				return a.compareToIgnoreCase(b);
			} catch (Exception e) {
				return getName().compareToIgnoreCase(o.getName());
			}
		}
		return 0;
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

	public List<ColibriUser> getAttachedUserList() {
		return getActiveUsers();
	}

	@Override
	public ColibriGroup copyOf() {
		return copyOf(new ColibriGroup());
	}

	@Override
	public <S extends ColibriGroup> S copyOf(S copy) {
		copy.setName(getName());
		copy.setLabel(getLabel());
		copy.setDescription(getDescription());
		copy.setActive(getActive());
		copy.setDemo(getDemo());
		copy.setExternalId(getExternalId());
		copy.setMembers(members);
		copy.setVoucherTenant(getVoucherTenant());
		copy.setUnrestricted(getUnrestricted());
		copy.setType(getType());
		copy.setAccessAnalytics(getAccessAnalytics());
		copy.setAccessEvents(getAccessEvents());
		copy.setAccessBillings(getAccessBillings());
		copy.setAccessProfile(getAccessProfile());
		copy.setTenant(getTenant());
		return copy;
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		// Nothing to do
	}

	@Transient
	@Override
	public Set<ColibriUser> getAllowedUsers() {
		return new HashSet<>();
	}

	@Transient
	public boolean hasAccess(ColibriScope scope, ColibriUser user) {
		return user.hasRole(scope.getCustomerAdminRole());
	}

	public Boolean getDemo() {
		return demo;
	}

	public void setDemo(Boolean demo) {
		this.demo = demo;
	}

	@UIDisplay(pos = 12, display = "Mdt.", area = "center", width = "60px", style = "text-align:right;", visible = false)
	public String getVoucherTenant() {
		return voucherTenant;
	}

	public void setVoucherTenant(String voucherTenant) {
		this.voucherTenant = voucherTenant;
	}

	@UIDisplay(pos = 32, display = "ext.ID", area = "left", styleClass = "gma-align-right", width = "60px", style = "text-align:right;", visible = false)
	public String getExternalId() {
		return externalId;
	}

	public void setExternalId(String externalId) {
		this.externalId = externalId;
	}

	/** The members' ids, read now if not read yet (needs a session then). */
	@Transient
	public GroupMembers.Ids getMembers() {
		if (members == null) {
			members = Extensions.groupMembers().read(this, null);
		}
		return members;
	}

	/** Sets the members' ids as read by the caller; null makes the next {@link #getMembers()} read them again. */
	public void setMembers(GroupMembers.Ids members) {
		this.members = members;
	}

	/** The group has members, or needs none (unrestricted): what makes it a portal group. */
	@Transient
	public boolean hasMembersOrUnrestricted() {
		return Boolean.TRUE.equals(getUnrestricted()) || !getMembers().isEmpty();
	}

	@UIDisplay(pos = 4, display = "#Comp.", area = "left", scope = "pad", styleClass = "gma-align-right", width = "60px", style = "text-align:right;")
	public Integer getNumberOfCompanies() {
		return getMembers().externalIds().size();
	}

	@UIDisplay(pos = 9, display = "#Companies", scope = "pad", styleClass = "gma-align-right", width = "80px", style = "text-align:center;")
	public Integer getAttachedCompanyQuantity() {
		return getNumberOfCompanies();
	}

	@Override
	@Transient
	public List<String> getExternalIds() {
		return new ArrayList<>(getMembers().externalIds());
	}

	@Override
	@Transient
	public List<String> getUniqueExternalIds() {
		List<String> result = new ArrayList<>();
		if (!Boolean.TRUE.equals(getUnrestricted())) {
			result.addAll(getMembers().uniqueExternalIds());
		} else {
			result.add(getTenant());
		}
		return result;
	}

	public Boolean getUnrestricted() {
		return unrestricted;
	}

	public void setUnrestricted(Boolean unrestricted) {
		this.unrestricted = unrestricted;
	}

	@UIDisplay(pos = 10, display = "Type", area = "center", scope = "portal", width = "60px", style = "text-align:right;", visible = true)
	public StakeholderType getType() {
		return type != null ? type : StakeholderType.VA;
	}

	public void setType(StakeholderType type) {
		this.type = type;
	}

	public Boolean getAccessAnalytics() {
		return accessAnalytics;
	}

	public void setAccessAnalytics(Boolean accessAnalytics) {
		this.accessAnalytics = accessAnalytics;
	}

	public Boolean getAccessEvents() {
		return accessEvents;
	}

	public void setAccessEvents(Boolean accessEvents) {
		this.accessEvents = accessEvents;
	}

	public Boolean getAccessBillings() {
		return accessBillings;
	}

	public void setAccessBillings(Boolean accessBillings) {
		this.accessBillings = accessBillings;
	}

	public Boolean getAccessProfile() {
		return accessProfile;
	}

	public void setAccessProfile(Boolean accessProfile) {
		this.accessProfile = accessProfile;
	}

	public String getTenant() {
		return tenant;
	}

	public void setTenant(String tenant) {
		this.tenant = tenant;
	}

	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2:
		case 1:
		case 0: {
			getMembers();
			for (ColibriUser user : getUsers()) {
				Hibernate.initialize(user);
			}
		}
		default:
			break;
		}
	}

}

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

package com.proclos.colibriweb.entity.olap;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.colibriweb.tags.ITaggable;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.hibernate.annotations.Formula;
import org.jdom2.Element;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.DashboardView.DashboardViewType;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.ViewFormats;

import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "dashboard_project_id_idx", columnList = "project_id"), @Index(name = "dashboard_connection_id_idx", columnList = "connection_id") }) // foreign keys: deletes and lookups without a full scan
public class Dashboard extends BaseEntity implements IAccessControlled, ITransferableEntity, ICopyable<Dashboard>, IGroupAccessible, Comparable<Dashboard>, ITaggable {

	private static final Logger log = LogManager.getLogger(Dashboard.class);

	public static enum PortalVisibility {
		NONE, LIVE, ANALYTICS, BILLINGS, EVENTS,
		/** the portal home page: shown there instead of its tiles (PORTAL/home/home.xhtml) */
		HOME
	}

	private static final long serialVersionUID = -8826709518177965046L;
	@Column(nullable = false, unique = false)
	private String name;
	/** The tags ({@link ITaggable}), in the column of the former label. */
	@Column(name = "label")
	private String tags;
	@Column(length = 32768)
	private String description;
	private boolean immutable = false;
	@Column(columnDefinition = "TEXT")
	@Basic(fetch = FetchType.LAZY)
	private String xml;
	@Column(columnDefinition = "TEXT")
	private String stakeholderFilter;
	private Integer sortOrder;
	@Enumerated(EnumType.STRING)
	private StakeholderType audience;
	@Enumerated(EnumType.STRING)
	@Column(name = "producerpage")
	private PortalVisibility groupPage = PortalVisibility.NONE;
	private String numberFormat = LocaleUtil.DEFAULT_NUMBERFORMAT;
	private String language = LocaleUtil.getDefaultLanguage();
	@ManyToMany(fetch = FetchType.LAZY)
	private List<ColibriGroup> viewerGroups = new ArrayList<>();
	@Transient
	private List<DashboardView> views = null;
	@Transient
	private Boolean editMode = false;
	@Transient
	private List<ColibriGroup> dynamicAccessGroups = new ArrayList<>();
	@Formula("(select count(c.id) from component c where c.dashboard_id = id and c.dtype = 111)")
	private Integer chartQuantity;
	@ManyToOne(fetch = FetchType.LAZY)
	private Project project;
	@ManyToOne(fetch = FetchType.LAZY)
	private Connection connection;
	@Formula("(select p.name from project p where p.id = project_id)")
	private String projectName;

	public Dashboard() {
	}

	@Override
	public Dashboard copyOf() {
		return copyOf(new Dashboard());
	}

	@Override
	public <S extends Dashboard> S shallowCopyOf(S copy) {
		copy.setName(getName());
		copy.setTags(getTags());
		copy.setDescription(getDescription());
		copy.setNumberFormat(getNumberFormat());
		copy.setLanguage(getLanguage());
		copy.setProject(getProject());
		copy.setImmutable(isImmutable());
		copy.setXml(getXml());
		copy.setAudience(getAudience());
		copy.setGroupPage(getGroupPage());
		copy.setSortOrder(getSortOrder());
		copy.setStakeholderFilter(getStakeholderFilter());
		copy.getViewerGroups().clear();
		copy.getViewerGroups().addAll(getViewerGroups());
		copy.setConnection(getConnection());
		if (copy.isNew()) {
			copy.getViews().clear();
			copy.getViews().addAll(getViews());
		}
		return copy;
	}

	@Override
	public <S extends Dashboard> S copyOf(S copy) {
		copy = shallowCopyOf(copy);
		copy.getViews().clear();
		for (DashboardView v : getViews()) {
			DashboardView vCopy = v.copyOf();
			vCopy.setDashboard(copy);
			copy.getViews().add(vCopy);
		}
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		try {
			Element element = new Element("dashboard");
			element.setAttribute("name", getName());
			element.setAttribute("immutable", String.valueOf(isImmutable()));
			if (!Boolean.TRUE.equals(getActive())) {
				element.setAttribute("active", "false"); // only an inactive one is marked
			}
			if (getAudience() != null) {
				element.setAttribute("audience", getAudience().toString());
			}
			if (getStakeholderFilter() != null) {
				element.setAttribute("stakeholderFilter", getStakeholderFilter());
			}
			if (getGroupPage() != null) {
				element.setAttribute("producerPage", getGroupPage().toString());
			}
			if (getSortOrder() != null) {
				element.setAttribute("sortOrder", String.valueOf(getSortOrder()));
			}

			if (getProject() != null) {
				element.setAttribute("project", getProject().getName());
			}
			if (getConnection() != null) {
				element.setAttribute("connection", getConnection().getName());
			}
			if (getTags() != null) { // the tags, under the name the attribute had as the dashboard's label
				element.setAttribute("label", getTags());
			}
			if (getDescription() != null) {
				element.setAttribute("description", getDescription());
			}
			if (getNumberFormat() != null) {
				element.setAttribute("numberFormat", getNumberFormat());
			}
			if (getLanguage() != null) {
				element.setAttribute("language", getLanguage());
			}
			Element views = new Element("views");
			element.addContent(views);
			// in the dashboard's order: the import takes the views' order from the document
			List<DashboardView> ordered = new ArrayList<>(getViews());
			ordered.sort(Comparator.comparingInt(DashboardView::getSortOrder));
			for (DashboardView v : ordered) {
				// inactive ones too (marked by Layout.toXml): the restore deletes every dashboard view the file lacks
				if (v.getComponentXML() != null && (!v.getCharts().isEmpty() || DashboardViewType.FILTER.equals(v.getViewType()))) {
					views.addContent(v.toXml());
				}
			}
			element.addContent(toAccessXML());
			return element;

		} catch (Exception e) {
			log.warn("Dashboard.toXml failed: " + Errors.describe(e), e);
			throw new ExportException(e.getMessage());
		}
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			setModificationDate(Instant.now());
			setActive(!"false".equals(element.getAttributeValue("active")));
			String name = element.getAttributeValue("name");
			String audience = element.getAttributeValue("audience");
			setAudience(audience != null ? StakeholderType.valueOf(audience.toUpperCase()) : null); // a restore over an existing one replaces it
			String groupPage = element.getAttributeValue("producerPage");
			setGroupPage(groupPage != null ? PortalVisibility.valueOf(groupPage.toUpperCase()) : PortalVisibility.NONE);
			String sortOrder = element.getAttributeValue("sortOrder");
			setSortOrder(sortOrder != null ? Integer.valueOf(sortOrder) : null);
			setStakeholderFilter(element.getAttributeValue("stakeholderFilter"));
			if (manager.createQuery("from Dashboard d where d.name = :name", Dashboard.class).setParameter("name", name).getResultList().size() == 0) {
				setName(name);
			} else {
				if (getName() == null) {
					setName(name + "_" + DateTimeFormatter.ofPattern("yyMMddHHmm").format(LocalDateTime.now()));
				}
			}
			if (getProject() == null) { // import from non project scope
				String project = element.getAttributeValue("project");
				if (project != null) {
					try {
						Project p = manager.createQuery("from Project where name = :name", Project.class).setParameter("name", project).getSingleResult();
						setProject(p);
					} catch (Exception e) {
						throw new ImportException("Project " + project + " not found.");
					}
				}
				String connectionName = element.getAttributeValue("connection");
				if (connectionName != null) {
					setConnection(find(getProject().getConnections(), connectionName));
				}
			}
			setDescription(element.getAttributeValue("description"));
			setImmutable(Boolean.valueOf(element.getAttributeValue("immutable")));
			setTags(element.getAttributeValue("label"));
			if (element.getAttributeValue("numberFormat") != null) {
				setNumberFormat(element.getAttributeValue("numberFormat"));
			}
			if (element.getAttributeValue("language") != null) {
				setLanguage(element.getAttributeValue("language"));
			}
			if (getId() == null) { // force id, since we need one
				manager.persist(this);
			}
			Element views = element.getChild("views");
			if (views != null) {
				List<DashboardView> existingViews = new ArrayList<>(getViews());
				getViews().clear();
				for (Element c : views.getChildren("view")) {
					DashboardView v = provide(existingViews, c.getAttributeValue("name"), new DashboardView(), manager);
					existingViews.remove(v);
					Element charts = c.getChild("charts");
					boolean hasCharts = charts != null && charts.getChildren().size() > 0;
					String viewType = c.getAttributeValue("viewType");
					boolean isFilter = DashboardViewType.FILTER.toString().equals(viewType);
					if (hasCharts || isFilter) {
						v.setDashboard(this);
						v.setConnection(this.getConnection());
						v.setProject(getProject());
						v.fromXml(c, manager);
						// the views' order is the document's, also for views kept from an earlier (possibly partial) import
						v.setSortOrder(getViews().size());
						getViews().add(v);
					}
				}
				for (DashboardView v : existingViews) {
					new SyncUtil(manager, getCreator()).preRemoveComponent(v);
					manager.createNativeQuery("delete from component where id = :id").setParameter("id", v.getId()).executeUpdate();
				}
			}
			if (getFilterView().isEmpty()) {
				// KJUB's dashboard needs its filter view (viewType FILTER); an export leaves it out until it has a layout
				// (toXml: componentXML), so a dashboard import or project restore adds it
				manager.persist(ensureFilters());
			}
			fromAccessXML(element.getChild("access"), manager);
		} catch (Exception e) {
			log.warn("Dashboard.fromXml failed: " + Errors.describe(e), e);
			throw new ImportException(e.getMessage());
		} finally {
		}
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		Set<ColibriUser> set = new HashSet<>();
		for (ColibriGroup g : getViewerGroups()) {
			set.addAll(g.getUsers());
		}
		for (ColibriGroup g : dynamicAccessGroups) {
			set.addAll(g.getUsers());
		}
		set.addAll(getProject().getAllowedUsers());
		return set;
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return user != null && (user.isInAnyGroup(getViewerGroups()) || user.isInAnyGroup(dynamicAccessGroups)
				|| (getProject() != null && getProject().isAllowed(user)));
	}

	@UIDisplay(pos = 2, display = "Description", area = "left", searchable = true)
	public String getDescription() {
		return description;
	}

	@Override
	public String getLabel() {
		return name;
	}

	@Override
	@UIDisplay(pos = 7, display = "Tags", type = "tags", searchable = true, width = "150px")
	public String getTags() {
		return tags;
	}

	@Override
	public void setTags(String tags) {
		this.tags = tags;
	}

	@Override
	@UIDisplay(pos = 1, display = "Dashboard", area = "left", styleClass = "link", link = true, searchable = true, width = "300px")
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public boolean isImmutable() {
		return immutable;
	}

	public void setImmutable(boolean immutable) {
		this.immutable = immutable;
	}

	@Override
	public List<ColibriGroup> getViewerGroups() {
		return viewerGroups;
	}

	@Transient
	public String getViewerGroupsAsString() {
		Set<ColibriGroup> groups = new LinkedHashSet<>();
		for (ColibriGroup g : getViewerGroups()) {
			if (g.getActive()) {
				groups.add(g);
			}
		}
		for (ColibriGroup g : dynamicAccessGroups) {
			if (g.getActive()) {
				groups.add(g);
			}
		}
		List<ColibriGroup> sortedGroups = new ArrayList<>(groups);
		Collections.sort(sortedGroups);
		return sortedGroups.stream().map(ColibriGroup::getName).reduce((a, b) -> a + ", " + b).orElse("");
	}

	public void setViewerGroups(List<ColibriGroup> viewerGroups) {
		this.viewerGroups = viewerGroups;
	}

	public String getViewersAsString() {
		Set<ColibriUser> users = new LinkedHashSet<>();
		for (ColibriGroup g : getViewerGroups()) {
			if (g.getActive()) {
				for (ColibriUser u : g.getUsers()) {
					if (u.getActive()) {
						users.add(u);
					}
				}
			}
		}
		List<ColibriUser> sortedUsers = new ArrayList<>(users);
		Collections.sort(sortedUsers);
		return sortedUsers.stream().map(ColibriUser::getName).reduce((a, b) -> a + ", " + b).orElse("");
	}

	public String getXml() {
		return xml;
	}

	public void setXml(String xml) {
		this.xml = xml;
	}

	@UIDisplay(pos = 99, styleClass = "gma-align-center number", display = "#", area = "right", width = "20px", style = "text-align:center;")
	public Integer getChartQuantity() {
		return chartQuantity;
	}

	public void setChartQuantity(Integer chartQuantity) {
		this.chartQuantity = chartQuantity;
	}

	@UIDisplay(pos = 3, display = "Project", width = "150px", searchable = true)
	public String getProjectName() {
		return projectName;
	}

	public void setProjectName(String projectName) {
		this.projectName = projectName;
	}

	public Project getProject() {
		return project;
	}

	public void setProject(Project project) {
		this.project = project;
	}

	public Integer getSortOrder() {
		return sortOrder != null ? sortOrder : 0;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	@UIDisplay(pos = 6, display = "Audience", visible = true, scope = "portal", styleClass = "gma-align-left", width = "200px", searchable = true)
	public String getStakeholderFilter() {
		return stakeholderFilter;
	}

	public void setStakeholderFilter(String stakeholderFilter) {
		this.stakeholderFilter = stakeholderFilter;
	}

	@UIDisplay(pos = 5, display = "Page", scope = "portal", styleClass = "gma-align-left", width = "80px", visible = true, searchable = true)
	public PortalVisibility getGroupPage() {
		return groupPage;
	}

	public void setGroupPage(PortalVisibility groupPage) {
		this.groupPage = groupPage;
	}

	@Override
	public int compareTo(Dashboard comp) {
		return getName().compareToIgnoreCase(comp.getName());
	}

	public Boolean getEditMode() {
		return editMode;
	}

	public void setEditMode(Boolean editMode) {
		this.editMode = editMode;
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2: {
			getViews().stream().forEach(c -> c.initialize(2));
			if (getConnection() != null) {
				getConnection().initialize(2);
			}
		}
		case 1:
		case 0:
			getAllowedUsers();
		default:
			break;
		}
	}

	public List<DashboardView> getViews() {
		if (views == null) {
			views = getEntityManager().createQuery("from DashboardView v where v.dashboard.id = :id order by v.sortOrder, v.id", DashboardView.class).setParameter("id", getId())
					.getResultList();
		}
		return views;
	}

	public void setViews(List<DashboardView> views) {
		this.views = views;
	}

	public Optional<DashboardView> getFilterView() {
		return getViews().stream().filter(v -> DashboardViewType.FILTER.equals(v.getViewType())).findFirst();
	}

	public Connection getConnection() {
		return connection;
	}

	public void setConnection(Connection connection) {
		this.connection = connection;
	}

	@UIDisplay(pos = 4, display = "For", visible = true, scope = "portal", styleClass = "gma-align-left", width = "50px")
	public StakeholderType getAudience() {
		return audience != null ? audience : StakeholderType.NONE;
	}

	public void setAudience(StakeholderType audience) {
		this.audience = audience;
	}

	public Boolean getGroupShared() {
		return !PortalVisibility.NONE.equals(getGroupPage()) && !StakeholderType.NONE.equals(getAudience());
	}

	public String getNumberFormat() {
		return numberFormat;
	}

	public void setNumberFormat(String numberFormat) {
		this.numberFormat = numberFormat;
	}

	public CellFormat getViewFormat() {
		return ViewFormats.getInstance().getCellFormat(getNumberFormat());
	}

	public void setViewFormat(CellFormat viewFormat) {
		if (viewFormat == null) {
			setNumberFormat(null);
		} else {
			setNumberFormat(viewFormat.getRawPattern());
		}
	}

	public String getLanguage() {
		return language != null ? language : LocaleUtil.getDefaultLanguage();
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	public Locale getLocale() {
		return LocaleUtil.getInstance().getLocale(getLanguage());
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		if (context != null && context.getProject() != null) {
			this.setProject(context.getProject());
		}
		if (context != null && context.getConnection() != null) {
			this.setConnection(context.getConnection());
		}
	}

	public DashboardView ensureFilters() {
		if (!getFilterView().isPresent()) {
			DashboardView view = new DashboardView();
			view.setViewType(DashboardViewType.FILTER);
			view.setProject(getProject());
			view.setDashboard(this);
			view.setConnection(getConnection());
			view.setComponentXML(getXml());
			view.setName(getName() + DashboardViewType.FILTER);
			getViews().add(view);
		}
		return getFilterView().orElse(null);
	}

	public void preparePersist(EntityManager manager) {
		setProject(HibernateUtil.getManagedReference(manager, getProject()));
		setConnection(HibernateUtil.getManagedReference(manager, getConnection()));
		if (isNew()) {
			manager.persist(this);
			UndoRecorder.created(this); // before its Views, which are part of it
		}
		// --- loop over charts --------------------------------------
		int i = 0;
		// handle objects with temporary ids
		for (DashboardView v : getViews()) {
			v.preparePersist(manager, true);
			i += v.getCharts().size();
		}
		setChartQuantity(i);
	}

	public String getGroupResolver() {
		return getStakeholderFilter();
	}

	public void setDynamicGroups(List<ColibriGroup> groups) {
		dynamicAccessGroups = groups;
	}

	public List<ColibriGroup> getDynamicGroups() {
		return dynamicAccessGroups;
	}

	@Override
	public String getAccessLabel() {
		return "dashboard " + getName();
	}
}

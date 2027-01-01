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

import com.proclos.colibriweb.tags.ITaggable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.SQLRestriction;
import org.jdom2.Text;
import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.ISelectionItem;
import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.util.EntityUtil;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.IGroupAccessible;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.rules.NamingRules;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Transient;

@Entity
public class Project extends BaseEntity implements IAccessControlled, ICopyable<Project>, IGroupAccessible, ITransferableEntity, ITaggable {

	/**
	 * 
	 */
	private static final long serialVersionUID = -5702512326182071146L;

	private String name;
	@Column(columnDefinition = "TEXT")
	private String description;
	/**
	 * The domain guide for AI models (plan ai-mcp-integration §7.7): Markdown written by the project's designers on what its
	 * data mean beyond names and types (abbreviations, which measure answers which question, sign conventions). Served by the
	 * KJUB MCP server with the project's cubes; carried by project backups as the header "guide".
	 */
	@Column(columnDefinition = "TEXT")
	private String guide;
	private String contactPerson;
	private String tags;
	private String contactOnError;
	@OneToMany(fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderColumn(name = "position")
	@BatchSize(size = 50)
	private List<Variable> variables = new ArrayList<Variable>();
	@BatchSize(size = 10)
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@SQLRestriction(value = "dtype=" + ComponentTypes.CONNECTION)
	private List<Connection> connections = new ArrayList<Connection>();
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@SQLRestriction(value = "dtype=" + ComponentTypes.EXTRACT)
	@BatchSize(size = 10)
	private List<Extract> extracts = new ArrayList<Extract>();
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@SQLRestriction(value = "dtype=" + ComponentTypes.TRANSFORM)
	@BatchSize(size = 10)
	private List<Transform> transforms = new ArrayList<Transform>();
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@SQLRestriction(value = "dtype=" + ComponentTypes.LOAD)
	@BatchSize(size = 10)
	private List<Load> loads = new ArrayList<Load>();
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@SQLRestriction(value = "dtype=" + ComponentTypes.JOB)
	@BatchSize(size = 10)
	private List<Job> jobs = new ArrayList<Job>();
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@SQLRestriction(value = "dtype=" + ComponentTypes.VIEW + " and connection_id is not null")
	private List<View> views = new ArrayList<View>();
	@ManyToMany(fetch = FetchType.LAZY)
	private List<ColibriGroup> viewerGroups = new ArrayList<>();
	@OneToMany(fetch = FetchType.LAZY, mappedBy = "project", cascade = { CascadeType.REFRESH })
	@BatchSize(size = 10)
	private List<Dashboard> dashboards = new ArrayList<>();
	@Formula("(select count(c.id) from component c where c.project_id = id and c.dtype = 101)")
	private Integer viewQuantity;
	@Formula("(select count(c.id) from component c where c.project_id = id and c.dtype = 1 and c.type = 'Olap')")
	private Integer connectionQuantity;
	@Formula("(select count(c.id) > 0 from component c where c.project_id = id and c.dType < 100 and c.type != 'Olap')")
	private Boolean etlProject;
	@Transient
	private transient List<Job> scheduledByImport = new ArrayList<>();
	private transient List<Job> pendingByImport = new ArrayList<>();
	private transient List<String> scheduleNotes = new ArrayList<>();
	private transient ScheduleImport scheduleImport = ScheduleImport.guarded;

	/**
	 * How an import treats the schedules of a project file's jobs (manual, service, interval). {@code guarded} (the
	 * default): a new job comes in manual with the file's interval and service flag, and is marked pending clearance when
	 * the file runs it by itself; an existing job keeps this installation's schedule. {@code file}: every job takes the
	 * file's schedule, new or existing (a missing interval is created).
	 */
	public enum ScheduleImport {
		guarded, file;

		/** The mode of a parameter value, {@code guarded} when empty; null if it names none. */
		public static ScheduleImport parse(String value) {
			if (value == null || value.isBlank()) {
				return guarded;
			}
			for (ScheduleImport mode : values()) {
				if (mode.name().equalsIgnoreCase(value.trim())) {
					return mode;
				}
			}
			return null;
		}
	}

	public List<Connection> getConnections() {
		return connections;
	}

	public String getContactOnError() {
		return contactOnError;
	}

	public String getContactPerson() {
		return contactPerson;
	}

	@UIDisplay(pos = 2, searchable = true)
	public String getDescription() {
		return description;
	}

	public List<Extract> getExtracts() {
		return extracts;
	}

	public List<Job> getJobs() {
		return jobs;
	}

	public List<Load> getLoads() {
		return loads;
	}

	@Override
	@UIDisplay(pos = 1, link = true, styleClass = "link", area = "left", display = "Project", width = "300px", searchable = true)
	public String getName() {
		return name;
	}

	public List<Connection> getOlapConnections() {
		List<Connection> result = new ArrayList<>();
		for (Connection c : getConnections()) {
			if (c.isOlap()) {
				result.add(c);
			}
		}
		return result;
	}

	/** The project's ETL part as the engine gets it: active components only. */
	public Element getETLXML() throws ExportException {
		return getETLXML(false);
	}

	/**
	 * The project's ETL part; withInactive (backups): inactive components too, marked {@code active="false"}, since a restore
	 * deletes every component the file lacks.
	 */
	public Element getETLXML(boolean withInactive) throws ExportException {
		Element root = new Element("project");
		root.setAttribute("name", getName() != null ? getName() : "newProject");
		if (getCreator() != null) {
			createXMLElement("creator", getCreator().getUsername(), root);
		}
		if (getDescription() != null) {
			Element headers = new Element("headers");
			root.addContent(headers);
			Element header = new Element("header");
			header.setAttribute("name", "comment");
			headers.addContent(header);
			Element comment = new Element("comment");
			header.addContent(comment);
			Text cdata = XMLUtil.cdata(getDescription());
			comment.addContent(cdata);
		}
		Element variables = getVariableXML();
		Element connections = new Element("connections");
		Element extracts = new Element("extracts");
		Element transforms = new Element("transforms");
		Element loads = new Element("loads");
		Element jobs = new Element("jobs");
		root.addContent(variables);
		root.addContent(connections);
		root.addContent(extracts);
		root.addContent(transforms);
		root.addContent(loads);
		root.addContent(jobs);
		try {
			addETLComponents(connections, getConnections(), withInactive);
			addETLComponents(extracts, getExtracts(), withInactive);
			addETLComponents(transforms, getTransforms(), withInactive);
			addETLComponents(loads, getLoads(), withInactive);
			addETLComponents(jobs, getJobs(), withInactive);
		} catch (ExportException e) {
			throw e;
		} catch (Exception e) {
			// before: printed and swallowed, so an export (backup, project merge) could be incomplete without anyone noticing
			throw new ExportException("Project " + getName() + " not exported completely: " + com.proclos.etl.core.util.Errors.describe(e), e);
		}
		return root;
	}

	private static void addETLComponents(Element section, List<? extends Component> components, boolean withInactive) throws ExportException {
		for (Component c : sortedById(components)) { // a stable order: two exports of one project can be compared
			Element element = null;
			if (Boolean.TRUE.equals(c.isExportable())) {
				element = c.toXml();
			} else if (withInactive && c.getComponentXML() != null) {
				element = c.toXml();
				element.setAttribute("active", "false");
			}
			if (element != null) {
				if (withInactive) { // backups: the tags (always written, empty for none, so an import can tell them from an older file)
					element.setAttribute("tags", c.getTags() != null ? c.getTags() : "");
					if (c instanceof Job job) { // and a job's schedule (since 2026-10-23; taken by a job new to the target only)
						if (job.getInterval() != null) {
							element.setAttribute("schedule", job.getInterval().getName());
							if (job.getInterval().getLabel() != null) {
								element.setAttribute("scheduleLabel", job.getInterval().getLabel());
							}
						}
						element.setAttribute("manual", String.valueOf(!Boolean.FALSE.equals(job.getIsManual())));
						element.setAttribute("service", String.valueOf(Boolean.TRUE.equals(job.getIsService())));
					}
				}
				section.addContent(element);
			}
		}
	}

	public Element getOlapXML() throws ExportException {
		try {
			Element olap = new Element("olap");
			for (Connection c : sortedById(getOlapConnections())) {
				Element connection = new Element("connection");
				olap.addContent(connection);
				connection.setAttribute("nameref", c.getName()); // reference to an ETL connection
				Element dimensions = new Element("dimensions");
				connection.addContent(dimensions);
				for (ManagedDimension d : c.getDimensions()) {
					dimensions.addContent(d.toXml());
				}
				Element views = new Element("views");
				connection.addContent(views);
				// in id order: views or dashboards of the same name are paired in this order on import
				for (View v : sortedById(getViews())) {
					// inactive views too (marked in Layout.toXml): a restore deletes every view the file lacks
					if (v.getComponentXML() != null && Objects.equals(v.getConnection().getId(), c.getId())) {
						views.addContent(v.toXml());
					}
				}
				Element dashboards = new Element("dashboards");
				connection.addContent(dashboards);
				for (Dashboard d : sortedById(getDashboards())) {
					// inactive ones too (marked in Dashboard.toXml): a restore deletes every dashboard the file lacks
					if (d.getConnection() != null && Objects.equals(d.getConnection().getId(), c.getId())) {
						dashboards.addContent(d.toXml());
					}
				}
			}
			return olap;
		} catch (Exception e) {
			throw new ExportException("OLAP part of project " + getName() + " not exported: " + com.proclos.etl.core.util.Errors.describe(e), e);
		}
	}

	/** A copy in id order (new, unsaved ones last). */
	private static <T extends BaseEntity> List<T> sortedById(List<T> list) {
		List<T> sorted = new ArrayList<>(list);
		sorted.sort(java.util.Comparator.comparing(BaseEntity::getId, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
		return sorted;
	}

	@Override
	@UIDisplay(pos = 5, display = "Tags", type = "tags", searchable = true, area = "right", width = "150px")
	public String getTags() {
		return tags;
	}

	@Override
	public void setTags(String tags) {
		this.tags = tags;
	}

	public List<Transform> getTransforms() {
		return transforms;
	}

	public List<Variable> getVariables() {
		return variables;
	}

	public Element getVariableXML() throws ExportException {
		Element variables = new Element("variables");
		for (Variable variable : getVariables()) {
			Element v = variable.toXml();
			variables.addContent(v);
		}
		return variables;
	}

	public List<View> getViews() {
		return views;
	}

	public void setConnections(List<Connection> connections) {
		this.connections = connections;
	}

	public void setContactOnError(String contactOnError) {
		this.contactOnError = contactOnError;
	}

	public void setContactPerson(String contactPerson) {
		this.contactPerson = contactPerson;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public String getGuide() {
		return guide;
	}

	public void setGuide(String guide) {
		this.guide = guide;
	}

	public boolean hasGuide() {
		return guide != null && !guide.isBlank();
	}

	public void setExtracts(List<Extract> extracts) {
		this.extracts = extracts;
	}

	public void setJobs(List<Job> jobs) {
		this.jobs = jobs;
	}

	public void setLoads(List<Load> loads) {
		this.loads = loads;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	public void setTransforms(List<Transform> transforms) {
		this.transforms = transforms;
	}

	public void setVariables(List<Variable> variables) {
		this.variables = variables;
	}

	public void setViews(List<View> views) {
		this.views = views;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		Set<ColibriUser> set = new HashSet<>();
		for (ColibriGroup g : getViewerGroups()) {
			set.addAll(g.getUsers());
		}
		if (getCreator() != null) {
			set.add(getCreator());
		}
		return set;
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return user != null && (user.equals(getCreator()) || user.isInAnyGroup(getViewerGroups()));
	}

	@Override
	public List<ColibriGroup> getViewerGroups() {
		return viewerGroups;
	}

	public void setViewerGroups(List<ColibriGroup> viewerGroups) {
		this.viewerGroups = viewerGroups;
	}

	private <T extends ISelectionItem> T findCopy(String name, List<T> list) {
		for (T c : list) {
			if (c.getName().equals(name)) {
				return c;
			}
		}
		return null;
	}

	@Override
	public Project copyOf() {
		return copyOf(new Project());
	}

	@Override
	public <S extends Project> S shallowCopyOf(S copy) {
		copy.setActive(this.getActive());
		copy.setContactOnError(this.getContactOnError());
		copy.setContactPerson(this.getContactPerson());
		copy.setDescription(this.getDescription());
		copy.setGuide(this.getGuide());
		copy.setTags(this.getTags());
		copy.setName(this.getName());
		copy.setCreator(getCreator());
		copy.getViewerGroups().clear();
		copy.getViewerGroups().addAll(this.getViewerGroups());
		copy.getVariables().clear();
		copy.getVariables().addAll(getVariables());
		if (copy.isNew()) {
			copy.getConnections().clear();
			copy.getConnections().addAll(getConnections());
			copy.getExtracts().clear();
			copy.getExtracts().addAll(getExtracts());
			copy.getTransforms().clear();
			copy.getTransforms().addAll(getTransforms());
			copy.getLoads().clear();
			copy.getLoads().addAll(getLoads());
			copy.getJobs().clear();
			copy.getJobs().addAll(getJobs());
			copy.getViews().clear();
			copy.getViews().addAll(getViews());
			copy.getDashboards().clear();
			copy.getDashboards().addAll(getDashboards());
		}
		return copy;
	}

	@Override
	public <S extends Project> S copyOf(S copy) {
		copy = shallowCopyOf(copy);
		copy.getVariables().clear();
		for (Variable v : getVariables()) {
			Variable cv = v.copyOf();
			copy.getVariables().add(cv);
		}
		copy.getConnections().clear();
		for (Connection c : getConnections()) {
			Connection cc = c.copyOf();
			cc.setProject(copy);
			copy.getConnections().add(cc);
		}
		copy.getExtracts().clear();
		for (Extract e : getExtracts()) {
			Extract ce = e.copyOf();
			ce.setProject(copy);
			copy.getExtracts().add(ce);
		}
		copy.getTransforms().clear();
		for (Transform t : getTransforms()) {
			Transform tc = t.copyOf();
			tc.setProject(copy);
			copy.getTransforms().add(tc);
		}
		copy.getLoads().clear();
		for (Load l : getLoads()) {
			Load cl = l.copyOf();
			cl.setProject(copy);
			copy.getLoads().add(cl);
		}
		copy.getJobs().clear();
		for (Job j : getJobs()) {
			Job cj = j.copyOf();
			cj.setProject(copy);
			copy.getJobs().add(cj);
		}
		copy.getViews().clear();
		for (View v : getViews()) {
			View cv = v.copyOf();
			cv.setProject(copy);
			cv.setConnection(findCopy(v.getConnection().getName(), copy.getConnections()));
			// fix dimension of view local dynamic element
			for (DynamicElement de : cv.getDynamicElements()) {
				de.setDimension(findCopy(de.getDimension().getName(), cv.getConnection().getDimensions()));
			}
			copy.getViews().add(cv);
		}
		copy.getDashboards().clear();
		for (Dashboard d : getDashboards()) {
			if (d.getConnection() != null) { // if valid
				Dashboard cd = d.copyOf();
				cd.setProject(copy);
				Connection copyConn = findCopy(d.getConnection().getName(), copy.getConnections());
				cd.setConnection(copyConn);
				for (DashboardView v : cd.getViews()) {
					v.setProject(copy);
					v.setConnection(copyConn);
				}
				copy.getDashboards().add(cd);
			}
		}
		return copy;
	}

	/**
	 * The project as its XML view shows and imports it: the ETL part with what is inactive and the project's own flags. An import
	 * deletes the components the XML lacks and sets the active flag and the contacts itself when the XML doesn't name them.
	 */
	public Element toEditorXML() throws ExportException {
		Element project = getETLXML(true);
		// the project's own flag, tags and contacts (not part of the ETL schema, read by fromXml only)
		project.setAttribute("active", String.valueOf(!Boolean.FALSE.equals(getActive())));
		project.setAttribute("tags", getTags() != null ? getTags() : "");
		project.setAttribute("contactPerson", getContactPerson() != null ? getContactPerson() : "");
		project.setAttribute("contactOnError", getContactOnError() != null ? getContactOnError() : "");
		return project;
	}

	@Override
	public Element toXml() throws ExportException {
		Element project = toEditorXML();
		// the guide for AI models: always written (empty for none), so a restore removes one the file lacks
		Element guideElement = new Element("guide");
		if (hasGuide()) {
			guideElement.setText(getGuide()); // escaped text, not CDATA: a guide may contain "]]>"
		}
		project.addContent(guideElement);
		project.addContent(getOlapXML());
		project.addContent(toAccessXML());
		return project;
	}

	/** The job interval of that cron expression, created (with the file's label) when this installation has none. */
	private static FetchInterval fetchInterval(String cron, String label, EntityManager manager) {
		List<FetchInterval> found = manager.createQuery("from FetchInterval where name = :name", FetchInterval.class).setParameter("name", cron)
				.getResultList();
		if (!found.isEmpty()) {
			return found.get(0);
		}
		FetchInterval interval = new FetchInterval();
		interval.setName(cron);
		interval.setLabel(label != null && !label.isBlank() ? label : cron);
		manager.persist(interval);
		return interval;
	}

	/**
	 * A job's schedule from the file. Guarded: only a new job takes the file's interval and service flag, always manual,
	 * and pending clearance when the file runs it by itself; an existing job keeps its own, so that installations can run
	 * different schedules (production-readiness B2, A5), noted when the file's differs. File: every job takes the file's.
	 */
	private void importSchedule(Job job, boolean isNew, String schedule, String scheduleLabel, String manual, String service,
			EntityManager manager) {
		FetchInterval interval = schedule != null && !schedule.isBlank() ? fetchInterval(schedule, scheduleLabel, manager) : null;
		boolean fileService = "true".equals(service);
		boolean fileManual = !"false".equals(manual) || (interval == null && !fileService);
		boolean fileRunsByItself = !fileManual && (fileService || interval != null);
		if (scheduleImport == ScheduleImport.file) {
			boolean changed = isNew || !EntityUtil.equalsEntity(job.getInterval(), interval) || !Boolean.valueOf(fileManual).equals(job.getIsManual())
					|| !Boolean.valueOf(fileService).equals(job.getIsService());
			job.setInterval(interval);
			job.setIsManual(fileManual);
			job.setIsService(fileService);
			job.setPendingClearance(null);
			if (changed) {
				scheduledByImport.add(job);
			}
		} else if (isNew) {
			job.setInterval(interval);
			job.setIsManual(true);
			job.setIsService(fileService);
			job.setPendingClearance(fileRunsByItself ? Boolean.TRUE : null);
			if (fileRunsByItself) {
				pendingByImport.add(job);
			}
		} else {
			String here = job.describeOwnRun();
			boolean runsHere = !Boolean.TRUE.equals(job.getIsManual()) && here != null;
			if (fileRunsByItself != runsHere || !EntityUtil.equalsEntity(job.getInterval(), interval)
					|| fileService != Boolean.TRUE.equals(job.getIsService())) {
				Job fromFile = new Job();
				fromFile.setInterval(interval);
				fromFile.setIsService(fileService);
				String there = fileRunsByItself ? fromFile.describeOwnRun() : "manual";
				scheduleNotes.add("job " + job.getName() + " keeps this installation's schedule (" + (runsHere ? here : "manual") + "); the file's: " + there);
			}
		}
	}

	/** Jobs whose schedule the last {@link #fromXml} set from the file: the scheduler is to follow them (SyncUtil). */
	public List<Job> getScheduledByImport() {
		return scheduledByImport;
	}

	/** New jobs the last {@link #fromXml} made manual although the file runs them by itself (guarded mode). */
	public List<Job> getPendingByImport() {
		return pendingByImport;
	}

	/** Existing jobs of the last {@link #fromXml} that kept a schedule other than the file's (guarded mode). */
	public List<String> getScheduleNotes() {
		return scheduleNotes;
	}

	public void setScheduleImport(ScheduleImport scheduleImport) {
		this.scheduleImport = scheduleImport != null ? scheduleImport : ScheduleImport.guarded;
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text;
	}

	/** Tags from a project file, put on the tag list as the UI would; a word that can't be a tag fails the import. */
	private static String importTags(String text, EntityManager manager) throws ImportException {
		try {
			return com.proclos.colibriweb.tags.Tags.register(manager, text);
		} catch (IllegalArgumentException e) {
			throw new ImportException(e.getMessage());
		}
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		// components are matched by name: of two with the same name the second would silently overwrite the first
		List<String> duplicates = NamingRules.duplicateComponents(element);
		if (!duplicates.isEmpty()) {
			throw new ImportException(String.join("; ", duplicates));
		}
		TransferableContext context = new TransferableContext();
		context.setProject(this);
		// active and tags of the project: taken when the file has them (files before 2026-10-21 don't: the target keeps its own)
		if (element.getAttribute("active") != null) {
			setActive(!"false".equals(element.getAttributeValue("active")));
			element.removeAttribute("active");
		}
		if (element.getAttribute("tags") != null) {
			setTags(importTags(element.getAttributeValue("tags"), manager));
			element.removeAttribute("tags");
		}
		// contacts: taken when the file has them (files before 2026-10-23 don't: the import's default, the importing user,
		// stays); empty for none
		if (element.getAttribute("contactPerson") != null) {
			setContactPerson(blankToNull(element.getAttributeValue("contactPerson")));
			element.removeAttribute("contactPerson");
		}
		if (element.getAttribute("contactOnError") != null) {
			setContactOnError(blankToNull(element.getAttributeValue("contactOnError")));
			element.removeAttribute("contactOnError");
		}
		// the guide: taken when the file has it (files before 2026-11-28 don't: the target keeps its own); empty for none
		Element guideElement = element.getChild("guide");
		if (guideElement != null) {
			setGuide(blankToNull(guideElement.getText()));
			element.removeChild("guide");
		}
		String creatorName = element.getChildText("creator");
		if (creatorName != null) {
			List<ColibriUser> creators = manager.createQuery("from ColibriUser where username = :username", ColibriUser.class)
					.setParameter("username", creatorName).getResultList();
			if (!creators.isEmpty()) {
				setCreator(creators.get(0));
			}
		}
		// header
		Element headers = element.getChild("headers");
		if (headers != null) {
			List<Element> headerList = headers.getChildren("header");
			for (Element h : headerList) {
				if ("comment".equals(h.getAttributeValue("name"))) {
					setDescription(h.getChildText("comment"));
				}
			}
		}
		// add variables
		Element variablesElement = element.getChild("variables");
		getVariables().clear(); // always use new variables because of orphan removal problem
		if (variablesElement != null) {
			List<Element> variables = variablesElement.getChildren("variable");
			for (Element variable : variables) {
				Variable v = new Variable();
				v.setName(variable.getAttributeValue("name"));
				v.fromXml(variable, manager);
				getVariables().add(v);
			}
		}
		Element connections = element.getChild("connections");
		if (connections != null) {
			for (Element c : connections.getChildren()) {
				Connection connection = provide(getConnections(), c.getAttributeValue("name"), new Connection(), manager);
				connection.applyImportContext(context);
				boolean active = !"false".equals(c.getAttributeValue("active"));
				c.removeAttribute("active");
				String tags = c.getAttributeValue("tags");
				c.removeAttribute("tags");
				connection.fromXml(c, manager);
				connection.setActive(active);
				if (tags != null) {
					connection.setTags(importTags(tags, manager));
				}
			}
		}
		Element extracts = element.getChild("extracts");
		if (extracts != null) {
			for (Element e : extracts.getChildren()) {
				Extract component = provide(getExtracts(), e.getAttributeValue("name"), new Extract(), manager);
				component.applyImportContext(context);
				boolean active = !"false".equals(e.getAttributeValue("active"));
				e.removeAttribute("active");
				String tags = e.getAttributeValue("tags");
				e.removeAttribute("tags");
				component.fromXml(e, manager);
				component.setActive(active);
				if (tags != null) {
					component.setTags(importTags(tags, manager));
				}
			}
		}
		Element transforms = element.getChild("transforms");
		if (transforms != null) {
			for (Element t : transforms.getChildren()) {
				Transform component = provide(getTransforms(), t.getAttributeValue("name"), new Transform(), manager);
				component.applyImportContext(context);
				boolean active = !"false".equals(t.getAttributeValue("active"));
				t.removeAttribute("active");
				String tags = t.getAttributeValue("tags");
				t.removeAttribute("tags");
				component.fromXml(t, manager);
				component.setActive(active);
				if (tags != null) {
					component.setTags(importTags(tags, manager));
				}
			}
		}
		Element loads = element.getChild("loads");
		if (loads != null) {
			for (Element l : loads.getChildren()) {
				Load component = provide(getLoads(), l.getAttributeValue("name"), new Load(), manager);
				component.applyImportContext(context);
				boolean active = !"false".equals(l.getAttributeValue("active"));
				l.removeAttribute("active");
				String tags = l.getAttributeValue("tags");
				l.removeAttribute("tags");
				component.fromXml(l, manager);
				component.setActive(active);
				if (tags != null) {
					component.setTags(importTags(tags, manager));
				}
			}
		}
		Element jobs = element.getChild("jobs");
		scheduledByImport.clear();
		pendingByImport.clear();
		scheduleNotes.clear();
		if (jobs != null) {
			for (Element j : jobs.getChildren()) {
				boolean isNew = find(getJobs(), j.getAttributeValue("name")) == null;
				Job component = provide(getJobs(), j.getAttributeValue("name"), new Job(), manager);
				component.applyImportContext(context);
				boolean active = !"false".equals(j.getAttributeValue("active"));
				j.removeAttribute("active");
				String tags = j.getAttributeValue("tags");
				j.removeAttribute("tags");
				String schedule = j.getAttributeValue("schedule");
				String scheduleLabel = j.getAttributeValue("scheduleLabel");
				String manual = j.getAttributeValue("manual");
				String service = j.getAttributeValue("service");
				for (String a : List.of("schedule", "scheduleLabel", "manual", "service")) {
					j.removeAttribute(a);
				}
				component.fromXml(j, manager);
				component.setActive(active);
				if (tags != null) {
					component.setTags(importTags(tags, manager));
				}
				if (manual != null) { // files since 2026-10-23 carry the schedule
					importSchedule(component, isNew, schedule, scheduleLabel, manual, service, manager);
				}
			}
		}
		// olap specific part
		Element olap = element.getChild("olap");
		if (olap != null) {
			for (Element c : olap.getChildren("connection")) {
				Connection connection = find(getConnections(), c.getAttributeValue("nameref"));
				if (connection == null) {
					throw new ImportException("Connection " + c.getAttributeValue("nameref") + " does not exist.");
				}
				context.setConnection(connection);
				Element dimensions = c.getChild("dimensions");
				if (dimensions != null) {
					List<ManagedDimension> notInFile = new ArrayList<>(connection.getDimensions());
					for (Element d : dimensions.getChildren()) {
						ManagedDimension dimension = provide(connection.getDimensions(), d.getAttributeValue("name"), new ManagedDimension(), manager);
						dimension.applyImportContext(context);
						dimension.fromXml(d, manager);
						notInFile.remove(dimension);
					}
					// dimensions the file doesn't list: their attributes, access rules and global elements go (since 2026-10-21)
					for (ManagedDimension dimension : notInFile) {
						dimension.removeImportedContent(manager);
					}
				}
				Element views = c.getChild("views");
				if (views != null) {
					// a view is matched once: two views of the same name in the file went into the same existing view
					List<View> unmatchedViews = sortedById(
							getViews().stream().filter(cv -> cv.getConnection().getName().equals(connection.getName())).collect(Collectors.toList()));
					for (Element v : views.getChildren()) {
						View view = provide(unmatchedViews, v.getAttributeValue("name"), new View(), manager);
						unmatchedViews.removeIf(u -> Objects.equals(u.getId(), view.getId())); // provide returns the merged instance
						view.applyImportContext(context);
						view.fromXml(v, manager);
					}
				}
				Element dashboards = c.getChild("dashboards");
				if (dashboards != null) {
					manager.flush();
					List<Dashboard> unmatchedDashboards = sortedById(getDashboards()); // matched once and in id order, as the views
					for (Element d : dashboards.getChildren()) {
						Dashboard dashboard = provide(unmatchedDashboards, d.getAttributeValue("name"), new Dashboard(), manager);
						unmatchedDashboards.removeIf(u -> Objects.equals(u.getId(), dashboard.getId()));
						if (getDashboards().stream().noneMatch(e -> Objects.equals(e.getId(), dashboard.getId()))) {
							getDashboards().add(dashboard);
						}
						dashboard.applyImportContext(context);
						dashboard.fromXml(d, manager);
						manager.flush();
					}
				}

			}
		}
		// apply access
		fromAccessXML(element.getChild("access"), manager);
		manager.flush();
	}

	@UIDisplay(pos = 3, styleClass = "gma-align-center number", display = "#Views", width = "75px", style = "text-align:center;")
	public Integer getViewQuantity() {
		return viewQuantity;
	}

	public void setViewQuantity(Integer viewQuantity) {
		this.viewQuantity = viewQuantity;
	}

	@UIDisplay(pos = 6, styleClass = "gma-align-center number", display = "#Conn.", width = "75px", style = "text-align:center;")
	public Integer getConnectionQuantity() {
		return connectionQuantity;
	}

	public void setConnectionQuantity(Integer connectionQuantity) {
		this.connectionQuantity = connectionQuantity;
	}

	public String getViewerGroupsAsString() {
		String ret = "";
		List<ColibriGroup> groups = new ArrayList<>();
		for (ColibriGroup g : getViewerGroups()) {
			if (g.getActive()) {
				if (!groups.contains(g)) {
					groups.add(g);
				}
			}
		}
		Collections.sort(groups);

		int size = groups.size();
		int i = 0;
		for (ColibriGroup g : groups) {
			ret += g.getName();
			if (i < size - 1) {
				ret += ", ";
			}
			i++;
		}
		return ret;
	}

	public String getViewersAsString() {
		List<ColibriUser> users = new ArrayList<>();
		for (ColibriGroup g : getViewerGroups()) {
			if (g.getActive()) {
				for (ColibriUser u : g.getUsers()) {
					if (u.getActive()) {
						if (!users.contains(u)) {
							users.add(u);
						}
					}
				}
			}
		}
		Collections.sort(users);

		String ret = "";
		int size = users.size();
		int i = 0;
		for (ColibriUser u : users) {
			ret += u.getUsername();
			if (i < size - 1) {
				ret += ", ";
			}
			i++;
		}
		return ret;
	}

	public List<Dashboard> getDashboards() {
		return dashboards;
	}

	public void setDashboards(List<Dashboard> dashboards) {
		this.dashboards = dashboards;
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		// Nothing to do. We are root
	}

	@UIDisplay(pos = 4, display = "etl", visible = true, styleClass = "gma-align-center", area = "right", type = "checkbox", width = "20px", style = "text-align:center;")
	public Boolean getETLProject() {
		return etlProject;
	}

	public void setETLProject(Boolean etlProject) {
		this.etlProject = etlProject;
	}

	public Project getProject() {
		return this;
	}

	public void preparePersist(EntityManager manager, boolean full) {
		for (Variable v : new ArrayList<>(this.getVariables())) {
			HibernateUtil.checkMerge(manager, v, this.getVariables());
		}
		HibernateUtil.checkMerge(manager, this);
		// --- dependent objects need persisted project and objects
		if (full) {
			for (Connection c : new ArrayList<>(this.getConnections())) {
				HibernateUtil.checkMerge(manager, c, this.getConnections());
				c.preparePersist(manager);
			}
			for (View v : new ArrayList<>(this.getViews())) {
				HibernateUtil.checkMerge(manager, v, this.getViews());
			}
			for (Extract e : new ArrayList<>(this.getExtracts())) {
				HibernateUtil.checkMerge(manager, e, this.getExtracts());
			}
			for (Transform t : this.getTransforms()) {
				HibernateUtil.checkMerge(manager, t, this.getTransforms());
			}
			for (Load l : new ArrayList<>(this.getLoads())) {
				HibernateUtil.checkMerge(manager, l, this.getLoads());
			}
			for (Job j : new ArrayList<>(this.getJobs())) {
				HibernateUtil.checkMerge(manager, j, this.getJobs());
			}
			for (Dashboard d : new ArrayList<>(this.getDashboards())) {
				HibernateUtil.checkMerge(manager, d, this.getDashboards());
			}
		}
	}

	protected void initializeEntity(int level) {
		Hibernate.initialize(getViewerGroups());
		Hibernate.initialize(getVariables());
		if (getCreator() != null) {
			getCreator().initialize(level - 1);
		}
		if (getModificator() != null) {
			getModificator().initialize(level - 1);
		}
	}

	@Override
	public String getLabel() {
		return getName();
	}

	public List<? extends Component> getETLComponents() {
		List<Component> components = new ArrayList<>();
		components.addAll(getConnections());
		components.addAll(getExtracts());
		components.addAll(getTransforms());
		components.addAll(getLoads());
		components.addAll(getJobs());
		return components;
	}

	@Override
	public String getAccessLabel() {
		return "project " + getName();
	}
}

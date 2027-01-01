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

import com.proclos.etl.core.util.Errors;

import com.proclos.colibriweb.tags.ITaggable;
import java.util.ArrayList;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Hibernate;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jdom2.Element;
import org.jdom2.output.Format;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.editors.etl.UIComponentModel;
import com.proclos.colibriweb.util.XmlStorage;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.StoredSecrets;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.Basic;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "component_connection_id_idx", columnList = "connection_id"), @Index(name = "component_dashboard_id_idx", columnList = "dashboard_id") }) // foreign keys: deletes and lookups without a full scan
@DiscriminatorColumn(name = "dType", discriminatorType = DiscriminatorType.INTEGER)
public class Component extends BaseEntity implements IAccessControlled, Comparable<Component>, ITransferableEntity, ITaggable {

	/**
	 * 
	 */
	private static final long serialVersionUID = 6679292749703383892L;
	private static final Logger log = LogManager.getLogger(Component.class);

	@ManyToOne(fetch = FetchType.LAZY)
	private Project project;
	private String type;
	private String name;
	@Column(insertable = false, updatable = false)
	private Integer dType;
	@Basic(fetch = FetchType.LAZY)
	@JdbcTypeCode(SqlTypes.SQLXML)
	@Column(name = "xml_native", columnDefinition = "xml")
	private String xml;
	@Transient
	private String code;
	@Column(columnDefinition = "TEXT")
	private String description;
	/** The tags ({@link ITaggable}). The column is the former label of a View, which ETL components never used. */
	@Column(name = "label")
	private String tags;
	@Transient
	private List<ComponentOutput> outputDescription = null;
	@Transient
	private List<Component> sources = new ArrayList<Component>();
	@OneToMany(mappedBy = "component", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("creationDate desc")
	private List<ComponentHistory> history = new ArrayList<>();
	@Transient
	private UIComponentModel analyzer;
	@Transient
	private String componentXML;
	@Formula("(select p.name from project p where p.id = project_id)")
	private String projectName;

	@Override
	public int compareTo(Component c) {
		if (getName() == null) {
			return -1;
		}
		return getName().compareTo(c.getName());
	}

	public UIComponentModel getAnalyzer() {
		return analyzer;
	}

	public String getCode() {
		return code;
	}

	public Connection getConnection() {
		return null;
	}

	public String getContactOnError() {
		return (project != null) ? project.getContactOnError() : null;
	}

	public String getContactPerson() {
		return (project != null) ? project.getContactPerson() : null;
	}

	@UIDisplay(pos = 6, searchable = true, area = "left")
	public String getDescription() {
		return description;
	}

	public Integer getdType() {
		return dType;
	}

	@Override
	public String getIconTitle() {
		return "";
	}

	public String getInternalName() {
		return getName() != null ? getName().replaceAll("[^A-Za-z0-9]", "x") : "newComponent";
	}

	@Override
	@UIDisplay(pos = 1, link = true, styleClass = "link", area = "left", alternateDisplay = { "view;View",
			"project;Project" }, width = "300px", searchable = true)
	public String getName() {
		return name;
	}

	@Override
	public String getLabel() {
		return getName();
	}

	@Override
	@UIDisplay(pos = 7, display = "Tags", type = "tags", searchable = true, area = "right", width = "150px")
	public String getTags() {
		return tags;
	}

	@Override
	public void setTags(String tags) {
		this.tags = tags;
	}

	public List<ComponentOutput> getOutputDescription() {
		if (outputDescription == null) {
			outputDescription = new ArrayList<>();
			outputDescription.addAll(getEntityManager().createQuery("from ComponentOutput where component.id = :id", ComponentOutput.class)
					.setParameter("id", getId()).getResultList());
		}
		return outputDescription;
	}

	public Project getProject() {
		return project;
	}

	public List<Component> getSources() {
		return sources;
	}

	@UIDisplay(pos = 5, width = "150px", area = "right")
	public String getType() {
		return type;
	}

	protected String getXml() {
		return xml;
	}

	public void setAnalyzer(UIComponentModel analyzer) {
		this.analyzer = analyzer;
	}

	public void setCode(String code) {
		this.code = code;
	}

	public void setConnection(Connection connection) {
	};

	public void setDescription(String description) {
		this.description = description;
	}

	public void setdType(Integer dType) {
		this.dType = dType;
	}

	@Override
	public void setName(String name) {
		if (name != null) {
			name = name.trim(); // do not allow names with leading or trailing spaces
		}
		this.name = name;
	}

	public void setOutputDescription(List<ComponentOutput> outputDescription) {
		this.outputDescription = outputDescription;
	}

	public void setProject(Project project) {
		this.project = project;
	}

	public void setSources(List<Component> sources) {
		this.sources = sources;
	}

	public void setType(String type) {
		this.type = type;
	}

	protected void setXml(String xml) {
		this.xml = xml;
		this.componentXML = null; // force recalculation
	}

	public List<ComponentHistory> getHistory() {
		return history;
	}

	public void setHistory(List<ComponentHistory> history) {
		this.history = history;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		return getProject().getAllowedUsers();
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return getProject() != null && getProject().isAllowed(user);
	}

	public String getManagerName() {
		switch (dType) {
		case ComponentTypes.CONNECTION:
			return ITypes.Connections;
		case ComponentTypes.EXTRACT:
			return ITypes.Extracts;
		case ComponentTypes.TRANSFORM:
			return ITypes.Transforms;
		case ComponentTypes.FUNCTION:
			return ITypes.Functions;
		case ComponentTypes.LOAD:
			return ITypes.Loads;
		case ComponentTypes.JOB:
			return ITypes.Jobs;
		default: {
			return null;
		}
		}
	}

	public String getComponentTypeName() {
		String managerName = getManagerName();
		return managerName != null ? managerName.substring(0, 1).toUpperCase() + managerName.substring(1, managerName.length() - 1) : null;
	}

	@Override
	@PrePersist
	@PreUpdate
	public void prePersist() {
		super.prePersist();
		// Enforce plain XML storage for PostgreSQL xml columns.
		if (getProject() != null) {
			setCreator(getProject().getCreator());
		}
		if (!Hibernate.isPropertyInitialized(this, "xml")) {
			return; // the XML wasn't even read, so this save doesn't change it
		}
		if (componentXML != null && !componentXML.equals(xml)) {
			componentXML = xml; // merge sets only the column: what was read before it is the previous version
		}
		boolean etlComponent = getdType() != null && getdType() < 100;
		if (etlComponent) { // no secret goes into the database in plain text, wherever the XML comes from
			String protectedXml = StoredSecrets.protect(xml);
			if (protectedXml != null && !protectedXml.equals(xml)) {
				setComponentXML(protectedXml);
			}
		}
		// the database refuses a value that isn't one well-formed document, with its bare "invalid XML content": fail here,
		// naming the component (improvements-after-stage-merge.md 1.3)
		if (xml != null) {
			XmlStorage.requireDocument(xml, (getProject() != null ? getProject().getName() + "." : "") + getManagerName() + "." + getName());
		}
		if (etlComponent && getId() != null && getVersion() != null) {
			keepPreviousVersion();
		}
	}

	/**
	 * Adds the stored version to the history if this save changes the XML. It is read from the database, the only place that
	 * surely still has it: an editor's change arrives by merge, after which the entity knows only the new XML.
	 */
	private void keepPreviousVersion() {
		try {
			EntityManager m = getEntityManager();
			List<String> stored = m.createQuery("select c.xml from Component c where c.id = :id", String.class).setParameter("id", getId())
					.setFlushMode(FlushModeType.COMMIT).getResultList(); // no flush: we are in one
			if (stored.isEmpty() || stored.get(0) == null || stored.get(0).equals(xml)) {
				return;
			}
			ComponentHistory h = new ComponentHistory();
			h.setComponent(this);
			h.setXml(StoredSecrets.protect(stored.get(0)));
			if (!h.getPatch().getDeltas().isEmpty()) {
				m.persist(h);
				getHistory().add(0, h);
				for (int i = getHistory().size(); i > ComponentHistory.MAX_VERSIONS; i--) { // remove old versions
					m.remove(getHistory().remove(i - 1)); // orphan removal alone comes too late: the flush has already looked for orphans
				}
			}
		} catch (Exception e) { // the save itself goes on
			log.warn("Previous version of " + getManagerName() + "." + getName() + " not kept: " + Errors.describe(e), Errors.internal(e));
		}
	}

	protected <S extends Component> S copyOf(S copy) {
		copy.setActive(this.getActive());
		copy.setConnection(this.getConnection());
		copy.setDescription(this.getDescription());
		copy.setdType(this.getdType());
		copy.setName(this.getName());
		copy.setTags(this.getTags());
		copy.setProject(this.getProject());
		copy.setType(this.getType());
		if (this.xml != null) { // never reset xml to null
			copy.setXml(this.xml);
		}
		// transient
		copy.setAnalyzer(this.getAnalyzer());
		return copy;
	}

	/** Exports (project file, backup, sync) write the configuration in the latest notation, see {@link #toLatestNotation(Element)}. */
	@Override
	public Element toXml() throws ExportException {
		try {
			Element root = toLatestNotation(XMLUtil.stringTojdom(getComponentXML()));
			if (getName() != null) {
				root.setAttribute("name", getName()); // the import matches by it: never another name than the component's
			}
			return root;
		} catch (Exception e) {
			throw new ExportException(e.getMessage());
		}
	}

	/**
	 * The configuration converted to the latest notation by its type's configurator ({@code IConfigurator.convertXml}, what the
	 * engine applies whenever it loads the component), so that a project exported and imported again holds no older notation and
	 * the conversions can be removed. Unchanged when the type is unknown or its conversion fails.
	 */
	public Element toLatestNotation(Element root) {
		if (getType() == null || getdType() == null) {
			return root;
		}
		try {
			ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(getType(), ETLLocatorUtil.getManagerName(getdType()));
			if (d != null) {
				IComponent component = (IComponent) ComponentFactory.loadClass(d.getClassName()).getDeclaredConstructor().newInstance();
				return component.getConfigurator().convertXml(root.clone()); // a copy: a failing conversion leaves nothing half converted
			}
		} catch (Exception e) {
			log.warn("component " + getName() + " (" + getType() + ") exported as stored, its conversion failed: " + e.getMessage(), e);
		}
		return root;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			element.removeAttribute("modified");
			element.removeAttribute("modifiedBy");
			setName(element.getAttributeValue("name"));
			setType(element.getAttributeValue("type"));
			setDescription(element.getChildText("comment"));
			element.setAttribute("name", getName()); // ensure name is same of component (trimmed)
			setComponentXML(XMLUtil.jdomToString(element, Format.getPrettyFormat().setOmitDeclaration(true)));
			setModificationDate(Instant.now());
		} catch (Exception e) {
			throw new ImportException(e.getMessage());
		}
	}

	public synchronized String getComponentXML() {
		if (componentXML == null) {
			componentXML = getXml();
		}
		return componentXML;
	}

	public void setComponentXML(String componentXML) throws RuntimeException {
		this.componentXML = componentXML;
		try {
			if (componentXML != null) {
				xml = componentXML;
			} else {
				xml = null;
			}
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2: {
			getContactOnError();
			getComponentXML();
			// A newly created Component can genuinely have no project yet (e.g. an editor
			// creating a blank instance with no project-aware entityInitializer available) --
			// guard rather than NPE, matching Hibernate.initialize's own null-tolerance below.
			if (getProject() != null) {
				getProject().initializeEntity(level);
			}
		}
		case 1: // fallthrough
		case 0:
			Hibernate.initialize(getProject());
		}
	}

	@UIDisplay(pos = 4, display = "Project", width = "150px", searchable = true, area = "right")
	public String getProjectName() {
		return projectName;
	}

	public void setProjectName(String projectName) {
		this.projectName = projectName;
	}

	public List<ComponentOutput> createOutputDescriptionFromRow(Row outputDescription) {
		List<ComponentOutput> outputList = new ArrayList<ComponentOutput>();
		if (outputDescription != null) {
			String format = outputDescription.getName();
			for (IColumn c : outputDescription.getColumns()) {
				ComponentOutput output = new ComponentOutput();
				output.setComponent(this);
				output.setName(c.getName());
				output.setType(c.getValueType().toString());
				output.setFormat(format);
				outputList.add(output);
			}
		}
		return outputList;
	}

	protected String getTypeLabel(String type) {
		ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(getType(), type);
		if (d != null) {
			return d.getLabel();
		} else {
			return getType();
		}
	}

	public String getTypeLabel() {
		// to be overwritten be subclasses
		return getType();
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		if (context != null && context.getProject() != null) {
			this.setProject(context.getProject());
		}
	}

	public boolean isExportable() {
		return Boolean.TRUE.equals(getActive()) && getComponentXML() != null;
	}

	public Locator getLocator() {
		return ETLLocatorUtil.getLocator(this);
	}

}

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

import java.util.ArrayList;
import java.util.Collections;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jdom2.Element;
import org.jdom2.output.Format;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.Column;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;

@MappedSuperclass
public abstract class Layout extends Component implements IGroupAccessible {

	/**
	 * 
	 */
	private static final long serialVersionUID = 4676421945902851892L;
	/**
	 * 
	 */

	/**
	 * Legacy on/off flag, superseded by {@link #zeroSupMode}. Only read as a fallback when a row has
	 * no mode, and still exported for old importers; kept in sync with the mode by
	 * {@link #setZeroSupMode(ZeroSupMode)} (it used to drift: 81 dev views had contradicting values).
	 */
	private Boolean zeroSuppression = true;
	@Enumerated(EnumType.STRING)
	private ZeroSupMode zeroSupMode = ZeroSupMode.BOTH;

	private Boolean breakLines = false;
	@Enumerated(EnumType.STRING)
	@Column(length = 10)
	private RowSumMode appendRowSum = RowSumMode.NONE;
	private Boolean drillthroughEnabled = false;
	private Long exportTemplateId;
	private String numberFormat = LocaleUtil.DEFAULT_NUMBERFORMAT;
	private String language = LocaleUtil.getDefaultLanguage();
	@ManyToMany(fetch = FetchType.LAZY)
	@JoinTable(name = "component_colibrigroup", joinColumns = @JoinColumn(name = "component_id"))
	private List<ColibriGroup> viewerGroups = new ArrayList<>();
	private String rows;
	private String columns;
	@Transient
	private List<CellFormat> viewFormats;
	private String title;
	private Integer maxRows = 0;

	protected Boolean getZeroSuppression() {
		return zeroSuppression;
	}

	protected void setZeroSuppression(Boolean zeroSuppression) {
		this.zeroSuppression = zeroSuppression;
	}

	public Long getExportTemplateId() {
		return exportTemplateId;
	}

	public void setExportTemplateId(Long exportTemplateId) {
		this.exportTemplateId = exportTemplateId;
	}

	public String getNumberFormat() {
		return LocaleUtil.getInstance().getGenericPattern(numberFormat);
	}

	public void setNumberFormat(String numberFormat) {
		this.numberFormat = numberFormat;
	}

	public Boolean getBreakLines() {
		return breakLines;
	}

	public void setBreakLines(Boolean breakLines) {
		this.breakLines = breakLines;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		Set<ColibriUser> allowed = new HashSet<>();
		for (ColibriGroup g : getViewerGroups()) {
			allowed.addAll(g.getUsers());
		}
		allowed.addAll(getProject().getAllowedUsers());
		return allowed;
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return user != null && (user.isInAnyGroup(getViewerGroups()) || (getProject() != null && getProject().isAllowed(user)));
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	public RowSumMode getAppendRowSum() {
		return appendRowSum != null ? appendRowSum : RowSumMode.NONE;
	}

	public void setAppendRowSum(RowSumMode appendRowSum) {
		this.appendRowSum = appendRowSum != null ? appendRowSum : RowSumMode.NONE;
	}

	@Override
	public List<ColibriGroup> getViewerGroups() {
		return viewerGroups;
	}

	public void setViewerGroups(List<ColibriGroup> viewerGroups) {
		this.viewerGroups = viewerGroups;
	}

	public String getRows() {
		return rows;
	}

	public void setRows(String rows) {
		this.rows = rows;
	}

	public String getColumns() {
		return columns;
	}

	public void setColumns(String columns) {
		this.columns = columns;
	}

	public <T extends Layout> T copyOf(T copy) {
		copy = super.copyOf(copy);
		copy.setAppendRowSum(this.getAppendRowSum());
		copy.setBreakLines(this.getBreakLines());
		copy.setExportTemplateId(this.getExportTemplateId());
		copy.setLanguage(this.getLanguage());
		copy.setNumberFormat(this.getNumberFormat());
		copy.setZeroSuppression(this.getZeroSuppression());
		copy.setZeroSupMode(this.getZeroSupMode());
		copy.setTitle(this.getTitle());
		copy.setMaxRows(this.getMaxRows());
		copy.setDrillthroughEnabled(this.getDrillthroughEnabled());
		copy.getViewerGroups().clear();
		copy.getViewerGroups().addAll(this.getViewerGroups());
		copy.setProject(getProject());
		return copy;
	}

	public Locale getLocale() {
		return LocaleUtil.getInstance().getLocale(getLanguage());
	}

	public List<CellFormat> getViewFormats() {
		if (viewFormats == null) {
			viewFormats = ViewFormats.getInstance().getFormats();
		}
		return viewFormats;
	}

	public void setViewFormats(List<CellFormat> viewFormats) {
		this.viewFormats = viewFormats;
	}

	@Override
	public Element toXml() throws ExportException {
		try {
			Element result = XMLUtil.stringTojdom(getComponentXML());
			// an imported view keeps the whole element as its XML: without this, every export and import adds a copy
			result.removeChildren("access");
			result.addContent(toAccessXML());
			// TODO remove the following in a future release. It is for backwards
			// compatibility with old view formats
			if (getName() != null) {
				result.setAttribute("name", getName());
			}
			result.removeAttribute("active");
			if (!Boolean.TRUE.equals(getActive())) {
				result.setAttribute("active", "false");
			}
			if (getType() != null) {
				result.setAttribute("type", getType());
			}
			result.setAttribute("rowSum", getAppendRowSum().name());
			result.setAttribute("breakLines", String.valueOf(Boolean.TRUE.equals(getBreakLines())));
			result.setAttribute("language", getLanguage() != null ? getLanguage() : LocaleUtil.getDefaultLanguage());
			result.setAttribute("numberFormat", getNumberFormat() != null ? getNumberFormat() : LocaleUtil.DEFAULT_NUMBERFORMAT);
			result.setAttribute("zeroSuppression", String.valueOf(Boolean.TRUE.equals(getZeroSuppression())));
			result.setAttribute("zeroSupMode", getZeroSupMode().toString());
			result.setAttribute("maxRows", String.valueOf(getMaxRows()));
			result.setAttribute("drillthroughEnabled", String.valueOf(Boolean.TRUE.equals(getDrillthroughEnabled())));
			if (getTags() != null) { // the tags, under the name the attribute had as the View's label
				result.setAttribute("label", getTags());
			}
			if (getDescription() != null) {
				result.setAttribute("description", getDescription());
			}
			if (getTitle() != null) {
				result.setAttribute("title", getTitle());
			}
			// the export template is a user file of this installation: named by group, file name and size (a group may
			// hold two files of one name), resolved again on import
			result.removeAttribute("exportTemplate");
			result.removeAttribute("exportTemplateGroup");
			result.removeAttribute("exportTemplateSize");
			if (getExportTemplateId() != null) {
				UserFile template = UserFile.findById(getExportTemplateId());
				if (template != null) {
					result.setAttribute("exportTemplate", template.getFileName());
					if (template.getGroup() != null) {
						result.setAttribute("exportTemplateGroup", template.getGroup().getName());
					}
					if (template.getSize() != null) {
						result.setAttribute("exportTemplateSize", String.valueOf(template.getSize()));
					}
				}
			}
			return result;
		} catch (Exception e) {
			throw new ExportException(e.getMessage(), e);
		}
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			setAppendRowSum(RowSumMode.fromXmlValue(element.getAttributeValue("rowSum")));
			setBreakLines(Boolean.valueOf(element.getAttributeValue("breakLines")));
			setLanguage(element.getAttributeValue("language"));
			setNumberFormat(element.getAttributeValue("numberFormat"));
			setZeroSuppression(Boolean.valueOf(element.getAttributeValue("zeroSuppression")));
			setMaxRows(Integer.valueOf(element.getAttributeValue("maxRows", "0")));

			String tmp = element.getAttributeValue("zeroSupMode");
			if (tmp != null) {
				setZeroSupMode(ZeroSupMode.valueOf(tmp));
			} else {
				if (zeroSuppression) {
					setZeroSupMode(ZeroSupMode.BOTH);
				} else {
					setZeroSupMode(ZeroSupMode.NONE);
				}
			}

			setName(element.getAttributeValue("name"));
			setType(element.getAttributeValue("type"));
			setTags(element.getAttributeValue("label"));

			setDescription(element.getAttributeValue("description"));

			setTitle(element.getAttributeValue("title"));
			setActive(!"false".equals(element.getAttributeValue("active"))); // only an inactive one is marked
			element.removeAttribute("active");
			if (element.getAttributeValue("exportTemplate") != null) { // a file without the attribute (older export) keeps the link
				setExportTemplateId(UserFile.resolve(manager, element.getAttributeValue("exportTemplateGroup"), element.getAttributeValue("exportTemplate"),
						element.getAttributeValue("exportTemplateSize")));
			}
			element.removeAttribute("exportTemplate");
			element.removeAttribute("exportTemplateGroup");
			element.removeAttribute("exportTemplateSize");
			setComponentXML(XMLUtil.jdomToString(element, Format.getPrettyFormat().setOmitDeclaration(true)));
			fromAccessXML(element.getChild("access"), manager);
			setModificationDate(Instant.now());
			setDrillthroughEnabled(Boolean.valueOf(element.getAttributeValue("drillthroughEnabled")));
		} catch (Exception e) {
			throw new ImportException(e.getMessage());
		}
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	// @UIDisplay(pos=6, display="Viewer Groups", style="--width:150px;",
	// area="center", visible = false)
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

	// @UIDisplay(pos=8, display="zeroSup", style="--width:60px;text-align:center;",
	// visible = false)
	public ZeroSupMode getZeroSupMode() {
		return zeroSupMode != null ? zeroSupMode : getFallbackMode();
	}

	public void setZeroSupMode(ZeroSupMode zeroSupMode) {
		if (zeroSupMode != null) {
			this.zeroSupMode = zeroSupMode;
		} else {
			this.zeroSupMode = getFallbackMode();
		}
		this.zeroSuppression = this.zeroSupMode != ZeroSupMode.NONE;
	}

	private ZeroSupMode getFallbackMode() {
		if (Boolean.TRUE.equals(zeroSuppression)) {
			return ZeroSupMode.BOTH;
		} else {
			return ZeroSupMode.NONE;
		}
	}

	public void setZeroSupMode(String mode) {
		ZeroSupMode match = ZeroSupMode.valueOf(mode);
		if (match != null) {
			setZeroSupMode(match);
		}
	}

	public Integer getMaxRows() {
		return maxRows != null ? maxRows : 0;
	}

	public void setMaxRows(Integer maxRows) {
		this.maxRows = maxRows;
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

	public void toggleRowSum() {
		setAppendRowSum(getAppendRowSum().next());
	}

	@UIDisplay(pos = 4, display = "Cube", visible = true, width = "150px")
	public String getCubename() {
		return getType();
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2:
			if (getConnection() != null) {
				getConnection().initialize(2);
			}
			Hibernate.initialize(getViewerGroups());
		case 1:
		case 0:
			Hibernate.initialize(getCreator());
		default:
			break;
		}
	}

	public Boolean getDrillthroughEnabled() {
		return drillthroughEnabled;
	}

	public void setDrillthroughEnabled(Boolean drillthroughEnabled) {
		this.drillthroughEnabled = drillthroughEnabled;
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		super.applyImportContext(context);
		if (context != null && context.getConnection() != null) {
			this.setConnection(context.getConnection());
		}
	}

	@Override
	public String getAccessLabel() {
		return "view " + getName();
	}
}

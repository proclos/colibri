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
import java.util.List;
import java.util.Set;

import org.hibernate.annotations.SQLOrder;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.HibernateUtil;

import jakarta.persistence.CascadeType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

@Entity
@DiscriminatorValue(ComponentTypes.DASHBOARDVIEW_Value)
public class DashboardView extends View {

	public static enum DashboardViewType {
		NORMAL, FILTER
	}

	private static final long serialVersionUID = -7303990668002559402L;
	@ManyToOne(fetch = FetchType.LAZY)
	private Dashboard dashboard;
	private Integer sortOrder;
	@Enumerated(EnumType.STRING)
	private DashboardViewType viewType;
	@OneToMany(mappedBy = "view", fetch = FetchType.LAZY, cascade = { CascadeType.REFRESH, CascadeType.REMOVE }, orphanRemoval = true)
	@SQLOrder(value = "sortorder asc")
	private List<ChartViewSetting> charts = new ArrayList<>();

	public DashboardView() {
		setdType(ComponentTypes.DASHBOARDVIEW);
	}

	/**
	 * 
	 */

	@Override
	public DashboardView copyOf() {
		return copyOf(new DashboardView());
	}

	@Override
	public <S extends View> S shallowCopyOf(S copy) {
		return copyOf(copy);
	}

	@Override
	public <S extends View> S copyOf(S copy) {
		copy = super.copyOf(copy);
		if (copy instanceof DashboardView dashboardCopy) {
			dashboardCopy.setDashboard(getDashboard());
			dashboardCopy.setViewType(getViewType());
			dashboardCopy.setSortOrder(getSortOrder());

			// --- copy ChartViewSettings -----------------
			dashboardCopy.getCharts().clear();
			for (ChartViewSetting cvs : getCharts()) {
				ChartViewSetting cvsCopy = cvs.copyOf();
				cvsCopy.setView(dashboardCopy);
				dashboardCopy.getCharts().add(cvsCopy);
			}
		}
		return copy;
	}

	@Override
	@PrePersist
	@PreUpdate
	public void prePersist() {
		super.prePersist();
	}

	public Dashboard getDashboard() {
		return dashboard;
	}

	public void setDashboard(Dashboard dashboard) {
		this.dashboard = dashboard;
	}

	public List<ChartViewSetting> getCharts() {
		return charts;
	}

	/**
	 * Whether a presented dashboard shows this View: at least one of its widgets is active. An inactive widget
	 * ({@code active="false"}) is left out of the presented dashboard and its XLSX; the designer sees it all the same.
	 */
	public boolean hasActiveCharts() {
		return charts != null && charts.stream().anyMatch(c -> c != null && !Boolean.FALSE.equals(c.getActive()));
	}

	public void setCharts(List<ChartViewSetting> charts) {
		this.charts = charts;
		if (this.charts != null) {
			for (ChartViewSetting chart : this.charts) {
				if (chart != null) {
					chart.setView(this);
				}
			}
		}
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
		case 2:
			getCharts().stream().forEach(c -> c.initialize(2));
		case 1:
		case 0:
		default:
			break;
		}
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			String viewType = element.getAttributeValue("viewType");
			if (viewType != null) {
				try {
					setViewType(DashboardViewType.valueOf(viewType));
				} catch (Exception e) {
					setViewType(DashboardViewType.NORMAL);
				}
			}
			Element charts = element.getChild("charts");
			if ((charts != null && charts.getChildren().size() > 0) || DashboardViewType.FILTER.equals(getViewType())) { // only build other structures like dynamic elements if valid
				super.fromXml(element, manager);
				getCharts().clear();
				if (charts != null) {
					for (Element chart : charts.getChildren()) {
						ChartViewSetting cvs = new ChartViewSetting();
						cvs.setView(this);
						manager.persist(cvs);
						cvs.fromXml(chart, manager);
						getCharts().add(cvs);
					}
				}
			}
		} catch (Exception e) {
			throw new ImportException(e.getMessage(), e);
		}
	}

	@Override
	public Element toXml() throws ExportException {
		try {
			Element result = super.toXml();
			result.removeChildren("charts"); // of an import, see Layout.toXml
			if (!getCharts().isEmpty()) {
				Element charts = new Element("charts");
				result.addContent(charts);
				for (ChartViewSetting cvs : getCharts()) {
					charts.addContent(cvs.toXml());
				}
			}
			result.setAttribute("connection", getConnection().getName());
			result.setAttribute("viewType", getViewType().toString());
			return result;
		} catch (Exception e) {
			throw new ExportException(e.getMessage(), e);
		}
	}

	public Integer getSortOrder() {
		return sortOrder != null ? sortOrder : Integer.MAX_VALUE;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	public DashboardViewType getViewType() {
		if (viewType == null) {
			if (getDashboard() == null) { // initial persist on import
				return null;
			} else {
				return DashboardViewType.NORMAL;
			}
		}
		return viewType;
	}

	public void setViewType(DashboardViewType viewType) {
		this.viewType = viewType;
	}

	@Override
	public DashboardView preparePersist(EntityManager manager, boolean includeDynamics) {
		setDashboard(HibernateUtil.getManagedReference(manager, getDashboard()));
		setProject(HibernateUtil.getManagedReference(manager, getProject()));
		setConnection(HibernateUtil.getManagedReference(manager, getConnection()));
		DashboardView view = HibernateUtil.checkMerge(manager, this);
		for (ChartViewSetting cvs : new ArrayList<>(getCharts())) {
			cvs.setView(view);
			HibernateUtil.checkMerge(manager, cvs, getCharts());
		}
		if (includeDynamics) {
			for (DynamicElement de : getDynamicElements()) {
				de.setView(view);
				de.setDimension(HibernateUtil.getManagedReference(manager, de.getDimension()));
				HibernateUtil.checkMerge(manager, de);
			}
		}
		return view;
	}

	public ChartViewSetting getMasterChart() {
		return getCharts().stream().filter(c -> ChartViewType.SELECTION.equals(c.getChartViewType())).findFirst().orElse(null);
	}

	public boolean isMaster() {
		return getMasterChart() != null;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		Set<ColibriUser> users = super.getAllowedUsers();
		if (getDashboard() != null) {
			users.addAll(getDashboard().getAllowedUsers());
		}
		return users;
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return super.isAllowed(user) || (getDashboard() != null && getDashboard().isAllowed(user));
	}

}

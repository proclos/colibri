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

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.components.extract.DimensionFilter;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManagers;
import com.proclos.joc.IDimension;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;

@MappedSuperclass
public abstract class DimensionMeta extends BaseEntity implements IAccessControlled {

	/**
	 * 
	 */
	private static final long serialVersionUID = -5039671929102350092L;
	private static final Logger log = LogManager.getLogger(DimensionMeta.class);

	// editor UI state (the filter row selected in ElementAccessUI), not data. Was unannotated and so
	// mapped as a Java-serialized bytea column ("selectedfilter", all null; left in place by the
	// schema-update strategy).
	@Transient
	private ElementAccess selectedFilter;
	@ManyToOne(fetch = FetchType.LAZY)
	private ManagedDimension dimension;
	@Column(columnDefinition = "TEXT")
	private String script;
	@Enumerated(EnumType.STRING)
	private DynamicType type = DynamicType.FILTER;

	@Transient
	protected abstract List<ElementAccess> getElementFilters();

	public abstract boolean hasVisibility();

	public ITreeManager getTree(IDimension dimension, AtomicLong idGenerator) {
		try {
			long timestamp = System.currentTimeMillis();
			Element dim = new Element("dimension");
			dim.setAttribute("name", dimension.getName());
			// one conditions element per block of rules; the filter applies the rules of a block in order and unites the blocks
			Map<Integer, Element> blocks = new LinkedHashMap<>();
			for (ElementAccess ea : getElementFilters()) {
				if (isEffective(ea)) {
					blocks.computeIfAbsent(ea.getBlock(), b -> new Element(DimensionFilterDefinition.BLOCK)).addContent(ea.toXml());
				}
			}
			blocks.values().forEach(dim::addContent);
			DimensionFilterDefinition def = new DimensionFilterDefinition(null, dim, null);
			DimensionFilter filter = new DimensionFilter(dimension, def);
			if (!filter.isEmpty()) {
				filter.configure();
			}
			log.debug(dimension.getName() + ": Filtering done in " + (System.currentTimeMillis() - timestamp));
			ITreeManager manager = TreeManagers.copyOf(dimension, filter.getElementSet(), idGenerator);
			manager.setMatches(filter.getMatches());
			log.debug(dimension.getName() + ": Processing done in " + (System.currentTimeMillis() - timestamp));
			return manager;
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	/** Whether the row takes part in the filter: switched on and with a value. */
	private static boolean isEffective(ElementAccess ea) {
		return ea.getValue() != null && ea.isValid();
	}

	/** Whether any row takes part in the filter; without one the filter selects every element. */
	public boolean hasEffectiveFilter() {
		return getElementFilters().stream().anyMatch(DimensionMeta::isEffective);
	}

	public ITreeManager getTree(IDimension dimension) throws ConfigurationException {
		return getTree(dimension, new AtomicLong(0));
	}

	public ElementAccess getSelectedFilter() {
		return selectedFilter;
	}

	public void setSelectedFilter(ElementAccess selectedFilter) {
		this.selectedFilter = selectedFilter;
	}

	public Project getProject() {
		return getDimension() != null && getDimension().getConnection() != null ? getDimension().getConnection().getProject() : null;
	}

	public Connection getConnection() {
		return getDimension() != null ? getDimension().getConnection() : null;
	}

	public ManagedDimension getDimension() {
		return dimension;
	}

	public void setDimension(ManagedDimension dimension) {
		this.dimension = dimension;
	}

	public String getScript() {
		return script;
	}

	public void setScript(String script) {
		this.script = script;
	}

	@UIDisplay(pos = 2, area = "left", width = "80px", searchable = true)
	public DynamicType getType() {
		return type != null ? type : DynamicType.FILTER;
	}

	public void setType(DynamicType type) {
		this.type = type;
	}

	@Override
	public Set<ColibriUser> getAllowedUsers() {
		return getConnection() != null ? getConnection().getAllowedUsers() : new HashSet<ColibriUser>();
	}

	@Override
	public boolean isAllowed(ColibriUser user) {
		return getConnection() != null && getConnection().isAllowed(user);
	}

}

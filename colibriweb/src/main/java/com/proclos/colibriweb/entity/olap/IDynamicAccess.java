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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.util.UIMessageBuffer;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public interface IDynamicAccess extends IBaseEntity {

	public Long getId();

	public ITreeManager getTree(IDimension dimension, AtomicLong idGenerator);

	public ElementAccess getSelectedFilter();

	public Project getProject();

	public Connection getConnection();

	public ManagedDimension getDimension();

	public List<ElementAccess> getElementFilters();

	public String getName();

	public String getDescription();

	public String getScript();

	public DynamicType getType();

	public void setType(DynamicType time);

	public void setScript(String jdomToString);

	public String getTreeName();

	public ColibriGroup getGroup();

	public Boolean getVisible();

	public void setVisible(Boolean visible);

	public IElement.ElementOperation getOperation();

	public String getOrderProperty();

	public Boolean getOrderMode();

	public Integer getLevelOpen();

	public boolean isLocal();

	public ElementExpansion getExpansion();

	public void setExpansion(ElementExpansion expansion);

	public default void sort(ITreeManager manager) {
		if (getOrderProperty() != null) {
			Map<String, Boolean> sortDefinition = new HashMap<>();
			sortDefinition.put(getOrderProperty(), getOrderMode());
			manager.sort(sortDefinition, false, true);
		}
	}

	public void setName(String name);

	public Boolean getCalcConsolidates();

	public void setCalcConsolidates(Boolean calcConsolidates);

	public default UIMessageBuffer getMessageBuffer() {
		return null;
	}

}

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

import java.util.Arrays;

import org.hibernate.Hibernate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.Patch;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "componenthistory_component_id_idx", columnList = "component_id") }) // foreign keys: deletes and lookups without a full scan
public class ComponentHistory extends BaseEntity {

	/** Versions kept per component; a save that adds one deletes the oldest beyond it. */
	public static int MAX_VERSIONS = 50;

	/**
	 * 
	 */
	private static final long serialVersionUID = -3073835707836114785L;

	/**
	 * 
	 */
	@ManyToOne(fetch = FetchType.LAZY)
	private Component component;

	@Basic(fetch = FetchType.LAZY)
	@JdbcTypeCode(SqlTypes.SQLXML)
	@Column(name = "xml_native", columnDefinition = "xml")
	private String xml;

	public Component getComponent() {
		return component;
	}

	public void setComponent(Component component) {
		this.component = component;
	}

	public String getXml() {
		return xml;
	}

	public void setXml(String xml) {
		this.xml = xml;
	}

	public void restore(EntityManager manager) throws ImportException {
		try {
			getComponent().fromXml(XMLUtil.stringTojdom(getXml()), manager);
		} catch (Exception e) {
			throw new ImportException(e.getMessage());
		}
	}

	public String getDiffToCurrent() {
		Patch<String> patch = getPatch();

		StringBuilder b = new StringBuilder();
		for (AbstractDelta<String> delta : patch.getDeltas()) {
			b.append(delta);
			b.append(System.getProperty("line.separator"));
		}
		return b.toString();
	}

	public Patch<String> getPatch() {
		try {
			String[] current = getComponent().getComponentXML().split("\\r?\\n");
			String[] history = getXml().split("\\r?\\n");
			Patch<String> patch = DiffUtils.diff(Arrays.asList(history), Arrays.asList(current));
			return patch;
		} catch (Exception e) {
			return new Patch<>();
		}
	}

	@Override
	protected void initializeEntity(int detailLevel) {
		Hibernate.initialize(getCreator());
		Hibernate.initialize(getModificator());
		Hibernate.initialize(getComponent());
	}

}

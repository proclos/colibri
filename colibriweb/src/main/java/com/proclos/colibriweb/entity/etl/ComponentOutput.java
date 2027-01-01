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

import java.io.Serializable;

import com.proclos.etl.core.persistence.IPersistable;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "componentoutput_component_id_idx", columnList = "component_id") }) // foreign keys: deletes and lookups without a full scan
public class ComponentOutput extends PanacheEntityBase implements Serializable, IPersistable, Comparable<ComponentOutput> {

	/**
	 * 
	 */
	private static final long serialVersionUID = 4409979819189107163L;
	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;
	private Integer version;
	@ManyToOne(fetch = FetchType.LAZY)
	private Component component;
	private String name;
	private String type;
	private Integer sourcePosition;
	private String format;

	@Version
	public Integer getVersion() {
		return version;
	}

	public void setVersion(Integer version) {
		this.version = version;
	}

	@Override
	public Long getId() {
		return id;
	}

	@Override
	public void setId(Long id) {
		this.id = id;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getType() {
		return type;
	}

	public void setType(String type) {
		this.type = type;
	}

	public Component getComponent() {
		return component;
	}

	public void setComponent(Component component) {
		this.component = component;
	}

	@Override
	public int compareTo(ComponentOutput o) {
		return getName().compareTo(o.getName());
	}
	/*
	 * @Transient public boolean equals(Object other) { return (other instanceof ComponentOutput) && name.equals(((ComponentOutput)other).getName()); }
	 */

	public String getDisplayType() {
		if (type == null) {
			return "";
		}
		if (type.indexOf(".") > 0) {
			return type.substring(type.lastIndexOf(".") + 1);
		}
		return type;
	}

	public Integer getSourcePosition() {
		return sourcePosition;
	}

	public void setSourcePosition(Integer sourcePosition) {
		this.sourcePosition = sourcePosition;
	}

	public String getFormat() {
		return format;
	}

	public void setFormat(String format) {
		this.format = format;
	}
}

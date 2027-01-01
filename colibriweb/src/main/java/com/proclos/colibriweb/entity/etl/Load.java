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

import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.etl.core.component.ITypes;

import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.Transient;

@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "dType", discriminatorType = DiscriminatorType.INTEGER)
@DiscriminatorValue(ComponentTypes.LOAD_Value)
public class Load extends Component implements ICopyable<Load> {

	/**
	 * 
	 */
	private static final long serialVersionUID = -2962833175559555203L;
	@Transient
	private Connection connection;

	public Load() {
		setdType(ComponentTypes.LOAD);
	}

	@Override
	@Transient
	public Load copyOf() {
		return copyOf(new Load());
	}

	@Override
	public <S extends Load> S copyOf(S copy) {
		return super.copyOf(copy);
	}

	@Override
	@Transient
	public String getTypeLabel() {
		return getTypeLabel(ITypes.Loads);
	}

	@Override
	public Connection getConnection() {
		return connection;
	}

	@Override
	public void setConnection(Connection connection) {
		this.connection = connection;
	}

}

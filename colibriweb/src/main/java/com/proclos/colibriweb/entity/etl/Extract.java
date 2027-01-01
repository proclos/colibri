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
@DiscriminatorValue(ComponentTypes.EXTRACT_Value)
public class Extract extends Component implements ICopyable<Extract> {

	/**
	 * 
	 */
	private static final long serialVersionUID = -5981880245795290995L;

	@Transient
	private Connection connection;

	public Extract() {
		setdType(ComponentTypes.EXTRACT);
	}

	@Override
	public Extract copyOf() {
		return copyOf(new Extract());
	}

	@Override
	public <S extends Extract> S copyOf(S copy) {
		return super.copyOf(copy);
	}

	@Override
	public String getTypeLabel() {
		return getTypeLabel(ITypes.Extracts);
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

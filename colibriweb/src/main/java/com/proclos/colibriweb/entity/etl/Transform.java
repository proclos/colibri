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

import java.util.ArrayList;
import java.util.List;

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
@DiscriminatorValue(ComponentTypes.TRANSFORM_Value)
public class Transform extends Component implements ICopyable<Transform> {

	/**
	 * 
	 */
	private static final long serialVersionUID = 5679796492291645532L;
	@Transient
	private Connection connection;

	@Transient
	private List<Function> functions = new ArrayList<Function>();

	public Transform() {
		setdType(ComponentTypes.TRANSFORM);
	}

	public List<Function> getFunctions() {
		return functions;
	}

	public void setFunctions(List<Function> functions) {
		this.functions = functions;
	}

	@Override
	public Transform copyOf() {
		return copyOf(new Transform());
	}

	@Override
	public <S extends Transform> S copyOf(S copy) {
		return super.copyOf(copy);
	}

	@Override
	public String getTypeLabel() {
		return getTypeLabel(ITypes.Transforms);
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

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

package com.proclos.colibriweb.entity;

import java.time.Instant;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.persistence.IPersistable;

public interface IBaseEntity extends IPersistable {

	public Boolean getActive();

	public Instant getCreationDate();

	public ColibriUser getCreator();

	public Instant getModificationDate();

	public ColibriUser getModificator();

	public void initialize(int level);

	public void setActive(Boolean active);

	public default void setModificationDate(Instant modificationDate) {
	}

	public default boolean isReadOnly() {
		return false;
	}

	public default void setCreator(ColibriUser creator) {
	}

	public default void setModificator(ColibriUser modificator) {
	}

}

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

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.user.ColibriUser;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;

@Entity
public class UserSetting extends BaseEntity {

	private static final long serialVersionUID = 1680751524644267804L;
	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriUser user;
	private String setId;
	private String setValue;
	
	public UserSetting() {}
	public UserSetting(ColibriUser user, String setId) {
		this.user = user;
		this.setId = setId;
		this.setValue = null;
	}
	public UserSetting(ColibriUser user, String setId, String setValue) {
		this.user = user;
		this.setId = setId;
		this.setValue = setValue;
	}	
	
	public ColibriUser getUser() {
		return user;
	}
	public void setUser(ColibriUser user) {
		this.user = user;
	}
	public String getSetId() {
		return setId;
	}
	public void setSetId(String setId) {
		this.setId = setId;
	}
	public String getSetValue() {
		return setValue;
	}
	public void setSetValue(String setValue) {
		this.setValue = setValue;
	}
}

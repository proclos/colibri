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
public class UserFavorit extends BaseEntity {

	private static final long serialVersionUID = -7023524313431134050L;
	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriUser user;
	private Long favId;
	private String clazz;
	private Integer type;
	private Integer sortOrder;
	
	public UserFavorit() {}
	public UserFavorit(ColibriUser user, Long favId) {
		this.user = user;
		this.favId = favId;
	}
	
	public ColibriUser getUser() {
		return user;
	}
	public void setUser(ColibriUser user) {
		this.user = user;
	}
	
	public Long getFavId() {
		return favId;
	}
	public void setFavId(Long favId) {
		this.favId = favId;
	}
	public Integer getType() {
		return type;
	}
	public void setType(Integer type) {
		this.type = type;
	}
	public Integer getSortOrder() {
		return sortOrder;
	}
	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}
	public String getClazz() {
		return clazz;
	}
	public void setClazz(String clazz) {
		this.clazz = clazz;
	}
	
}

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

package com.proclos.colibriweb.entity.user;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ICopyable;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

@Entity
public class RolePermission extends BaseEntity implements ICopyable<RolePermission>
{
	/**
	 * 
	 */
	private static final long serialVersionUID = -3279011652524954045L;
	private String target;
	private String action;
	private String discriminator;
	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriRole owner;
	
	public RolePermission() {}
	
	public RolePermission(ColibriRole owner, String action) {
		setAction(action);
		setOwner(owner);
		owner.getPermissions().add(this);
	}
	
	@Override
	@PrePersist
	@PreUpdate
	public void prePersist() {
		super.prePersist();
		setTarget(owner.getScope());
	}

	public String getTarget()
	{
		return target;
	}

	public void setTarget(String target)
	{
		this.target = target;
	}

	public String getAction()
	{
		return action;
	}

	public void setAction(String action)
	{
		this.action = action;
	}

	public String getDiscriminator()
	{
		return discriminator;
	}

	public void setDiscriminator(String discriminator)
	{
		this.discriminator = discriminator;
	}
	
	public ColibriRole getOwner() {
		return owner;
	}

	public void setOwner(ColibriRole owner) {
		this.owner = owner;
	}

	@Override
	public RolePermission copyOf() {
		return copyOf(new RolePermission());
	}

	@Override
	public <S extends RolePermission> S copyOf(S copy) {
		copy.setAction(getAction());
		copy.setOwner(getOwner());
		copy.setTarget(getTarget());
		copy.setDiscriminator(getDiscriminator());
		return copy;
	}
}

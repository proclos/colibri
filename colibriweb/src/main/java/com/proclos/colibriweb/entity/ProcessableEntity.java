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

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;

@MappedSuperclass
public abstract class ProcessableEntity extends BaseEntity {

	/**
	 * 
	 */
	private static final long serialVersionUID = 4331777824472977415L;
	
	private Integer processCount = 0;;
	private Integer processTime = 0;
	private Integer lastProcessTime = 0;
	
	public void setProcessCount(Integer processCount) {
		this.processCount = processCount;
	}
	
	public Integer getProcessCount() {
		return processCount;
	}
	
	public void setProcessTime(Integer processTime) {
		this.processTime = processTime;
	}
	
	public Integer getProcessTime() {
		return processTime;
	}
	
	public void setLastProcessTime(Integer lastProcessTime) {
		this.lastProcessTime = lastProcessTime;
	}
	
	public Integer getLastProcessTime() {
		return lastProcessTime;
	}
	
	@Transient
	public int getAverageProcessTime() {
		return (processCount != null && processCount > 0) ? processTime / processCount : 0;
	}
	
	@Transient
	public void addNewProcessTime(Integer processTime) {
		lastProcessTime = processTime;
		if (this.processTime == null) this.processTime = 0;
		this.processTime += lastProcessTime;
		if (processCount == null) processCount = 0;
		processCount ++;
	}

}

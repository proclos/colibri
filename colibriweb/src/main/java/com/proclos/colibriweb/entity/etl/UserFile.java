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

import java.text.DecimalFormat;
import java.time.Instant;
import java.util.List;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.user.ColibriGroup;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Transient;
import jakarta.persistence.TypedQuery;

@Entity
public class UserFile extends BaseEntity {

	/**
	 * 
	 */
	private static final long serialVersionUID = 5732903245411180948L;

	public UserFile() {
	}

	public UserFile(Long id, String name, Long size, Instant modificationDate) {
		setId(id);
		setFileName(name);
		setSize(size);
		setModificationDate(modificationDate);
	}

	private String fileName;
	private Long size;
	@Lob
	private byte[] data;
	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriGroup group;

	@Transient
	public String getName() {
		return getFileName();
	}

	@Transient
	public String getLabel() {
		return getFileName();
	}

	public byte[] getData() {
		return data;
	}

	public String getFileName() {
		return fileName;
	}

	public Long getSize() {
		return size;
	}

	public String getSizeString() {

		Double ret = size == null ? 0.0 : 1.0 * size;
		int exp = 0;

		while (ret >= 1024 && exp < 3) {
			ret /= 1024;
			exp++;
		}

		String prefix[] = { "B", "kB", "MB", "GB" };
		DecimalFormat df = new DecimalFormat("#,##0.00");

		return df.format(ret) + " " + prefix[exp];
	}

	public void setData(byte[] data) {
		this.data = data;
	}

	public void setFileName(String fileName) {
		this.fileName = fileName;
	}

	public void setSize(Long size) {
		this.size = size;
	}

	public ColibriGroup getGroup() {
		return group;
	}

	public void setGroup(ColibriGroup group) {
		this.group = group;
	}

	/**
	 * The id of the file a project file names (a view's export template): by group (none = a file without group) and
	 * file name; of several, the one of the given size, else the newest. Null when there is none.
	 */
	public static Long resolve(EntityManager manager, String groupName, String fileName, String size) {
		if (fileName == null) {
			return null;
		}
		TypedQuery<UserFile> query = manager.createQuery("from UserFile f where f.fileName = :name and "
				+ (groupName != null ? "f.group.name = :group" : "f.group is null") + " order by f.modificationDate desc nulls last, f.id desc", UserFile.class)
				.setParameter("name", fileName);
		if (groupName != null) {
			query.setParameter("group", groupName);
		}
		List<UserFile> files = query.getResultList();
		for (UserFile f : files) {
			if (size != null && f.getSize() != null && size.equals(String.valueOf(f.getSize()))) {
				return f.getId();
			}
		}
		return files.isEmpty() ? null : files.get(0).getId();
	}

}

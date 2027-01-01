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

package com.proclos.colibriweb.modules.user;

import java.util.ArrayList;
import java.time.Instant;
import java.util.List;

import org.primefaces.event.FileUploadEvent;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.EntityController;

import jakarta.enterprise.context.Dependent;
import jakarta.transaction.Transactional;

@Dependent
public class UserEditor extends EntityController<ColibriUser> {
	private List<UserFile> userFiles;
	private List<UserFile> filteredUserFiles;
	private PanelHelper userPanel = null;
	private String widgetId = "userEditor";

	public String getWidgetId() {
		return widgetId;
	}

	public void setWidgetId(String id) {
		this.widgetId = id;
	}

	@Override
	public Class<ColibriUser> getEntityClass() {
		return ColibriUser.class;
	}

	public PanelHelper getUserPanel() {
		if (userPanel == null) {
			userPanel = new PanelHelper(false, null, widgetId, widgetId);
		}
		return userPanel;
	}

	@Transactional
	public void deleteUserFile(UserFile file) {
		getEntityManager().createQuery("delete from UserFile f where f.id = :id").setParameter("id", file.getId()).executeUpdate();
		userFiles = null;
	}

	@Transactional
	public void importFile(FileUploadEvent event) {
		byte[] uploadedFile = event.getFile().getContent();
		String filename = event.getFile().getFileName();
		UserFile userFile = null;
		for (UserFile f : getUserFiles()) {
			if (f.getFileName().equals(filename)) {
				userFile = getEntityManager().find(UserFile.class, f.getId());
				addWarnMessage("File " + filename + " has been replaced with newer version.");
				break;
			}
		}
		if (userFile == null) {
			userFile = new UserFile();
		}
		if (uploadedFile != null) {
			userFile.setFileName(filename);
			userFile.setData(uploadedFile);
			userFile.setSize(event.getFile().getSize());
			userFile.setGroup(null);
			getEntityManager().persist(userFile);
			getEntityManager().flush();
			// fix for #398
			getInstance().getUserFiles().add(userFile);
		}
		userFiles = null;
	}

	public List<UserFile> getUserFiles() {
		if (userFiles == null) {
			userFiles = new ArrayList<>();
			@SuppressWarnings("unchecked")
			List<Object[]> filesData = getEntityManager()
					.createQuery("select f.id, f.fileName, f.size, f.modificationDate from UserFile f where f.group is null and f.creator.id = :id")
					.setParameter("id", getInstance().getId()).getResultList();
			for (Object[] f : filesData) {
				UserFile fp = new UserFile((Long) f[0], (String) f[1], (Long) f[2], (Instant) f[3]);
				userFiles.add(fp);
			}
		}
		return userFiles;
	}

	public List<UserFile> getFilteredUserFiles() {
		return filteredUserFiles;
	}

	public void setFilteredUserFiles(List<UserFile> filteredUserFiles) {
		this.filteredUserFiles = filteredUserFiles;
	}

	@Override
	public void clear() {
		super.clear();
		filteredUserFiles = null;
		userFiles = null;
	}

	public void open(Long id) {
		if (id == null) {
			return;
		}
		clear();
		select(id);
		getUserPanel().setPanelExpanded(true);
	}

	public void open() {
		open(getRequestParameterLong("id"));
	}

	public void close() {
		getUserPanel().setPanelExpanded(false);
		refreshInstance();
	}

}
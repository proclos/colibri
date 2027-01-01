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

import java.io.Serializable;
import java.util.ArrayList;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.primefaces.event.FileUploadEvent;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.extension.Extensions;
import com.proclos.colibriweb.extension.GroupMembers;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.MasterDataList;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;

import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Named("groupModule")
@ViewScoped
public class GroupModule implements IModule<ColibriGroup>, Serializable {

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	Instance<GroupEditor> editorProvider;

	@Inject
	Instance<GroupList> listProvider;

	protected GroupEditor editor;

	protected GroupList list;

	@Dependent
	public static class GroupList extends MasterDataList<ColibriGroup> {

		@Override
		public Class<ColibriGroup> getEntityClass() {
			return ColibriGroup.class;
		}

		@Override
		protected void preRemove(ColibriGroup instance, EntityManager enityManager) {
			String sql = "delete from colibriuser_colibrigroup where groups_id = " + instance.getId();
			getEntityManager().createNativeQuery(sql).executeUpdate();
			getEntityManager().createNativeQuery("delete from producercompany_producer where producers_id = :id").setParameter("id", instance.getId())
					.executeUpdate();
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<ColibriGroup, ?> criteriaWrapper) {
			if (!getCurrentUser().hasRole(userSession.getCurrentScope().getAdminRole())) {

				// --- Restriction to users within currentUser's UserGroups ---
				criteriaWrapper.addPredicate(criteriaWrapper.getRoot().get("id").in(visibleGroupIds(getCurrentUser())));
				// ------------------------------------------------------------
			}
			super.applyCustomFilters(criteriaWrapper);
		}

		/** Reads the members and users of all the groups at once first: each group would run its own queries for them. */
		@Override
		protected void initializeResults(List<ColibriGroup> results, int initLevel) {
			if (initLevel >= 0 && results.size() > 1) {
				Map<Long, GroupMembers.Ids> members = Extensions.groupMembers().read(results, getEntityManager());
				for (ColibriGroup group : results) {
					group.setMembers(members.getOrDefault(group.getId(), GroupMembers.Ids.NONE));
				}
				getEntityManager().createQuery("select distinct g from ColibriGroup g left join fetch g.users where g in :groups", ColibriGroup.class)
						.setParameter("groups", results).getResultList();
			}
			super.initializeResults(results, initLevel);
		}

		/** The ids of the user's own groups; without a group an id no group has, so that the list is empty. */
		static List<Long> visibleGroupIds(ColibriUser user) {
			List<Long> ids = user.getGroups().stream().map(ColibriGroup::getId).collect(Collectors.toList());
			ids.add(-1L);
			return ids;
		}

	}

	@Dependent
	public static class GroupEditor extends EntityController<ColibriGroup> {
		private List<UserFile> groupFiles;
		private List<UserFile> filteredGroupFiles;

		private PanelHelper groupPanel = null;
		private String widgetId = "groupEditor";

		public PanelHelper getGroupPanel() {
			if (groupPanel == null) {
				groupPanel = new PanelHelper(false, null, widgetId, widgetId);
			}
			return groupPanel;
		}

		@Override
		public Class<ColibriGroup> getEntityClass() {
			return ColibriGroup.class;
		}

		/** The groups the list shows: an administrator of the scope all, others their own. */
		static boolean mayOpen(ColibriUser user, String adminRole, Long groupId) {
			return user.hasRole(adminRole) || GroupList.visibleGroupIds(user).contains(groupId);
		}

		private boolean mayOpen(Long groupId) {
			return mayOpen(getCurrentUser(), userSession.getCurrentScope().getAdminRole(), groupId);
		}

		@Override
		protected void postSelectSecurityCheck(ColibriGroup group) throws UnauthorizedException {
			super.postSelectSecurityCheck(group);
			if (!mayOpen(group.getId())) {
				throw new UnauthorizedException("Not a group of the user: " + group.getId());
			}
		}

		@Transactional
		public void deleteGroupFile(UserFile file) {
			Security.instance().checkRestriction(Security.MANAGE);
			getEntityManager().createQuery("delete from UserFile f where f.id = :id and f.group.id = :group").setParameter("id", file.getId())
					.setParameter("group", getInstance().getId()).executeUpdate();
			groupFiles = null;
		}

		public List<UserFile> getGroupFiles() {
			if (groupFiles == null && isManaged()) {
				groupFiles = new ArrayList<>();
				@SuppressWarnings("unchecked")
				List<Object[]> filesData = getEntityManager()
						.createQuery("select f.id, f.fileName, f.size, f.modificationDate from UserFile f where f.group.id = :id")
						.setParameter("id", getInstance().getId()).getResultList();
				for (Object[] f : filesData) {
					UserFile fp = new UserFile((Long) f[0], (String) f[1], (Long) f[2], (Instant) f[3]);
					groupFiles.add(fp);
				}
			}
			return groupFiles;
		}

		@Transactional
		public void importFile(FileUploadEvent event) {
			Security.instance().checkRestriction(Security.MANAGE);
			byte[] uploadedFile = event.getFile().getContent();
			String filename = event.getFile().getFileName();
			UserFile groupFile = null;
			for (UserFile f : getGroupFiles()) {
				if (f.getFileName().equals(filename)) {
					groupFile = getEntityManager().find(UserFile.class, f.getId());
					addWarnMessage("File " + filename + " has been replaced with newer version.");
					break;
				}
			}
			if (groupFile == null) {
				groupFile = new UserFile();
			}
			if (uploadedFile != null) {
				groupFile.setFileName(filename);
				groupFile.setData(uploadedFile);
				groupFile.setSize(event.getFile().getSize());
				groupFile.setGroup(getEntityManager().find(ColibriGroup.class, getInstance().getId()));
				getEntityManager().persist(groupFile);
				getEntityManager().flush();
			}
			groupFiles = null;
		}

		@Override
		public void clear() {
			super.clear();
			groupFiles = null;
			filteredGroupFiles = null;
		}

		public void open(Long id) {
			if (id == null) {
				return;
			}
			if (!mayOpen(id)) { // e.g. another group of a user shown in the list
				addWarnMessage("You can open only groups you are a member of.");
				return;
			}
			clear();
			select(id);
			getGroupPanel().setPanelExpanded(true);
		}

		public void open() {
			open(getRequestParameterLong("id"));
		}

		public void close() {
			getGroupPanel().setPanelExpanded(false);
			refreshInstance();
		}

		public List<UserFile> getFilteredGroupFiles() {
			return filteredGroupFiles;
		}

		public void setFilteredGroupFiles(List<UserFile> filteredGroupFiles) {
			this.filteredGroupFiles = filteredGroupFiles;
		}

	}

	@Override
	public GroupEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public GroupList getList() {
		if (list == null) {
			list = provideList();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	public GroupList provideList() {
		return listProvider.get();
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(userSession.getCurrentScope().getName(), GroupModule.class);
	}

	@Override
	public void init() {
		list = null;
		editor = null;
	}

	@Override
	public void takeScope() {
		userSession.setCurrentScope(getModuleConfig().getScope());
	}
}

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

package com.proclos.colibriweb.etl.location;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.time.Instant;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.util.IOUtils;
import org.hibernate.Session;

import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.EntityCriteria;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.file.FileDescriptor;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.file.IFileLocationProvider;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.transaction.Transactional;

@ApplicationScoped
@Named
public class ColibriFileManagerProvider implements IFileLocationProvider {

	@Inject
	private EntityManager manager;

	public class ColibriFileManager implements IFileLocation, ILocationCallback<CFMFileDescriptor> {

		private static final Logger log = LogManager.getLogger(ColibriFileManager.class);
		private String username;
		private List<CFMFileDescriptor> files = new ArrayList<CFMFileDescriptor>();

		public ColibriFileManager(String username) {
			this.username = username;
		}

		@Override
		public String convertFilename(SSLModes sslMode, String filename) {
			return filename;
		}

		@Override
		public boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			try {
				return getUserFile(manager, filename, username) != null;
			} catch (NoResultException e) {
				return false;
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			}
		}

		@Override
		public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			try {
				UserFile file = getUserFile(manager, filename, username);
				if (file != null) {
					return new ByteArrayInputStream(file.getData());
				}
				throw new ComponentRuntimeException("File " + filename + " not found in userspace file manager");
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
			}
		}

		@Override
		public long getResponseLastModified(String urlstring, SSLModes sslMode, String user, String password) {
			try {
				UserFile file = getUserFile(manager, urlstring, username);
				if (file != null) {
					return file.getModificationDate().toEpochMilli();
				}
				return -1;
			} catch (Exception e) {
				return -1;
			} finally {
			}
		}

		@Override
		public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			try {
				UserFile file = getUserFile(manager, filename, username);
				if (file == null) {
					throw new ComponentRuntimeException("File " + filename + " not found in userspace file manager");
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
			}
		}

		public View getView(String projectName, String viewName) throws ComponentRuntimeException {
			return getUserView(projectName, viewName, username);
		}

		@Override
		public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			File file = new File(filename);
			File tempFile = FileUtil.getTempFile(file.getName());
			CFMFileDescriptor d = new CFMFileDescriptor();
			d.setFile(tempFile);
			d.setFilename(file.getName());
			files.add(d);
			try {
				return new LocationOutputStream<CFMFileDescriptor>(new FileOutputStream(tempFile), this, d);
			} catch (FileNotFoundException e) {
				throw new ComponentRuntimeException(e);
			}
		}

		@Override
		public void close() throws ComponentRuntimeException {
			for (CFMFileDescriptor f : files) {
				log.warn("FileManager Handler: Unsaved leftover " + f.getFilename() + " on output detected. Doing cleanup...");
				f.getFile().delete();
			}
			files.clear();
		}

		@Override
		public boolean isWriteable() {
			return true;
		}

		@Override
		public String getName() {
			return FileLocation.FILEMANAGER.toString();
		}

		@Override
		public void writeDone(CFMFileDescriptor info) throws IOException {
			if (files.contains(info)) { // ensure we process only once
				try {
					save(info.getFilename(), info.getFile(), username);
				} finally {
					info.getFile().delete();
					files.remove(info);
				}
			}
		}

		@Override
		public void readDone(CFMFileDescriptor info) throws IOException {
			// nothing to do
		}

		@Override
		public List<FileDescriptor> getFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user,
				String password) throws ComponentRuntimeException {
			return getUserFiles(dirname, excludeDir, regexp, recursive, sslMode, user, password, username);
		}

		@Override
		public boolean authRequired() {
			return false;
		}

	}

	@Override
	public ColibriFileManager provide(String username) {
		return new ColibriFileManager(username);
	}

	@Transactional
	public List<FileDescriptor> getUserFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user,
			String password, String username) throws ComponentRuntimeException {
		List<FileDescriptor> result = new ArrayList<>();
		try {
			Session session = manager.unwrap(Session.class);
			CriteriaQuery<UserFile> hqlCriteria = session.getCriteriaBuilder().createQuery("from UserFile", UserFile.class);
			EntityCriteria<UserFile> criteria = new EntityCriteria<>(manager, hqlCriteria);
			Join<?, ?> join = criteria.addJoin(null, "creator", JoinType.INNER);
			criteria.addPredicate(criteria.b().like(criteria.getRoot().get("fileName"), "%" + regexp + "%"));
			criteria.addPredicate(criteria.b().isNull(criteria.getRoot().get("group").get("id")));
			criteria.addPredicate(criteria.b().equal(join.get("username"), username));
			TypedQuery<UserFile> query = session.createQuery(criteria.applyCriteria());
			List<UserFile> files = query.getResultList();
			for (UserFile f : files) {
				result.add(FileDescriptor.ofFile(f.getFileName(), f.getFileName(), f.getModificationDate(), f.getSize()));
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Cannot get file list from handler Colibri: " + e.getMessage());
		} finally {
		}
		return result;
	}

	@Transactional
	protected UserFile getUserFile(EntityManager manager, String filename, String username) {
		Session session = manager.unwrap(Session.class);
		CriteriaQuery<UserFile> hqlCriteria = session.getCriteriaBuilder().createQuery("from UserFile", UserFile.class);
		EntityCriteria<UserFile> criteria = new EntityCriteria<>(manager, hqlCriteria);
		Join<?, ?> join = criteria.addJoin(null, "creator", JoinType.INNER);
		criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("fileName"), filename));
		criteria.addPredicate(criteria.b().isNull(criteria.getRoot().get("group").get("id")));
		criteria.addPredicate(criteria.b().equal(join.get("username"), username));
		TypedQuery<UserFile> query = session.createQuery(criteria.applyCriteria());
		return query.getSingleResult();
	}

	@Transactional
	protected void save(String filename, File file, String username) throws IOException {
		try {
			ColibriUser colibriUser = manager.createQuery("from ColibriUser u where u.username = :username", ColibriUser.class)
					.setParameter("username", username).getSingleResult();

			manager.createQuery("delete from UserFile u where u.fileName = :filename and u.creator.id = :userid and u.group.id is null")
					.setParameter("filename", filename).setParameter("userid", colibriUser.getId()).executeUpdate();

			UserFile userFile = new UserFile();
			userFile.setActive(true);
			userFile.setCreationDate(Instant.now());
			userFile.setModificationDate(Instant.now());
			userFile.setFileName(filename);
			userFile.setSize(file.length());
			userFile.setData(IOUtils.toByteArray(new FileInputStream(file)));
			userFile.setCreator(colibriUser);
			userFile.setModificator(colibriUser);
			manager.persist(userFile);
		} catch (Exception e) {
			throw new IOException(e);
		} finally {
		}
	}

	@Transactional
	public View getUserView(String projectName, String viewName, String username) throws ComponentRuntimeException {
		try {
			Session session = manager.unwrap(Session.class);
			CriteriaQuery<View> hqlCriteria = session.getCriteriaBuilder().createQuery("from View", View.class);
			EntityCriteria<View> criteria = new EntityCriteria<>(manager, hqlCriteria);
			Join<?, ?> join = criteria.addJoin(null, "project", JoinType.INNER);
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("name"), viewName));
			criteria.addPredicate(criteria.b().equal(join.get("name"), projectName));
			TypedQuery<View> query = session.createQuery(criteria.applyCriteria());
			List<View> views = query.getResultList();
			List<View> saved = views.stream().filter(v -> !(v instanceof DashboardView)).toList();
			if (!saved.isEmpty()) {
				views = saved; // a dashboard's view may have the same name
			}
			if (views.isEmpty()) {
				throw new ComponentRuntimeException("View " + viewName + " not found in project " + projectName);
			}
			if (views.size() > 1) {
				throw new ComponentRuntimeException("Project " + projectName + " has " + views.size() + " views named " + viewName);
			}
			View view = views.get(0);
			view.initialize(2);
			return view;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
		}
	}

}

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

package com.proclos.colibriweb.system;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.util.Arrays;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.persistence.IDatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.persistence.impl.TransientStoreManager;
import com.proclos.etl.core.util.Tuple;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@ApplicationScoped
@Named("colibriStoreManager")
public class ColibriStoreManager implements IDatastoreManager {

	private static final Logger log = LogManager.getLogger(ColibriStoreManager.class);

	@Inject
	private EntityManager manager;

	private TransientStoreManager mem = new TransientStoreManager() {
		@Override
		protected IStore createStore(PersistorDefinition definition) throws ComponentRuntimeException {
			StoreInfo d = new StoreInfo(definition);
			return d;
		}

		@Override
		public IStore get(String key) {
			IStore store = super.get(key);
			if (store == null) {
				store = getPersistent(key);
			}
			return store;
		}
	};

	@Transactional
	public void init(@Observes StartupEvent ev) {
		try {
			List<StoreInfo> stores = manager.createQuery("from StoreInfo where active = true order by id asc", StoreInfo.class).getResultList();
			for (StoreInfo store : stores) {
				mem.add(store);
			}
		} catch (Exception e) {
			log.warn("Stores not loaded at start: " + Errors.describe(e), e);
		} finally {
		}
	}

	@Override
	public void add(IStore store) throws ComponentRuntimeException {
		// nothing to do here, all done in provide
	}

	@Override
	public IStore get(String key) {
		return mem.get(key);
	}

	@Override
	@Transactional
	public String[] getKeys() {
		Set<String> result = new HashSet<String>();
		try {
			List<String> keys = manager.createQuery("select key from StoreInfo", String.class).getResultList();
			for (int i = 0; i < keys.size(); i++) {
				result.add(keys.get(i).toUpperCase()); // as the in-memory keys, so a store isn't listed twice
			}
		} finally {
		}
		result.addAll(Arrays.asList(mem.getKeys()));
		return result.toArray(new String[result.size()]);
	}

	@Transactional
	protected IStore getPersistent(String key) {
		try {
			// keys are case-insensitive (TransientStoreManager); stored ones are in their locator's case
			return manager.createQuery("from StoreInfo where upper(key) = :key", StoreInfo.class).setParameter("key", key.toUpperCase()).getSingleResultOrNull();
		} finally {
		}
	}

	@Transactional
	public StoreInfo persist(StoreInfo store) throws ComponentRuntimeException {
		try {
			if (store.getId() == null) {
				store.setModificationDate(Instant.now());
				manager.persist(store);
			} else {
				StoreInfo persistent = manager.find(StoreInfo.class, store.getId());
				store.setModificationDate(Instant.now());
				if (persistent == null) {
					// the row went away under the in-memory cache (e.g. its project was deleted and restored): store it anew
					store.setId(null);
					store.setVersion(null);
					manager.persist(store);
				} else {
					store.setVersion(persistent.getVersion()); // ignore optimistic lock exceptions since we do not return state here
					Project project = persistent.getProject();
					ColibriUser creator = persistent.getCreator();
					StoreInfo merged = manager.merge(store);
					// the end of a run sets them in the row only (JobRunner): a store written again keeps them, else it belonged to no project while its load runs
					if (merged.getProject() == null) {
						merged.setProject(project);
					}
					if (merged.getCreator() == null) {
						merged.setCreator(creator);
					}
				}
			}
			return store;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
			manager.flush();
		}
	}

	@Override
	public Tuple<IStore, Boolean> provide(PersistorDefinition definition, boolean writeable) throws ComponentRuntimeException {
		Tuple<IStore, Boolean> result = mem.provide(definition, writeable);
		if (result != null && !definition.isTransientStore() && result.getFirst() instanceof StoreInfo) {
			try {
				IStore persistenStore = persist((StoreInfo) result.getFirst());
				return new Tuple<IStore, Boolean>(persistenStore, result.getSecond());
			} catch (ComponentRuntimeException | RuntimeException e) {
				if (Boolean.TRUE.equals(result.getSecond())) {
					((StoreInfo) result.getFirst()).abortWrite(); // its stream was started: don't leave a COPY waiting for data
				}
				throw e;
			}
		}
		return result;
	}

	/** Drops a store from the in-memory cache only (its row was deleted elsewhere, e.g. with its project). */
	public void forget(IStore store) {
		try {
			mem.remove(store);
		} catch (ComponentRuntimeException e) {
			// not cached
		}
	}

	@Override
	@Transactional
	public void remove(IStore store) throws ComponentRuntimeException {
		mem.remove(store);
		if (store instanceof StoreInfo && ((StoreInfo) store).getId() != null) {
			StoreInfo info = (StoreInfo) store;
			try {
				info = manager.find(StoreInfo.class, info.getId());
				if (info != null) {
					manager.remove(info);
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
			}
		}
	}

}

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

import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import org.apache.logging.log4j.Level;
import org.hibernate.Session;

import com.proclos.colibriweb.entity.etl.ExecutionDetail;
import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.colibriweb.entity.etl.ExecutionMessage;
import com.proclos.colibriweb.modules.EntityCriteria;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.IExecutionDetail;
import com.proclos.etl.core.execution.IStateManager;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.transaction.Transactional;

@ApplicationScoped
@Named("colibriStateManager")
public class ColibriStateManager implements IStateManager {

	@Inject
	private EntityManager entityManager;

	public EntityManager getEntityManager() {
		return entityManager;
	}

	@Transactional
	public <T> T withEntityManager(Function<EntityManager, T> work) throws ComponentRuntimeException {
		return work.apply(entityManager);
	}

	@Transactional
	public void withEntityManager(Consumer<EntityManager> work) throws ComponentRuntimeException {
		work.accept(entityManager);
	}

	@SuppressWarnings("unchecked")
	@Override
	@Transactional
	public List<ExecutionDetail> getExecutionDetails(long stateId) throws ComponentRuntimeException {
		EntityManager manager = getEntityManager();
		try {
			List<ExecutionDetail> result = manager.createQuery("from ExecutionDetail where executionInfo.id = :id").setParameter("id", stateId).getResultList();
			return result;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
		}
	}

	/** hands the log records still waiting in the batch queue to the exporter, which counts errors and warnings */
	@Override
	public void flushLog() {
		ExecutionLogInterceptor.flush();
	}

	@Override
	@Transactional
	public String getMessagesText(ExecutionState state, String type, Long timestamp, int start, int pagesize) throws ComponentRuntimeException {
		EntityManager manager = getEntityManager();
		try {
			// a job script or a REST client may ask while the execution runs: store the records still waiting in the batch
			// queue first, which also brings the error and warning counts of the state up to date
			ExecutionLogInterceptor.flush();
			Session session = manager.unwrap(Session.class);
			CriteriaQuery<ExecutionMessage> hqlCriteria = session.getCriteriaBuilder().createQuery("from ExecutionMessage", ExecutionMessage.class);
			EntityCriteria<ExecutionMessage> criteria = new EntityCriteria<>(manager, hqlCriteria);
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("executionInfo").get("id"), state.getId()));
			boolean getFull = timestamp == null;
			if (timestamp == null) {
				timestamp = 0l;
			}
			if (type != null) {
				criteria.addPredicate(criteria.b().le(criteria.getRoot().get("intType"), Level.toLevel(type).intLevel()));
			}
			criteria.addPredicate(criteria.b().ge(criteria.getRoot().get("timestamp"), timestamp));
			criteria.addOrder(criteria.b().asc(criteria.getRoot().get("id")));
			TypedQuery<ExecutionMessage> query = session.createQuery(criteria.applyCriteria());
			if (start != 0) {
				query.setFirstResult(start);
			}
			if (pagesize != 0) {
				query.setMaxResults(pagesize);
			}
			List<ExecutionMessage> results = query.getResultList();
			StringBuffer buffer = new StringBuffer();
			for (ExecutionMessage m : results) {
				buffer.append(m.getMessage());
				if (buffer.charAt(buffer.length() - 1) != '\n') {
					buffer.append('\n');
				}
			}
			// If no log messages available check for first error message from
			// configuration phase
			if (buffer.length() == 0 && state.getFirstErrorMessage() != null && getFull) {
				buffer.append("Configuration Error : " + state.getFirstErrorMessage());
			}
			return buffer.toString();
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
		}
	}

	/**
	 * Fetches only the {@link ExecutionMessage}s persisted after {@code afterId} for live log tailing (e.g. the JSF log panel poller). Unlike
	 * {@link #getMessagesText}, which serves the REST log endpoint and the job scripts (messages from a point in time on), this is a plain forward cursor over message ids.
	 */
	@Transactional
	public List<ExecutionMessage> getNewMessages(Long executionId, Long afterId) throws ComponentRuntimeException {
		EntityManager manager = getEntityManager();
		try {
			return manager
					.createQuery("from ExecutionMessage m where m.executionInfo.id = :executionId and m.id > :afterId order by m.id asc",
							ExecutionMessage.class)
					.setParameter("executionId", executionId).setParameter("afterId", afterId != null ? afterId : 0L).getResultList();
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	@Transactional
	public ExecutionState getResult(Long id) throws ComponentRuntimeException {
		EntityManager manager = getEntityManager();
		try {
			return manager.find(ExecutionInfo.class, id);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		} finally {
		}
	}

	@Override
	public IExecutionDetail provideDetail() {
		return new ExecutionDetail();
	}

	@Override
	@Transactional
	public ExecutionState provideState(ExecutionTypes type, Locator locator) throws ComponentRuntimeException {
		ExecutionInfo state = new ExecutionInfo(locator);
		state.setExecutionType(type);
		state.setModificationDate(Instant.now());
		save(state);
		state.init();
		return state;
	}

	@Override
	@Transactional
	public void remove(ExecutionState state) throws ComponentRuntimeException {
		if (state instanceof ExecutionInfo) {
			EntityManager manager = getEntityManager();
			try {
				manager.createNativeQuery("delete from executionmessage where executioninfo_id = :id").setParameter("id", state.getId()).executeUpdate();
				manager.createNativeQuery("delete from executiondetail where executioninfo_id = :id").setParameter("id", state.getId()).executeUpdate();
				manager.createNativeQuery("delete from executioninfo where id = :id").setParameter("id", state.getId()).executeUpdate();
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
			}

		}
	}

	@Override
	@Transactional
	public boolean save(ExecutionState state) throws ComponentRuntimeException {
		if (!state.isExecutable() && state.getParentId() != null && state.getId() != null) {
			// remove temporary parallel state after run, since all info is stored in main
			// state.
			remove(state);
		} else if (!state.isTransientState() && state instanceof ExecutionInfo) {
			ExecutionInfo info = (ExecutionInfo) state;
			EntityManager manager = getEntityManager();
			try {
				if (info.getId() == null) {
					manager.persist(info);
				} else {
					ExecutionInfo persistent = manager.createQuery("from ExecutionInfo where id = :id", ExecutionInfo.class).setParameter("id", info.getId())
							.getSingleResultOrNull();
					if (persistent != null) {
						persistent.copyRuntimeFrom(info);
						info = persistent;
					}
				}
				if (!state.isExecutable() && !state.getDetails().isEmpty()) {
					// write only when finished
					for (IExecutionDetail d : state.getDetails().values()) {
						if (d instanceof ExecutionDetail) {
							ExecutionDetail detail = (ExecutionDetail) d;
							if (detail.getExecutionInfo() == null) {
								detail.setExecutionInfo(info);
							}
							HibernateUtil.checkMerge(manager, detail);
						}
					}
					state.getDetails().clear();
				}
				if (!state.isExecutable()) {
					// This is a root execution's final save (parallel sub-execution states never reach here - they go through remove() above
					// instead, since they always have a parentId). Force pending OTel log records out now, so the last batch of this
					// execution's own messages is already persisted by the time the UI's poller observes the terminal status and stops asking.
					ExecutionLogInterceptor.flush();
				}
				manager.flush();
				return true;
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
			}
		}
		return false;
	}

}

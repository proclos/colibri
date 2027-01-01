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

package com.proclos.colibriweb.modules;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Session;

import com.proclos.colibriweb.entity.IBaseEntity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

public class CriteriaWrapper<T extends IBaseEntity, S> {
	private static final Logger logger = LogManager.getLogger(CriteriaWrapper.class);

	public static final String CRITERIA_ROOT_NAME = "ROOT";
	public static final String IDPROPERTY = "id";

	private CriteriaBuilder builder;
	private CriteriaQuery<S> criteria;
	private Map<String, Root<?>> rootMap = new HashMap<>();
	private Map<String, Join<?, ?>> joinMap = new HashMap<>();
	private Map<String, Subquery<?>> subQueryMap = new HashMap<>();
	private Map<String, List<Predicate>> predicateMap = new HashMap<>();
	private List<Order> orders = new LinkedList<>();
	private EntityManager entityManager;

	public CriteriaWrapper(EntityManager entityManager, CriteriaQuery<S> baseQuery, Class<T> entityClass) {
		this.entityManager = entityManager;
		this.builder = entityManager.getCriteriaBuilder();
		criteria = baseQuery;
		Root<?> root = baseQuery.getRoots().iterator().next();
		rootMap.put(CRITERIA_ROOT_NAME, root);
	}

	public String getKey(String alias) {
		if (alias == null) {
			return CRITERIA_ROOT_NAME;
		}
		return alias;
	}

	public Root<?> getRoot() {
		String key = getKey(null);
		return rootMap.get(key);
	}

	public From<?, ?> getPath(String alias) {
		String key = getKey(alias);
		if (rootMap.containsKey(key)) {
			return rootMap.get(key);
		} else {
			return joinMap.get(key);
		}
	}

	public Join<?, ?> addJoin(String baseAlias, String joinField, JoinType joinType) throws CriteriaBuildException {
		From<?, ?> basePath = getPath(baseAlias);
		if (basePath == null) {
			throw new CriteriaBuildException("Base path " + baseAlias + " not found.");
		}
		String joinAlias = baseAlias == null ? joinField : baseAlias + "_" + joinField;
		From<?, ?> joinPath = getPath(joinAlias);
		if (joinPath == null) {
			Join<?, ?> join = basePath.join(joinField, joinType);
			joinMap.put(joinAlias, join);
			join.alias(joinAlias);
		}
		return joinMap.get(joinAlias);
	}

	public Subquery<?> addIdSubquery(Class<?> subClass, Root<?> root, String alias) {
		Subquery<?> subquery = subQueryMap.get(getKey(alias));
		if (subquery == null) {
			subquery = criteria.subquery(Long.class);
			Root<?> subRoot = subquery.from(subClass);
			rootMap.put(alias, subRoot);
			subquery.select(subRoot.get(IDPROPERTY));
			addPredicate(builder.in(root.get(IDPROPERTY)).value(subquery));
			subQueryMap.put(alias, subquery);
		}
		return subquery;
	}

	public void addOrder(Order order) {
		orders.add(order);
	}

	public boolean hasOrders() {
		return !orders.isEmpty() || !criteria.getOrderList().isEmpty();
	}

	public void clearOrders() {
		orders.clear();
	}

	public void addPredicate(Predicate predicate) {
		addPredicate(predicate, CRITERIA_ROOT_NAME);
	}

	public void addPredicate(Predicate predicate, String queryAlias) {
		List<Predicate> predicates = predicateMap.get(getKey(queryAlias));
		if (predicates == null) {
			predicates = new LinkedList<>();
			predicateMap.put(queryAlias, predicates);
		}
		predicates.add(predicate);
	}

	public CriteriaQuery<S> applyCriteria() throws CriteriaBuildException {
		if (criteria.getOrderList().isEmpty()) { // not set externally by UI
			criteria.orderBy(orders);
		}
		for (String key : predicateMap.keySet()) {
			Subquery<?> query = subQueryMap.get(key);
			List<Predicate> predicates = predicateMap.get(key);
			if (query != null) {
				query.where(builder.and(predicates.toArray(new Predicate[predicates.size()])));
			} else if (key.equals(CRITERIA_ROOT_NAME)) {
				Predicate original = criteria.getRestriction();
				if (original != null) {
					predicates.add(original);
				}
				criteria.where(builder.and(predicates.toArray(new Predicate[predicates.size()])));
			} else {
				throw new CriteriaBuildException("No query with alias " + key + " present.");
			}
		}
		return criteria;
	}

	public EntityManager getEntityManager() {
		return entityManager;
	}

	public Session getSession() {
		return entityManager.unwrap(Session.class);
	}

	public CriteriaBuilder b() {
		return builder;
	}
}

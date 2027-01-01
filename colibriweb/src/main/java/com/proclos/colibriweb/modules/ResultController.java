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

import com.proclos.etl.core.util.Errors;

import java.beans.PropertyDescriptor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.hibernate.Session;
import org.hibernate.query.criteria.JpaExpression;
import org.hibernate.query.sqm.internal.SqmQueryImpl;
import org.jboss.logging.Logger;
import org.primefaces.context.PrimeApplicationContext;
import org.primefaces.model.FilterMeta;
import org.primefaces.model.LazyDataModel;
import org.primefaces.model.SortMeta;
import org.primefaces.model.SortOrder;
import org.primefaces.util.ComponentUtils;
import org.primefaces.util.Constants;
import org.primefaces.util.LocaleUtils;
import org.primefaces.util.PropertyDescriptorResolver;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.Redirect;
import com.proclos.colibriweb.system.UserSession;

import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.transaction.Transactional;

public abstract class ResultController<T extends IBaseEntity> extends LazyDataModel<T> implements IResultController<T> {


	/**
	 * 
	 */
	private static final long serialVersionUID = -3022157913665137498L;

	/**
	 * 
	 */
	public static final int DEFAULT_MAX_RESULTS = 100;

	protected boolean dirty;

	protected Long resultCount;

	protected List<T> results;

	protected List<T> masterdata;
	private Integer masterDataCount;

	protected Integer firstResult = 0;

	@Override
	public Integer getFirstResult() {
		return firstResult;
	}

	public void setFirstResult(Integer firstResult) {
		this.firstResult = firstResult;
	}

	public abstract Class<T> getEntityClass();

	@Inject
	protected Logger log;

	@Inject
	protected UserSession userSession;

	@Inject
	protected EntityManager entityManager;

	public EntityManager getEntityManager() {
		return entityManager;
	}

	protected ColibriUser getCurrentUser() {
		if (userSession != null) {
			return userSession.getCurrentUser();
		}
		return null;
	}

	protected void initializeResults(List<T> results, int initLevel) {
		if (initLevel >= 0) {
			results.forEach(r -> r.initialize(initLevel));
		}
	}

	@Transactional
	protected List<T> getAllResults(int initLevel, boolean activeOnly) {
		try {
			CriteriaQuery<T> hqlCriteria = getSession().getCriteriaBuilder().createQuery("from " + getEntityClass().getSimpleName(), getEntityClass());
			hqlCriteria.distinct(true);
			CriteriaWrapper<T, T> criteriaWrapper = new CriteriaWrapper<T, T>(getEntityManager(), hqlCriteria, getEntityClass());
			applyCustomFilters(criteriaWrapper);
			if (activeOnly) {
				criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("active"), true));
			}
			List<T> results = getSession().createQuery(criteriaWrapper.applyCriteria()).getResultList();
			initializeResults(results, initLevel);
			return results;
		} catch (Exception e) {
			log.warn("ResultController.getAllResults failed: " + Errors.describe(e), e);
			return new ArrayList<>();
		}
	}

	@Override
	public List<T> getAllResults() {
		return getAllResults(-1, false);
	}

	@Override
	public List<T> getMasterData() {
		if (masterdata == null) {
			masterdata = getAllResults(2, true);
		}
		return masterdata;
	}

	@Override
	@Transactional
	public int getMasterDataCount() {
		if (masterdata != null) {
			return masterdata.size();
		}
		if (masterDataCount == null) {
			// the conditions of getAllResults(…, true)
			CriteriaQuery<Long> hqlCriteria = getSession().getCriteriaBuilder()
					.createQuery("select count(distinct id) from " + getEntityClass().getSimpleName(), Long.class);
			CriteriaWrapper<T, Long> criteriaWrapper = new CriteriaWrapper<T, Long>(getEntityManager(), hqlCriteria, getEntityClass());
			applyCustomFilters(criteriaWrapper);
			criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("active"), true));
			criteriaWrapper.clearOrders();
			masterDataCount = getEntityManager().createQuery(criteriaWrapper.applyCriteria()).getSingleResult().intValue();
		}
		return masterDataCount;
	}

	@Override
	public Integer getMaxResults() {
		return DEFAULT_MAX_RESULTS;
	}

	@Override
	public Long getResultCount() {
		if (resultCount == null) {
			initResultCount();
		}
		return resultCount;
	}

	@Override
	public List<T> getResults(int initLevel) {
		if (results == null) {
			queryResults(initLevel);
		}
		return results;
	}

	@Override
	public void reloadResults() {
		firstResult = 0;
		results = null;
		masterdata = null;
		masterDataCount = null;
	}

	/**
	 * Applies custom filters to the specified criteria. Subclasses can implement their own filter-logic here
	 * <p>
	 * Please note: the specified criteria should be handled with care. To avoid "duplicate association path"-errors add restrictions the following way: <blockquote>
	 * 
	 * <pre>
	 * {@link CriteriaWrapper#addCriterion(Restrictions.eq(&quot;myProperty&quot;, &quot;myValue&quot;))};
	 * </pre>
	 * 
	 * </blockquote> or <blockquote>
	 * 
	 * <pre>
	 * {@link CriteriaWrapper#addCriterion(&quot;mySubEntity&quot;, Restrictions.eq(&quot;myProperty&quot;, &quot;myValue&quot;))};
	 * </pre>
	 * 
	 * </blockquote> to create an association
	 * <p>
	 * This default implementation does nothing
	 * 
	 * @param criteriaWrapper
	 *            the {@link CriteriaWrapper} to use
	 */
	protected void applyCustomFilters(CriteriaWrapper<T, ?> criteriaWrapper) {
	}

	protected abstract String applyCustomRestrictions();

	protected abstract void addSearchPredicate(CriteriaWrapper<T, ?> criteriaWrapper);

	protected abstract void applyDefaultOrder(CriteriaWrapper<T, ?> criteriaWrapper);

	/**
	 * This method is called before the {@link #queryResults()} method execution. All previously loaded results are being evicted from the session cache
	 */
	protected void evictOldResults() {
		if (results != null && !results.isEmpty()) {
			Session session = getSession();
			for (T result : results) {
				session.evict(result);
			}
		}
	}

	/**
	 * This method is called after the {@link #queryResults()} method is called. Subclasses may implement their own logic here.
	 */
	protected void handleQueryComplete() {
	}

	/**
	 * Initializes the result count
	 */
	protected void initResultCount() {
		try {
			resultCount = Integer.valueOf(count(new HashMap<>())).longValue();
		} catch (NoResultException e) {
			resultCount = 0l;
		}
	}

	public Session getSession() {
		return getEntityManager().unwrap(Session.class);
	}

	/**
	 * Queries for results
	 */
	@Transactional
	protected void queryResults(int initLevel) {
		try {
			results = load(getFirstResult(), getMaxResults(), new HashMap<>(), new HashMap<>());
			if (results == null || results.isEmpty()) {
				resultCount = 0l;
			} else if (resultCount == null) {
				initResultCount();
			}
			initializeResults(results, initLevel);
		} catch (NoResultException e) {
			resultCount = 0l;
			results = new ArrayList<>();
		} finally {
			handleQueryComplete();
		}
	}

	@Override
	@Transactional
	public Boolean delete(Long id) {
		getEntityManager().clear(); // needed to remove all other entities from the session cache, since these might have references
		T instance = getEntityManager().find(getEntityClass(), id);
		if (instance != null) {
			getEntityManager().remove(instance);
			getEntityManager().flush();
			return true;
		}
		return false;
	}

	public void redirect(String viewId) {
		Redirect.redirect(viewId);
	}

	/*
	 * JPA Lazy model implementation
	 * 
	 */

	@Override
	public int count(Map<String, FilterMeta> filterBy) {
		CriteriaQuery<Long> hqlCriteria = getSession().getCriteriaBuilder()
				.createQuery("select count(distinct id) from " + getEntityClass().getSimpleName() + applyCustomRestrictions(), Long.class);

		CriteriaWrapper<T, Long> criteriaWrapper = new CriteriaWrapper<T, Long>(getEntityManager(), hqlCriteria, getEntityClass());
		applyFilters(criteriaWrapper.b(), hqlCriteria, criteriaWrapper.getRoot(), filterBy);
		applyCustomFilters(criteriaWrapper);
		addSearchPredicate(criteriaWrapper);
		criteriaWrapper.clearOrders();
		return getEntityManager().createQuery(criteriaWrapper.applyCriteria()).getSingleResult().intValue();
	}

	@Override
	public List<T> load(int first, int pageSize, Map<String, SortMeta> sortBy, Map<String, FilterMeta> filterBy) {
		CriteriaQuery<T> hqlCriteria = getSession().getCriteriaBuilder().createQuery("from " + getEntityClass().getSimpleName() + applyCustomRestrictions(),
				getEntityClass());
		hqlCriteria.distinct(true);
		CriteriaWrapper<T, T> criteriaWrapper = new CriteriaWrapper<T, T>(getEntityManager(), hqlCriteria, getEntityClass());
		applyFilters(criteriaWrapper.b(), hqlCriteria, criteriaWrapper.getRoot(), filterBy);
		applyCustomFilters(criteriaWrapper);
		addSearchPredicate(criteriaWrapper);
		applySort(criteriaWrapper.b(), hqlCriteria, criteriaWrapper.getRoot(), sortBy);
		applyDefaultOrder(criteriaWrapper);
		TypedQuery<T> query = getEntityManager().createQuery(criteriaWrapper.applyCriteria());
		query.setFirstResult(first);
		if (pageSize > 0) {
			query.setMaxResults(pageSize);
		}
		SqmQueryImpl<?> unwrap = query.unwrap(SqmQueryImpl.class);
		String queryString = unwrap.getSqmStatement().toHqlString();
		log.info(queryString);
		List<T> resultList = query.getResultList();
		initializeResults(resultList, 0);
		return resultList;
	}

	protected void applyFilters(CriteriaBuilder cb, CriteriaQuery<?> cq, Root<?> root, Map<String, FilterMeta> filterBy) {

		List<Predicate> predicates = new ArrayList<>();

		applyFiltersFromFilterMeta(getEntityClass(), filterBy.values(), cb, cq, root, predicates);

		if (!predicates.isEmpty()) {
			if (cq.getRestriction() != null) { // the list's own conditions, from the HQL: where() replaces them
				predicates.add(0, cq.getRestriction());
			}
			cq.where(cb.and(predicates.toArray(new Predicate[0])));
		}
	}

	protected void applyFiltersFromFilterMeta(Class<T> entityClass, Collection<FilterMeta> filterBy, CriteriaBuilder cb, CriteriaQuery<?> cq, Root<?> root,
			List<Predicate> predicates) {
		if (filterBy != null) {
			FacesContext context = FacesContext.getCurrentInstance();
			Locale locale = LocaleUtils.getCurrentLocale(context);
			PropertyDescriptorResolver propResolver = PrimeApplicationContext.getCurrentInstance(context).getPropertyDescriptorResolver();
			for (FilterMeta filter : filterBy) {
				if (filter.getField() == null || filter.getFilterValue() == null || filter.isGlobalFilter()) {
					continue;
				}

				PropertyDescriptor pd = propResolver.get(entityClass, filter.getField());
				Object filterValue = filter.getFilterValue();
				Object convertedFilterValue;

				Class<?> filterValueClass = filterValue.getClass();
				if (filterValueClass.isArray() || Collection.class.isAssignableFrom(filterValueClass)) {
					convertedFilterValue = filterValue;
				} else {
					convertedFilterValue = ComponentUtils.convertToType(filterValue, pd.getPropertyType(), java.util.logging.Logger.getGlobal());
				}

				Expression<?> fieldExpression = resolveFieldExpression(cb, cq, root, filter.getField());

				Predicate predicate = createPredicate(filter, pd, root, cb, fieldExpression, convertedFilterValue, locale);
				predicates.add(predicate);
			}
		}
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	protected Predicate createPredicate(FilterMeta filter, PropertyDescriptor pd, Root<?> root, CriteriaBuilder cb, Expression fieldExpression,
			Object filterValue, Locale locale) {

		boolean isCaseSensitive = !(CharSequence.class.isAssignableFrom(pd.getPropertyType()) || pd.getPropertyType() == char.class);
		Expression<String> stringExpression = ((JpaExpression) fieldExpression).cast(String.class);
		Supplier<Expression<String>> fieldExpressionAsString = () -> isCaseSensitive ? stringExpression : cb.upper(stringExpression);
		Supplier<Collection<Object>> filterValueAsCollection = () -> filterValue.getClass().isArray() ? Arrays.asList((Object[]) filterValue)
				: (Collection<Object>) filterValue;

		switch (filter.getMatchMode()) {
			case STARTS_WITH:
				return cb.like(fieldExpressionAsString.get(), getStringFilterValue(filterValue, locale) + "%");
			case NOT_STARTS_WITH:
				return cb.notLike(fieldExpressionAsString.get(), getStringFilterValue(filterValue, locale) + "%");
			case ENDS_WITH:
				return cb.like(fieldExpressionAsString.get(), "%" + getStringFilterValue(filterValue, locale));
			case NOT_ENDS_WITH:
				return cb.notLike(fieldExpressionAsString.get(), "%" + getStringFilterValue(filterValue, locale));
			case CONTAINS:
				return cb.like(fieldExpressionAsString.get(), "%" + getStringFilterValue(filterValue, locale) + "%");
			case NOT_CONTAINS:
				return cb.notLike(fieldExpressionAsString.get(), "%" + getStringFilterValue(filterValue, locale) + "%");
			case EXACT:
				String exactValue = getStringFilterValue(filterValue, locale);
				return cb.equal(fieldExpressionAsString.get(), exactValue);
			case EQUALS:
				return cb.equal(fieldExpression, filterValue);
			case NOT_EXACT:
			case NOT_EQUALS:
				return cb.notEqual(fieldExpression, filterValue);
			case LESS_THAN:
				return cb.lessThan(fieldExpression, (Comparable) filterValue);
			case LESS_THAN_EQUALS:
				return cb.lessThanOrEqualTo(fieldExpression, (Comparable) filterValue);
			case GREATER_THAN:
				return cb.greaterThan(fieldExpression, (Comparable) filterValue);
			case GREATER_THAN_EQUALS:
				return cb.greaterThanOrEqualTo(fieldExpression, (Comparable) filterValue);
			case IN:
				return filterValueAsCollection.get().size() == 1 ? cb.equal(fieldExpression, filterValueAsCollection.get().iterator().next())
						: fieldExpression.in(filterValueAsCollection.get());
			case NOT_IN:
				return filterValueAsCollection.get().size() == 1 ? cb.notEqual(fieldExpression, filterValueAsCollection.get().iterator().next())
						: fieldExpression.in(filterValueAsCollection.get()).not();
			case BETWEEN:
				Iterator<Object> iterBetween = filterValueAsCollection.get().iterator();
				return cb.and(cb.greaterThanOrEqualTo(fieldExpression, (Comparable) iterBetween.next()),
						cb.lessThanOrEqualTo(fieldExpression, (Comparable) iterBetween.next()));
			case NOT_BETWEEN:
				Iterator<Object> iterNotBetween = filterValueAsCollection.get().iterator();
				return cb.and(cb.greaterThanOrEqualTo(fieldExpression, (Comparable) iterNotBetween.next()),
						cb.lessThanOrEqualTo(fieldExpression, (Comparable) iterNotBetween.next())).not();
			case GLOBAL:
				throw new UnsupportedOperationException("MatchMode.GLOBAL currently not supported!");
		}

		return null;
	}

	protected String getStringFilterValue(Object filterValue, Locale locale) {
		String value = Objects.toString(filterValue, Constants.EMPTY_STRING);
		value = value.toUpperCase(locale);
		return value;
	}

	protected void applySort(CriteriaBuilder cb, CriteriaQuery<T> cq, Root<?> root, Map<String, SortMeta> sortBy) {

		List<Order> orders = new ArrayList<>();

		if (sortBy != null) {
			for (SortMeta sort : sortBy.values().stream().sorted().collect(Collectors.toList())) {
				String field = sort.getField();

				if (field == null || sort.getOrder() == SortOrder.UNSORTED) {
					continue;
				}

				// The shared moduleList.xhtml template drives dynamic columns via
				// <p:columns field="#{col.name}" sortBy="#{col.sort}"> - but PrimeFaces never
				// actually populates SortMeta.sortBy for that dynamic-column pattern (confirmed by
				// a real click on a delegated column still arriving here with SortMeta.field, not
				// the sortBy-evaluated value), so DisplayDescriptor.sort (@UIDisplay(sort=...)) has
				// to be looked up explicitly instead of relying on SortMeta to carry it. Without
				// this, sorting a derived/transient column (e.g. ExecutionMessage.getDate(),
				// @UIDisplay(sort="timestamp")) always tries to sort by its own non-persisted
				// property name and blows up in Hibernate. A no-op for every column that isn't
				// explicitly delegated, since translateSortField falls back to the field unchanged.
				field = translateSortField(field);

				Expression<?> fieldExpression = resolveFieldExpression(cb, cq, root, field);
				orders.add(sort.getOrder() == SortOrder.ASCENDING ? cb.asc(fieldExpression) : cb.desc(fieldExpression));
			}
		}

		if (!orders.isEmpty()) {
			cq.orderBy(orders);
		}
	}

	/**
	 * Identity by default. {@link ModuleList} overrides this to translate a
	 * clicked column's raw property name to its {@code @UIDisplay(sort=...)}
	 * delegate (via {@code DisplayDescriptor.getSort()}) where one is set -
	 * see {@link #applySort} for why that translation can't be left to
	 * {@code SortMeta} itself.
	 */
	protected String translateSortField(String field) {
		return field;
	}

	protected Expression<?> resolveFieldExpression(CriteriaBuilder cb, CriteriaQuery<?> cq, Root<?> root, String fieldName) {
		Join<?, ?> join = null;

		// join if required; e.g. company.name -> join to company and get "name" field
		// from the joined table. Outer: sorting by it must not drop the rows without one
		while (fieldName.contains(".")) {
			String currentName = fieldName.substring(0, fieldName.indexOf("."));
			fieldName = fieldName.substring(currentName.length() + 1);

			if (join == null) {
				join = root.join(currentName, JoinType.LEFT);
			} else {
				join = join.join(currentName, JoinType.LEFT);
			}
		}

		return join == null ? root.get(fieldName) : join.get(fieldName);
	}

	/** The row of a selection, whose keys come from the browser: only what the list would show this user, else null. */
	@Override
	public T getRowData(String rowKey) {
		Long id = Long.valueOf(rowKey);
		T result = getEntityManager().find(getEntityClass(), id);
		return result != null && (isKnownRow(id) || isAccessibleRow(id)) ? result : null;
	}

	/** Whether the list already holds that row, so that its access needn't be read again. */
	protected boolean isKnownRow(Long id) {
		return false;
	}

	/** Whether the list's access conditions ({@link #applyCustomFilters}) let that row through; its filters and search don't matter. */
	protected boolean isAccessibleRow(Long id) {
		CriteriaQuery<Long> query = getSession().getCriteriaBuilder()
				.createQuery("select count(distinct id) from " + getEntityClass().getSimpleName(), Long.class);
		CriteriaWrapper<T, Long> wrapper = new CriteriaWrapper<T, Long>(getEntityManager(), query, getEntityClass());
		applyCustomFilters(wrapper);
		wrapper.addPredicate(wrapper.b().equal(wrapper.getRoot().get("id"), id));
		wrapper.clearOrders();
		return getEntityManager().createQuery(wrapper.applyCriteria()).getSingleResult() > 0;
	}

	@Override
	public String getRowKey(T obj) {
		Object rowKey = getEntityManager().getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(obj);
		return rowKey == null ? null : String.valueOf(rowKey);
	}

	protected <S extends BaseEntity> S checkMerge(S entity) {
		return HibernateUtil.checkMerge(getEntityManager(), entity);
	}

	protected <S extends BaseEntity> S checkMerge(S entity, List<S> list) {
		return HibernateUtil.checkMerge(getEntityManager(), entity, list);
	}

}

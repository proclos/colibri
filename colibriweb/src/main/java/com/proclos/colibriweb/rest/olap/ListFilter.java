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
package com.proclos.colibriweb.rest.olap;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

/**
 * The equality filters of an OLAP list ({@code projectId}, {@code project}, {@code name}, …): each one given adds a
 * condition, a missing or blank one adds none. Names compare exactly, as the connection list always did.
 */
final class ListFilter {

    private final String alias;
    private final StringBuilder where = new StringBuilder(" where 1=1");
    private final Map<String, Object> params = new LinkedHashMap<>();

    ListFilter(String alias) {
        this.alias = alias;
    }

    /** {@code alias.path = value} when value is given (a blank string counts as not given). */
    ListFilter eq(String path, Object value) {
        if (value == null || value instanceof String s && s.isBlank()) {
            return this;
        }
        String param = "p" + params.size();
        where.append(" and ").append(alias).append('.').append(path).append(" = :").append(param);
        params.put(param, value instanceof String s ? s.trim() : value);
        return this;
    }

    /** A condition with its own parameters already named in it ({@code :name}). */
    ListFilter where(String condition, Map<String, Object> parameters) {
        where.append(" and ").append(condition);
        params.putAll(parameters);
        return this;
    }

    /** The matching entities ordered by their lower-case name. */
    <T> List<T> list(EntityManager em, Class<T> type) {
        TypedQuery<T> query = em.createQuery("from " + type.getSimpleName() + " " + alias + where + " order by lower(" + alias + ".name)", type);
        params.forEach(query::setParameter);
        return query.getResultList();
    }
}

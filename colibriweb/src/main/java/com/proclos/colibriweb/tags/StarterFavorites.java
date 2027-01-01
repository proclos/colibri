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

package com.proclos.colibriweb.tags;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.olap.UserFavorit;
import com.proclos.colibriweb.entity.olap.UserSetting;
import com.proclos.colibriweb.entity.user.ColibriUser;

import jakarta.persistence.EntityManager;

/**
 * The favourites a new user starts with: every active project, dashboard, View and ETL component tagged {@value #TAG}
 * (without regard to case). They are given once, at the user's first web login, so the home pages aren't empty; the
 * user setting {@value #GIVEN} records that (also for a user who got none), so a later tag gives nobody new
 * favourites. Not when colibri creates the user: a new installation creates {@code admin} at its start, before the
 * samples are loaded. The user removes them as any other favourite. Which ones the user may open is checked when the
 * home page lists them, as for every favourite. The sample projects tag theirs.
 */
public final class StarterFavorites {

	/** The tag that marks a starter favourite. */
	public static final String TAG = "start";

	/** The favourites' class names by component type, as the lists store them (ModuleList: the entity's simple name). */
	static final Map<Integer, String> COMPONENT_CLASSES = Map.of(ComponentTypes.CONNECTION, "Connection", ComponentTypes.EXTRACT, "Extract",
			ComponentTypes.TRANSFORM, "Transform", ComponentTypes.LOAD, "Load", ComponentTypes.JOB, "Job", ComponentTypes.VIEW, "View");

	private StarterFavorites() {
	}

	/** Whether an object's stored tags hold {@value #TAG}. */
	static boolean isStarter(String tags) {
		return Tags.contains(Tags.parse(tags), TAG);
	}

	/** The user setting that records that the starter favourites were given (its value: how many). */
	public static final String GIVEN = "Starter-Favourites";

	/** At a web login: the starter favourites unless the user got them before (the caller's transaction); the number given. */
	public static int giveOnce(EntityManager entityManager, ColibriUser user) {
		if (user.getId() == null || !entityManager.createQuery("select s.id from UserSetting s where s.user = :user and s.setId = :id", Long.class)
				.setParameter("user", user).setParameter("id", GIVEN).setMaxResults(1).getResultList().isEmpty()) {
			return 0;
		}
		int given = give(entityManager, user);
		entityManager.persist(new UserSetting(user, GIVEN, String.valueOf(given)));
		return given;
	}

	/** Gives the user the starter favourites (the caller's transaction); the number given. */
	public static int give(EntityManager entityManager, ColibriUser user) {
		List<UserFavorit> favourites = new ArrayList<>();
		for (Object[] row : rows(entityManager, "select id, tags from project where active and tags is not null")) {
			add(favourites, user, row, "Project");
		}
		for (Object[] row : rows(entityManager, "select id, label from dashboard where active and label is not null")) {
			add(favourites, user, row, "Dashboard");
		}
		for (Object[] row : rows(entityManager, "select id, label, dtype from component where active and label is not null")) {
			String clazz = COMPONENT_CLASSES.get(((Number) row[2]).intValue());
			if (clazz != null) {
				add(favourites, user, row, clazz);
			}
		}
		favourites.forEach(entityManager::persist);
		return favourites.size();
	}

	@SuppressWarnings("unchecked")
	private static List<Object[]> rows(EntityManager entityManager, String sql) {
		return entityManager.createNativeQuery(sql).getResultList();
	}

	private static void add(List<UserFavorit> favourites, ColibriUser user, Object[] row, String clazz) {
		if (isStarter((String) row[1])) {
			UserFavorit favourite = new UserFavorit(user, ((Number) row[0]).longValue());
			favourite.setClazz(clazz);
			favourites.add(favourite);
		}
	}
}

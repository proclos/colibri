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

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.system.Security;

import io.quarkus.arc.Arc;
import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

/**
 * The global tag list and what is stored on the tagged objects. Changing the list needs the manage permission of
 * the current scope. The objects' tags are plain text in these columns: {@code component.label} (ETL components
 * and Views), {@code dashboard.label}, {@code dynamicelement.label}, {@code managedattribute.label},
 * {@code project.tags}.
 */
@ApplicationScoped
@Unremovable
public class TagService {

	/** table, tag column, and what the objects of the table are called in the usage counts */
	private static final String[][] TAGGED = { { "component", "label" }, { "dashboard", "label" }, { "dynamicelement", "label" },
			{ "managedattribute", "label" }, { "project", "tags" } };

	@Inject
	EntityManager entityManager;

	public static TagService instance() {
		return Arc.container().instance(TagService.class).get();
	}

	/** The names the tag inputs offer, in alphabetical order. */
	public List<String> offered() {
		return entityManager.createQuery("select t.name from Tag t where t.active = true order by lower(t.name)", String.class).getResultList();
	}

	public List<Tag> list() {
		return entityManager.createQuery("from Tag t where t.active = true order by lower(t.name)", Tag.class).getResultList();
	}

	/**
	 * Adds a word to the tag list and returns it as the list holds it; a word that is in the list already (without
	 * regard to case) is returned in the list's spelling.
	 *
	 * @throws IllegalArgumentException if the word cannot be a tag
	 */
	@Transactional
	public String create(String name) {
		Security.instance().checkRestriction(Security.MANAGE);
		String tag = name == null ? null : name.trim();
		String invalid = Tags.invalid(tag);
		if (invalid != null) {
			throw new IllegalArgumentException(invalid);
		}
		List<Tag> existing = entityManager.createQuery("from Tag t where lower(t.name) = :name", Tag.class).setParameter("name", tag.toLowerCase())
				.getResultList();
		if (!existing.isEmpty()) {
			existing.get(0).setActive(true);
			return existing.get(0).getName();
		}
		entityManager.persist(new Tag(tag));
		return tag;
	}

	/** Takes a word off the tag list. The objects keep it. */
	@Transactional
	public void delete(String name) {
		Security.instance().checkRestriction(Security.MANAGE);
		entityManager.createQuery("delete from Tag t where lower(t.name) = :name").setParameter("name", name.toLowerCase()).executeUpdate();
	}

	/** Every word that is on an object, with the number of objects that carry it, without regard to case (the first spelling found counts). */
	public Map<String, Integer> usage() {
		Map<String, Integer> result = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (String[] t : TAGGED) {
			@SuppressWarnings("unchecked")
			List<String> texts = entityManager.createNativeQuery("select " + t[1] + " from " + t[0] + " where " + t[1] + " is not null and " + t[1] + " <> ''")
					.getResultList();
			for (String text : texts) {
				for (String tag : Tags.parse(text)) {
					result.merge(tag, 1, Integer::sum);
				}
			}
		}
		return result;
	}

	/** The kinds of ETL component and View a tag cloud can count, with their component type. */
	private static final Map<String, Integer> COMPONENT_KINDS = Map.of("connection", ComponentTypes.CONNECTION, "extract", ComponentTypes.EXTRACT, "transform",
			ComponentTypes.TRANSFORM, "load", ComponentTypes.LOAD, "job", ComponentTypes.JOB, "view", ComponentTypes.VIEW);

	/**
	 * The words on the active objects of one kind, with the number of objects each. Kinds: "project", "dashboard", and
	 * the component kinds "connection", "extract", "transform", "load", "job", "view". With a project id only that
	 * project's objects count (not for "project"), as a tag cloud follows the active project.
	 */
	public Map<String, Integer> usageOf(String kind, Long projectId) {
		String sql;
		if ("project".equals(kind)) {
			sql = "select tags from project where active and tags is not null and tags <> ''";
		} else {
			sql = ("dashboard".equals(kind) ? "select label from dashboard where active and label is not null and label <> ''"
					: "select label from component where active and dtype = " + COMPONENT_KINDS.get(kind) + " and label is not null and label <> ''")
					+ (projectId != null ? " and project_id = " + projectId.longValue() : "");
		}
		Map<String, Integer> result = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		@SuppressWarnings("unchecked")
		List<String> texts = entityManager.createNativeQuery(sql).getResultList();
		for (String text : texts) {
			for (String tag : Tags.parse(text)) {
				result.merge(tag, 1, Integer::sum);
			}
		}
		return result;
	}

	/** Removes a word from every object that carries it. */
	@Transactional
	public int removeEverywhere(String name) {
		Security.instance().checkRestriction(Security.MANAGE);
		int changed = 0;
		for (String[] t : TAGGED) {
			@SuppressWarnings("unchecked")
			List<Object[]> rows = entityManager.createNativeQuery("select id, " + t[1] + " from " + t[0] + " where lower(" + t[1] + ") like :word")
					.setParameter("word", "%" + name.toLowerCase() + "%").getResultList();
			for (Object[] row : rows) {
				String before = (String) row[1];
				String after = Tags.without(before, name);
				if (!Tags.parse(before).equals(Tags.parse(after))) {
					entityManager.createNativeQuery("update " + t[0] + " set " + t[1] + " = :tags where id = :id").setParameter("tags", after)
							.setParameter("id", ((Number) row[0]).longValue()).executeUpdate();
					changed++;
				}
			}
		}
		entityManager.clear(); // loaded objects may hold the old text
		return changed;
	}
}

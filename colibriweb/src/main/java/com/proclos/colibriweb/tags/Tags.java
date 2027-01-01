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

import jakarta.persistence.EntityManager;

/** The text form of an object's tags: the words separated by ", ", in the order they were assigned. */
public final class Tags {

	public static final int MAX_LENGTH = 40;

	private Tags() {
	}

	/** The words of a stored text; blank ones and repetitions (without regard to case) are left out. */
	public static List<String> parse(String text) {
		List<String> result = new ArrayList<>();
		if (text != null) {
			for (String word : text.split(",")) {
				String tag = word.trim();
				if (!tag.isEmpty() && !contains(result, tag)) {
					result.add(tag);
				}
			}
		}
		return result;
	}

	/**
	 * Tags that arrive from outside the tag selection (ETL API, project import): a word already on the list is written as
	 * listed (without regard to case), a new one is checked and put on the list, as {@link TagService#create} does for the UI.
	 * No permission check here: the callers check their own (the API's etladmin, the import's restore rights).
	 *
	 * @return the text to store, null for no tags
	 * @throws IllegalArgumentException if a word cannot be a tag
	 */
	public static String register(EntityManager entityManager, String text) {
		List<String> tags = new ArrayList<>();
		for (String tag : parse(text)) {
			List<Tag> existing = entityManager.createQuery("from Tag t where lower(t.name) = :name", Tag.class).setParameter("name", tag.toLowerCase())
					.getResultList();
			if (!existing.isEmpty()) {
				existing.get(0).setActive(true);
				tags.add(existing.get(0).getName());
			} else {
				String invalid = invalid(tag);
				if (invalid != null) {
					throw new IllegalArgumentException("Tag '" + tag + "': " + invalid);
				}
				entityManager.persist(new Tag(tag));
				tags.add(tag);
			}
		}
		return format(tags);
	}

	/** The text to store, null for no tags. */
	public static String format(List<String> tags) {
		return tags == null || tags.isEmpty() ? null : String.join(", ", tags);
	}

	public static boolean contains(List<String> tags, String tag) {
		return tags.stream().anyMatch(t -> t.equalsIgnoreCase(tag));
	}

	/** A text without the given word, null if nothing is left. */
	public static String without(String text, String tag) {
		List<String> tags = parse(text);
		tags.removeIf(t -> t.equalsIgnoreCase(tag));
		return format(tags);
	}

	/** Why a word cannot be a tag, null if it can. */
	public static String invalid(String name) {
		if (name == null || name.isBlank()) {
			return "A tag needs a name";
		}
		if (name.length() > MAX_LENGTH) {
			return "A tag has at most " + MAX_LENGTH + " characters";
		}
		if (name.contains(",") || name.contains("\n") || name.contains("\r")) {
			return "A tag cannot contain a comma or a line break";
		}
		return null;
	}
}

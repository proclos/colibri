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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.persistence.EntityManager;

/**
 * Drops the check constraints Hibernate's schema update puts on enum columns when it creates a table or column: they list
 * the enum's values of that day (a string enum, the discriminator values of an entity hierarchy, or 0…n of an ordinal
 * enum), and the schema update never changes them, so every new value fails with "violates check constraint" on a
 * database whose schema was created by it (a demo installation, 2026-12-03: {@code dynamicelement_type_check} without
 * {@code RANKING}; earlier M40 for {@code planwrite.kind}). Java's enums are the check. Runs at every start after the
 * migrations, since a new table or column brings new ones; only constraints of exactly these forms are touched.
 */
public final class EnumCheckConstraints {

	private static final Logger log = LogManager.getLogger(EnumCheckConstraints.class);

	/** {@code col = ANY (ARRAY[…])}: a string enum (cast to text) or discriminator values. */
	static final Pattern VALUE_LIST = Pattern.compile("^CHECK \\(+[a-z_0-9]+\\)?(::text)? = ANY \\(+ARRAY\\[[^\\]]*\\]\\)*(::text\\[\\])?\\)+$");
	/** {@code col >= 0 AND col <= n}: an ordinal enum. */
	static final Pattern ORDINAL_RANGE = Pattern.compile("^CHECK \\(\\(\\(([a-z_0-9]+) >= 0\\) AND \\(\\1 <= \\d+\\)\\)\\)$");

	private EnumCheckConstraints() {
	}

	/** Whether a constraint definition ({@code pg_get_constraintdef}) is one of Hibernate's enum checks. */
	static boolean isEnumCheck(String definition) {
		return definition != null && (VALUE_LIST.matcher(definition).matches() || ORDINAL_RANGE.matcher(definition).matches());
	}

	/** Drops them in the current schema (PostgreSQL), in a transaction of its own; the constraints dropped, as table.name. */
	public static List<String> drop(EntityManager manager) {
		List<String> dropped = new ArrayList<>();
		try {
			manager.getTransaction().begin();
			@SuppressWarnings("unchecked")
			List<Object[]> rows = manager.createNativeQuery("select c.conrelid::regclass::text, c.conname, pg_get_constraintdef(c.oid) from pg_constraint c "
					+ "join pg_namespace n on n.oid = c.connamespace where c.contype = 'c' and n.nspname = current_schema()").getResultList();
			for (Object[] row : rows) {
				String table = (String) row[0];
				String name = (String) row[1];
				if (isEnumCheck((String) row[2])) {
					manager.createNativeQuery("alter table " + table + " drop constraint if exists \"" + name.replace("\"", "") + "\"").executeUpdate();
					dropped.add(table + "." + name);
				}
			}
			manager.getTransaction().commit();
			if (!dropped.isEmpty()) {
				log.info("Dropped " + dropped.size() + " enum check constraint(s) of the schema update: " + String.join(", ", dropped));
			}
		} catch (Exception e) {
			log.warn("Enum check constraints not dropped: " + e.getMessage(), e);
			dropped.clear();
		} finally {
			if (manager.getTransaction().isActive()) {
				manager.getTransaction().rollback();
			}
		}
		return dropped;
	}
}

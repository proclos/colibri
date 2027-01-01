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

package com.proclos.colibriweb.undo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * An object as its database rows: what undo keeps and puts back. Rows rather than the backup XML: they miss no field (a new
 * column is covered without a change here), keep every id, so references and favourites survive a delete and its undo, and
 * hold secrets encrypted, as the table does.
 */
final class Rows {

	/** A View's XML can be larger than the 20 million characters Jackson reads by default; about what PostgreSQL's jsonb holds. */
	private static final int LONGEST_TEXT = 250_000_000;

	private static final ObjectMapper JSON = JsonMapper
			.builder(JsonFactory.builder().streamReadConstraints(StreamReadConstraints.builder().maxStringLength(LONGEST_TEXT).build()).build())
			.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
			.nodeFactory(JsonNodeFactory.withExactBigDecimals(true)).build();

	/** What a save changes without changing the object. */
	private static final Set<String> BOOKKEEPING = Set.of("version", "creationdate", "modificationdate", "creator_id", "modificator_id");
	/** Rows without an identity a user would know: a dashboard save writes its widgets anew. */
	private static final Set<String> ANONYMOUS = Set.of("elementaccess", "chartviewsetting");

	/** Per table its rows, in the order of the type's tables. */
	private final Map<String, List<ObjectNode>> tables;

	private Rows(Map<String, List<ObjectNode>> tables) {
		this.tables = tables;
	}

	/** The object's rows, or null when it is not stored. Sees what was written in this transaction, not what Hibernate still holds back. */
	static Rows read(Connection c, ObjectType.Ref ref) throws SQLException {
		Map<String, List<ObjectNode>> tables = new LinkedHashMap<>();
		for (ObjectType.Table t : ref.type().tables) {
			List<ObjectNode> rows = new ArrayList<>();
			try (PreparedStatement s = c.prepareStatement("select to_jsonb(t)::text from " + t.name() + " t where " + t.where()
					+ (t.join() ? " order by 1" : " order by id"))) {
				s.setLong(1, ref.id());
				try (ResultSet r = s.executeQuery()) {
					while (r.next()) {
						rows.add((ObjectNode) JSON.readTree(r.getString(1)));
					}
				}
			} catch (JsonProcessingException e) {
				throw new SQLException(e);
			}
			if (tables.isEmpty() && rows.isEmpty()) {
				return null; // the object's own row comes first
			}
			tables.put(t.name(), rows);
		}
		return new Rows(tables);
	}

	static Rows parse(String json) {
		if (json == null) {
			return null;
		}
		try {
			Map<String, List<ObjectNode>> tables = new LinkedHashMap<>();
			for (Map.Entry<String, JsonNode> t : JSON.readTree(json).properties()) {
				List<ObjectNode> rows = new ArrayList<>();
				t.getValue().forEach(r -> rows.add((ObjectNode) r));
				tables.put(t.getKey(), rows);
			}
			return new Rows(tables);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("A recorded state is not readable", e);
		}
	}

	String toJson() {
		try {
			return JSON.writeValueAsString(tables);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	List<ObjectNode> of(String table) {
		return tables.getOrDefault(table, List.of());
	}

	/** The object's own row. */
	ObjectNode own() {
		return tables.values().iterator().next().get(0);
	}

	/** A text field of the object's own row, null for none. */
	String text(String column) {
		JsonNode v = own().get(column);
		return v == null || v.isNull() ? null : v.asText();
	}

	Long number(String column) {
		JsonNode v = own().get(column);
		return v == null || v.isNull() ? null : v.asLong();
	}

	/**
	 * A fingerprint of the content: equal for equal objects, whoever saved them and how often; "" for no object. Empty fields
	 * don't count, so a column added by an update leaves it as it was.
	 */
	static String hash(Rows rows) {
		if (rows == null) {
			return "";
		}
		StringBuilder text = new StringBuilder();
		rows.tables.forEach((table, list) -> {
			text.append(table).append('\n');
			list.stream().map(r -> content(table, r).toString()).sorted().forEach(r -> text.append(r).append('\n'));
		});
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The row without bookkeeping, empty fields and the ids nobody knows it by. */
	static ObjectNode content(String table, ObjectNode row) {
		ObjectNode content = row.deepCopy();
		content.remove(BOOKKEEPING);
		if (ANONYMOUS.contains(table)) {
			content.remove("id");
		}
		if (table.equals("project_variable")) {
			content.remove("position"); // the order of the variables is the project's
		}
		Iterator<JsonNode> values = content.elements();
		while (values.hasNext()) {
			if (values.next().isNull()) {
				values.remove();
			}
		}
		return content;
	}

	// --- writing -------------------------------------------------------------------

	/** One object to bring into another state: from null: it is gone; to null: it is to go. */
	record Change(ObjectType.Ref ref, Rows from, Rows to) {
	}

	/**
	 * Writes the changes: rows not in the target state are deleted, the others written, over all objects in an order the foreign
	 * keys allow. The object's own row always gets a new version, so an editor that has it open sees the change.
	 *
	 * @param user the id of the user, noted as the one who changed the objects
	 * @return notes for the user: what could not come back
	 */
	static List<String> write(Connection c, List<Change> changes, Long user) throws SQLException {
		List<String> notes = new ArrayList<>();
		for (int i = ObjectType.WRITE_ORDER.size() - 1; i >= 0; i--) {
			String table = ObjectType.WRITE_ORDER.get(i);
			for (Change change : changes) {
				delete(c, change, table);
			}
		}
		Set<Long> users = existing(c, "colibriuser", changes, "creator_id");
		for (String table : ObjectType.WRITE_ORDER) {
			for (Change change : changes) {
				if (change.to() == null || change.to().of(table).isEmpty()) {
					continue;
				}
				if (isJoin(table)) {
					writeJoin(c, change, table, notes);
				} else {
					writeRows(c, change, table, users, user);
				}
			}
		}
		return notes;
	}

	private static boolean isJoin(String table) {
		return new ObjectType.Table(table, "").join();
	}

	private static Map<Long, ObjectNode> byId(Rows rows, String table) {
		Map<Long, ObjectNode> found = new LinkedHashMap<>();
		if (rows != null) {
			rows.of(table).forEach(r -> found.put(r.path("id").asLong(), r));
		}
		return found;
	}

	private static void delete(Connection c, Change change, String table) throws SQLException {
		if (change.from() == null) {
			return;
		}
		if (table.equals("project_variable")) {
			if (change.to() == null) {
				for (ObjectNode r : change.from().of(table)) {
					removeFromProject(c, r);
				}
			}
			return;
		}
		if (isJoin(table)) {
			Set<ObjectNode> keep = new HashSet<>(change.to() == null ? List.of() : change.to().of(table));
			for (ObjectNode r : change.from().of(table)) {
				if (!keep.contains(r)) {
					String owner = owner(table);
					try (PreparedStatement s = c.prepareStatement("delete from " + table + " where " + owner + " = ? and viewergroups_id = ?")) {
						s.setLong(1, r.path(owner).asLong());
						s.setLong(2, r.path("viewergroups_id").asLong());
						s.executeUpdate();
					}
				}
			}
			return;
		}
		Set<Long> gone = new HashSet<>(byId(change.from(), table).keySet());
		gone.removeAll(byId(change.to(), table).keySet());
		if (!gone.isEmpty()) {
			try (PreparedStatement s = c.prepareStatement("delete from " + table + " where id = any(?)")) {
				s.setArray(1, ids(c, gone));
				s.executeUpdate();
			}
		}
	}

	private static String owner(String joinTable) {
		return joinTable.substring(0, joinTable.indexOf('_')) + "_id";
	}

	/** The variable's place in its project; the ones after it move up (positions are unique, hence in two steps). */
	private static void removeFromProject(Connection c, ObjectNode r) throws SQLException {
		long project = r.path("project_id").asLong();
		long position;
		try (PreparedStatement s = c.prepareStatement("delete from project_variable where variables_id = ? returning position")) {
			s.setLong(1, r.path("variables_id").asLong());
			try (ResultSet found = s.executeQuery()) {
				if (!found.next()) {
					return;
				}
				position = found.getLong(1);
			}
		}
		for (String sql : List.of("update project_variable set position = position + 1000000 where project_id = ? and position > ?",
				"update project_variable set position = position - 1000001 where project_id = ? and position > ? + 1000000")) {
			try (PreparedStatement s = c.prepareStatement(sql)) {
				s.setLong(1, project);
				s.setLong(2, position);
				s.executeUpdate();
			}
		}
	}

	private static void writeJoin(Connection c, Change change, String table, List<String> notes) throws SQLException {
		for (ObjectNode r : change.to().of(table)) {
			if (table.equals("project_variable")) {
				if (change.from() == null) { // at the end: its former place may be taken
					try (PreparedStatement s = c.prepareStatement("insert into project_variable (project_id, variables_id, position) "
							+ "select ?, ?, coalesce(max(position), -1) + 1 from project_variable where project_id = ?")) {
						s.setLong(1, r.path("project_id").asLong());
						s.setLong(2, r.path("variables_id").asLong());
						s.setLong(3, r.path("project_id").asLong());
						s.executeUpdate();
					}
				}
				continue;
			}
			if (change.from() != null && change.from().of(table).contains(r)) {
				continue;
			}
			String owner = owner(table);
			try (PreparedStatement s = c.prepareStatement("insert into " + table + " (" + owner + ", viewergroups_id) select ?, id from colibrigroup where id = ?")) {
				s.setLong(1, r.path(owner).asLong());
				s.setLong(2, r.path("viewergroups_id").asLong());
				if (s.executeUpdate() == 0) {
					notes.add("A group that could see it no longer exists and was left out.");
				}
			}
		}
	}

	private static void writeRows(Connection c, Change change, String table, Set<Long> users, Long user) throws SQLException {
		Map<Long, ObjectNode> before = byId(change.from(), table);
		boolean own = table.equals(change.ref().type().root);
		for (Map.Entry<Long, ObjectNode> e : byId(change.to(), table).entrySet()) {
			ObjectNode old = before.get(e.getKey());
			boolean root = own && e.getKey() == change.ref().id();
			if (old != null && !root && content(table, old).equals(content(table, e.getValue()))) {
				continue;
			}
			ObjectNode row = e.getValue().deepCopy();
			row.put("version", Math.max(row.path("version").asInt(), old == null ? 0 : old.path("version").asInt()) + 1);
			if (!users.contains(row.path("creator_id").asLong())) {
				row.putNull("creator_id");
			}
			row.put("modificator_id", user);
			row.put("modificationdate", java.time.Instant.now().toString());
			List<String> columns = new ArrayList<>();
			for (String column : columns(c, table)) {
				if (row.has(column)) { // not one added since
					columns.add('"' + column + '"');
				}
			}
			String list = String.join(", ", columns);
			String update = String.join(", ", columns.stream().filter(n -> !n.equals("\"id\"")).map(n -> n + " = excluded." + n).toList());
			try (PreparedStatement s = c.prepareStatement("insert into " + table + " (" + list + ") select " + list + " from jsonb_populate_record(null::" + table
					+ ", ?::jsonb) on conflict (id) do update set " + update)) {
				s.setString(1, row.toString());
				s.executeUpdate();
			}
		}
	}

	private static List<String> columns(Connection c, String table) throws SQLException {
		List<String> names = new ArrayList<>();
		try (PreparedStatement s = c.prepareStatement(
				"select attname from pg_attribute where attrelid = ?::regclass and attnum > 0 and not attisdropped order by attnum")) {
			s.setString(1, table);
			try (ResultSet r = s.executeQuery()) {
				while (r.next()) {
					names.add(r.getString(1));
				}
			}
		}
		return names;
	}

	/** Which of the ids the rows name in the column still exist in the table. */
	private static Set<Long> existing(Connection c, String table, List<Change> changes, String column) throws SQLException {
		Set<Long> named = new HashSet<>();
		for (Change change : changes) {
			if (change.to() != null) {
				change.to().tables.values().forEach(rows -> rows.forEach(r -> {
					if (r.path(column).isNumber()) {
						named.add(r.path(column).asLong());
					}
				}));
			}
		}
		Set<Long> found = new HashSet<>();
		if (!named.isEmpty()) {
			try (PreparedStatement s = c.prepareStatement("select id from " + table + " where id = any(?)")) {
				s.setArray(1, ids(c, named));
				try (ResultSet r = s.executeQuery()) {
					while (r.next()) {
						found.add(r.getLong(1));
					}
				}
			}
		}
		return found;
	}

	private static Array ids(Connection c, Collection<Long> ids) throws SQLException {
		return c.createArrayOf("bigint", ids.toArray());
	}

	/** The rows of a table by id, or by content where they have none or nobody knows it: for comparing two states. */
	static Map<String, ObjectNode> comparable(Rows rows, String table) {
		Map<String, ObjectNode> found = new LinkedHashMap<>();
		if (rows != null) {
			Map<String, Integer> places = new HashMap<>();
			for (ObjectNode r : rows.of(table)) {
				String key;
				if (isJoin(table)) {
					key = r.toString();
				} else if (ANONYMOUS.contains(table)) { // by its place within its View or element
					String parent = table.equals("chartviewsetting") ? r.path("view_id").asText() : r.path("element_id").asText() + r.path("dimension_id").asText();
					key = parent + "#" + places.merge(parent, 1, Integer::sum);
				} else {
					key = r.path("id").asText();
				}
				found.put(key, content(table, r));
			}
		}
		return found;
	}
}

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


package com.proclos.colibriweb.rest;

import java.time.Instant;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.undo.ObjectChange;
import com.proclos.colibriweb.undo.ObjectChange.Source;
import com.proclos.colibriweb.undo.ObjectType;
import com.proclos.colibriweb.undo.UndoService;

import jakarta.ws.rs.core.Response.Status;

/** The caller's changes, wherever they were made ({@link UndoService}), as the ETL and the OLAP API list them and take them back. */
public final class ApiChanges {

	private static final int DEFAULT_LIMIT = 100;
	private static final int MAX_LIMIT = 1000;

	private ApiChanges() {
	}

	@Schema(name = "RecordedChange")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Recorded(Long id, Instant at, @Schema(description = "Where it was made: WEB, REST or MCP (an AI client)") Source source,
			@Schema(description = "What was changed; of several objects the first and their number") String object,
			@Schema(description = "created, changed or deleted") String action, List<Item> items,
			@Schema(description = "Taken back; redo repeats it") boolean undone,
			@Schema(description = "Whether the next step (undo, or redo of one taken back) is possible as far as the list knows") boolean possible,
			@Schema(description = "What stands in its way") String problem) {
	}

	@Schema(name = "RecordedChangeItem")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Item(ObjectType type, Long id, String name, @Schema(description = "For a component: connections, extracts, ...") String scope, String project,
			String action, @Schema(description = "Runs a delete took with it; they don't come back") Integer runs) {
	}

	@Schema(name = "UndoneChange")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Undone(@Schema(description = "The change taken back or repeated") Long id, String object,
			@Schema(description = "The caller's change of the object that can be undone next") Long next,
			@Schema(description = "What was done, as text (Markdown), as the MCP server answers it") String report) {
	}

	/** The list with its filters: {@code source} and an object by {@code type} and {@code object}. */
	public static List<Recorded> list(UndoService service, ColibriUser user, String scope, String source, String type, Long object, Integer limit) {
		if ((type == null) != (object == null)) {
			throw new ApiException(Status.BAD_REQUEST, "type and object go together: the kind of object and its id");
		}
		ObjectType.Ref ref = type == null ? null : new ObjectType.Ref(value(ObjectType.class, type, "type"), object);
		int most = limit == null ? DEFAULT_LIMIT : limit;
		if (most < 1 || most > MAX_LIMIT) {
			throw new ApiException(Status.BAD_REQUEST, "limit: 1 to " + MAX_LIMIT);
		}
		return service.list(user.getUsername(), scope, source == null ? null : value(Source.class, source, "source"), ref, most).stream()
				.map(ApiChanges::recorded).toList();
	}

	private static <E extends Enum<E>> E value(Class<E> type, String text, String parameter) {
		try {
			return Enum.valueOf(type, text.trim().toUpperCase());
		} catch (IllegalArgumentException e) {
			throw new ApiException(Status.BAD_REQUEST, parameter + ": one of " + List.of(type.getEnumConstants()));
		}
	}

	private static Recorded recorded(UndoService.Entry e) {
		ObjectChange c = e.change();
		return new Recorded(c.getId(), c.getAt(), c.getSource(), e.title(), c.getAction().getWord(),
				c.getItems().stream().map(i -> new Item(i.getObjectType(), i.getObjectId(), i.getName(), i.getKind(), i.getProjectName(), i.getAction().getWord(), i.getRuns()))
						.toList(),
				c.isUndone(), e.problem() == null, e.problem());
	}

	public static Undone undone(UndoService.Done done) {
		return new Undone(done.change().getId(), done.title(), done.next(), done.report());
	}
}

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

package com.proclos.colibriweb.rest.client;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.olap.OlapQueryService;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.olap.ViewReads;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * Saved Views of a connection through the client API: the ones the user may open in KJUB, and a View's result as
 * KJUB computes it ({@link ViewReads}: the View's dynamic elements, attributes, zero suppression, sort, number
 * format and language, the user's restrictions). Not {@code @Transactional}, like the cell reads.
 */
@Path("/api/client/v1/databases/{db}/views")
@Tag(name = "Client API")
@Produces(MediaType.APPLICATION_JSON)
public class ClientViewResource {

	@Inject
	ClientApiSupport support;

	@Inject
	ViewReads viewReads;

	public record ViewItem(long id, String name, String title, String description, String cube, List<String> rows, List<String> columns) {
	}

	public static class ViewQuery {
		/** Filter overrides: dimension -> element name, *[dd.MM.yyyy-dd.MM.yyyy] or *[a|b|c], as in the view extract. */
		public Map<String, String> filters;
		@JsonProperty("max_rows")
		public Integer maxRows;
		/** Rows skipped before the page: while the answer is truncated, read on with offset + the rows received. */
		public Integer offset;
	}

	public record Member(String dimension, String name, String label, int level, boolean leaf) {
	}

	public record Cell(Double value, String formatted) {
	}

	public record Row(List<Member> members, List<Cell> cells) {
	}

	public record ViewResult(String view, String cube, @JsonProperty("row_dimensions") List<String> rowDimensions,
			@JsonProperty("row_headers") List<String> rowHeaders, @JsonProperty("column_dimensions") List<String> columnDimensions,
			List<List<String>> columns, List<Row> rows, boolean truncated) {
	}

	@GET
	@Operation(summary = "The saved Views of the connection the user may open in KJUB")
	public ClientDatabaseResource.Items<ViewItem> views(@PathParam("db") String db) {
		support.requireOlapRead();
		Connection connection = support.connection(db);
		return new ClientDatabaseResource.Items<>(support.lookup().views(connection).stream().map(ClientViewResource::item).toList());
	}

	@POST
	@Path("/{view}/data")
	@Consumes(MediaType.APPLICATION_JSON)
	@Operation(summary = "A saved View's result", description = "As KJUB shows it to the user: rows with their members (name and displayed label), "
			+ "cells with raw and formatted value. filters overrides filter dimensions; max_rows caps the rows (at most 10000), offset skips rows (paging: "
			+ "while truncated, read on with offset + the rows received). Every column names its whole header tuple and every row its outer members.")
	public ViewResult data(@PathParam("db") String db, @PathParam("view") String ref, ViewQuery query) {
		support.requireOlapRead();
		ViewQuery q = query != null ? query : new ViewQuery();
		Connection connection = support.connection(db);
		View view = support.lookup().view(connection, ref, false);
		ViewReads.Answer answer = viewReads.view(new ViewReads.Caller(OlapReadRegistry.Source.CLIENT_API, support.currentUser()), view,
				new ViewReads.Options(q.filters, q.maxRows, q.offset));
		OlapQueryService.Result result = answer.result();
		// filled, as the OLAP API answers: the blanks of merged headers and repeated row members are display only
		List<Row> rows = result.filledRows().stream()
				.map(r -> new Row(r.members().stream().map(m -> new Member(m.dimension(), m.name(), m.label(), m.level(), m.leaf())).toList(),
						r.cells().stream().map(c -> new Cell(c.value(), c.formatted())).toList()))
				.toList();
		return new ViewResult(view.getName(), answer.cube().getName(), result.rowDimensions(), result.rowHeaders(), result.columnDimensions(),
				result.filledColumnHeaders(), rows, result.truncated());
	}

	private static ViewItem item(View v) {
		return new ViewItem(v.getId(), v.getName(), v.getTitle(), v.getDescription(), v.getType(), split(v.getRows()), split(v.getColumns()));
	}

	private static List<String> split(String summary) {
		return summary == null || summary.isBlank() ? List.of() : Arrays.stream(summary.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
	}
}

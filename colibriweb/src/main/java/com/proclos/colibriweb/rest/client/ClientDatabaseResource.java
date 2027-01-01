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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.olap.OlapLookup;
import com.proclos.colibriweb.rest.olap.ViewLayouts;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * The client API's OLAP reads, shaped like fluxolap's {@code /api/v1} so a client's colibri connector differs from its
 * fluxolap connector only in base path and key. A "database" is an OLAP <b>connection</b> the user may read in KJUB,
 * not an engine database: two projects' connections to one engine database can differ in dynamic elements and
 * access. {@code {db}}, {@code {cube}} and {@code {dim}} take an id or a name.
 * <p>
 * Not {@code @Transactional}, like the data reads of /api/olap: building dimensions and dynamic elements runs on
 * other threads too, which must not touch a session bound to the request's transaction.
 */
@Path("/api/client/v1/databases")
@Tag(name = "Client API")
@Produces(MediaType.APPLICATION_JSON)
public class ClientDatabaseResource {

	@Inject
	ClientApiSupport support;

	@Inject
	ClientOlapService olap;

	@Inject
	ApiReads apiReads;

	public record Items<T>(List<T> items) {
	}

	/** {@code name} is "project/connection", unique where connection names repeat across projects. */
	public record DatabaseItem(long id, String name, String type, String project, String connection) {
	}

	public record CubeItem(long id, String name, String type, List<Long> dimensions, Long modified) {
	}

	public record DimensionItem(long id, String name, String type, @JsonProperty("element_count") int elementCount, Long modified) {
	}

	public static class CellQuery {
		public List<List<Object>> paths;
		public List<List<Object>> area;
		@JsonProperty("skip_empty")
		public boolean skipEmpty;
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record CellItem(List<Long> path, Object value) {
	}

	@GET
	@Operation(summary = "The OLAP connections the key's user may read in KJUB")
	public Items<DatabaseItem> databases() {
		support.requireOlapRead();
		return new Items<>(support.lookup().connections().stream()
				.map(c -> new DatabaseItem(c.getId(), OlapLookup.qualifiedName(c), "normal", c.getProject() != null ? c.getProject().getName() : null, c.getName())).toList());
	}

	@GET
	@Path("/{db}/cubes")
	@Operation(summary = "The connection's cubes (normal cubes only), with their dimension ids in coordinate order")
	public Items<CubeItem> cubes(@PathParam("db") String db) {
		support.requireOlapRead();
		IDatabase database = ViewLayouts.requireDatabase(support.connection(db));
		List<CubeItem> items = new ArrayList<>();
		for (ICube cube : OlapLookup.cubes(database)) {
			items.add(new CubeItem(cube.getId(), cube.getName(), "normal", Arrays.stream(cube.getDimensions()).map(IDimension::getId).toList(),
					epoch(cube.getLastModified())));
		}
		return new Items<>(items);
	}

	@GET
	@Path("/{db}/dimensions")
	@Operation(summary = "The connection's dimensions (of normal cubes)")
	public Items<DimensionItem> dimensions(@PathParam("db") String db) {
		support.requireOlapRead();
		IDatabase database = ViewLayouts.requireDatabase(support.connection(db));
		List<DimensionItem> items = new ArrayList<>();
		for (IDimension d : database.getDimensions()) {
			if (IDimension.DimensionType.DIMENSION_NORMAL.equals(d.getType())) {
				items.add(new DimensionItem(d.getId(), d.getName(), "normal", d.getElements().length, epoch(d.getLastModified())));
			}
		}
		return new Items<>(items);
	}

	@GET
	@Path("/{db}/dimensions/{dim}/elements")
	@Operation(summary = "The user's elements of a dimension", description = "The dimension as the user sees it in KJUB: restricted by the user's groups, "
			+ "with the global dynamic elements; each element with its parents and children (fluxolap's element list).")
	public Items<ClientOlapService.ElementItem> elements(@PathParam("db") String db, @PathParam("dim") String dim) {
		support.requireOlapRead();
		Connection connection = support.connection(db);
		IDimension dimension = OlapLookup.dimension(ViewLayouts.requireDatabase(connection), dim);
		return new Items<>(olap.tree(support.currentUser(), connection, dimension.getName()).index().items());
	}

	@POST
	@Path("/{db}/cubes/{cube}/cells/query")
	@Consumes(MediaType.APPLICATION_JSON)
	@Operation(summary = "Read cells", description = "paths (element names or ids per dimension, in cube order) or area (one list per dimension, read as "
			+ "their cartesian product, the last dimension varying fastest); values as the user sees them in KJUB. A refused path is named by index.")
	public Items<CellItem> cells(@PathParam("db") String db, @PathParam("cube") String cubeRef, CellQuery query) {
		support.requireOlapRead();
		if (query == null || (query.paths == null) == (query.area == null)) {
			throw ClientApiException.badRequest("bad_request", "either paths or area is required");
		}
		Connection connection = support.connection(db);
		ICube cube = OlapLookup.cube(ViewLayouts.requireDatabase(connection), cubeRef);
		ColibriUser user = support.currentUser();
		List<List<Object>> paths = query.paths != null ? query.paths : product(query.area, cube);
		List<Object> values;
		try {
			values = apiReads.run(OlapReadRegistry.Source.CLIENT_API, user.getUsername(), connection.getProject() != null ? connection.getProject().getName() : null,
					"cells of " + cube.getName(), cube.getName(), control -> olap.values(user, connection, cube, paths, control));
		} catch (OlapReadCancelledException e) {
			throw ClientApiException.readStopped(ApiReads.message(e));
		}
		IDimension[] dims = cube.getDimensions();
		ClientOlapService.ElementIndex[] indexes = new ClientOlapService.ElementIndex[dims.length];
		for (int d = 0; d < dims.length; d++) {
			indexes[d] = olap.tree(user, connection, dims[d].getName()).index();
		}
		List<CellItem> items = new ArrayList<>(paths.size());
		for (int i = 0; i < paths.size(); i++) {
			if (query.skipEmpty && values.get(i) == null) {
				continue;
			}
			List<Object> p = paths.get(i);
			List<Long> ids = new ArrayList<>(dims.length);
			for (int d = 0; d < dims.length; d++) {
				Object ref = p.get(d);
				ids.add(ref instanceof Number n ? n.longValue() : indexes[d].id(ref.toString()));
			}
			items.add(new CellItem(ids, values.get(i)));
		}
		return new Items<>(items);
	}

	/** The paths of an area, the last dimension varying fastest (fluxolap's order). */
	private static List<List<Object>> product(List<List<Object>> area, ICube cube) {
		int dims = cube.getDimensions().length;
		if (area.size() != dims) {
			throw ClientApiException.badRequest("wrong_area", "cube '" + cube.getName() + "' has " + dims + " dimensions, " + area.size() + " lists given");
		}
		long size = 1;
		for (List<Object> list : area) {
			if (list == null || list.isEmpty()) {
				throw ClientApiException.badRequest("wrong_area", "every dimension of the area needs at least one element");
			}
			size *= list.size();
			if (size > ClientOlapService.MAX_PATHS) {
				throw ClientApiException.badRequest("too_many_cells", "the area has more than " + ClientOlapService.MAX_PATHS + " cells");
			}
		}
		List<List<Object>> paths = new ArrayList<>((int) size);
		int[] at = new int[dims];
		for (long k = 0; k < size; k++) {
			List<Object> p = new ArrayList<>(dims);
			for (int d = 0; d < dims; d++) {
				p.add(area.get(d).get(at[d]));
			}
			paths.add(p);
			for (int d = dims - 1; d >= 0; d--) {
				if (++at[d] < area.get(d).size()) {
					break;
				}
				at[d] = 0;
			}
		}
		return paths;
	}

	private static Long epoch(Instant instant) {
		return instant == null ? null : instant.getEpochSecond();
	}
}

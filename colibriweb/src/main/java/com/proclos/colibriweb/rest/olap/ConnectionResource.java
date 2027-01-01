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

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.GuidePayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.ConnectionPayload;
import com.proclos.colibriweb.rules.NamingRules;

import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.PUT;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.undo.UndoRecorder;

/**
 * OLAP connections: read and create. A created connection mirrors what the JSF OLAP project editor
 * writes (ConnectionEditor.createConnectionXML: just the database name; host/credentials come from
 * the global OLAP connection) and gets one ManagedDimension per database dimension, like
 * ConnectionEditor.checkDimensions(). Update/delete stay in the JSF editor for now. Backup and restore of a connection's
 * database ({@link OlapBackups}, used by {@code SyncJob} through {@code RemoteHandler}).
 */
@Transactional
@Path("/api/olap/connections")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP connections", description = "OLAP connections: list, get, create, backup and restore of their databases")
public class ConnectionResource {

    @Inject
    CubeReads reads;

    @Inject
    OlapRestSupport support;

    @GET
    @Operation(summary = "List OLAP connections", description = "Filters: projectId or project (name), name (exact). Paged: offset, limit (default 100, at most 1000).")
    public Page<ConnectionPayload> listConnections(@QueryParam("projectId") Long projectId, @QueryParam("project") String projectName,
            @QueryParam("name") String name, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        List<Connection> connections = new ListFilter("c").where("c.type in :types", Map.of("types", Connection.olapTypes()))
                .eq("project.id", projectId).eq("project.name", projectName).eq("name", name).list(support.em(), Connection.class);
        return Page.slice(support.readable(connections), offset, limit, c -> OlapDtoMapper.connection(c, false));
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get an OLAP connection with its managed dimensions")
    public ConnectionPayload getConnection(@PathParam("id") Long id) {
        return OlapDtoMapper.connection(requireOlapConnection(id), true);
    }

    /** A cube of a connection's database: its name and its dimensions in the order of a cell's coordinates. */
    public static class CubePayload {
        public String name;
        public List<String> dimensions;
    }

    @GET
    @Path("/{id}/cubes/{cube}/description")
    @Produces("text/markdown")
    @Operation(summary = "Describe a cube", description = "Markdown, generated for people and AI models: the cube's dimensions with types, elements, attributes and designers' notes, the measures with "
            + "formulas, how the saved Views format and filter it, how far its data reach. As the caller sees it. The same as the KJUB MCP server's describe_cube.")
    public String description(@PathParam("id") Long id, @PathParam("cube") String cube) {
        Connection connection = requireOlapConnection(id);
        ViewReads.requireActiveProject(connection.getProject(), "Connection " + id);
        return reads.describe(OlapReadRegistry.Source.REST, "/connections/{id}/cubes/{cube}/description", support.currentUser(), support.scope(), connection, cube);
    }

    @GET
    @Path("/{id}/guides")
    @Operation(summary = "The designers' guides for a connection's data", description = "Of its own project and of other projects on the same OLAP database: what the data mean beyond names. Markdown.")
    public List<GuidePayload> guides(@PathParam("id") Long id) {
        return reads.guides(requireOlapConnection(id)).stream().map(p -> new GuidePayload(p.getName(), p.getGuide().trim())).toList();
    }

    @GET
    @Path("/{id}/cubes")
    @Operation(summary = "The cubes of an OLAP connection's database", description = "Each with its dimensions in the order of a cell's "
            + "coordinates (the names a View's layout uses), normal cubes only (no attribute or system cubes); optionally one cube (name, exact). 404 for a cube the "
            + "database lacks, 502 when the OLAP server can't be reached.")
    public List<CubePayload> cubes(@PathParam("id") Long id, @QueryParam("cube") String cube) {
        Connection connection = requireOlapConnection(id);
        try {
            IDatabase database = connection.getDatabase();
            if (database == null) {
                throw OlapApiException.olapUnavailable("Database " + connection.getDatabaseName() + " of connection " + id + " can't be opened", null);
            }
            List<com.proclos.joc.ICube> selected;
            if (cube != null && !cube.isBlank()) {
                com.proclos.joc.ICube c = database.getCubeByName(cube.trim());
                if (c == null) {
                    throw OlapApiException.notFound("Cube", cube.trim() + " in database " + database.getName());
                }
                selected = List.of(c);
            } else {
                selected = new java.util.ArrayList<>();
                for (com.proclos.joc.ICube c : database.getCubes()) {
                    if (com.proclos.joc.ICube.CubeType.CUBE_NORMAL.equals(c.getType())) {
                        selected.add(c);
                    }
                }
            }
            List<CubePayload> result = new java.util.ArrayList<>();
            for (com.proclos.joc.ICube c : selected) {
                CubePayload p = new CubePayload();
                p.name = c.getName();
                p.dimensions = java.util.Arrays.stream(c.getDimensions()).map(IDimension::getName).toList();
                result.add(p);
            }
            return result;
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed: " + e.getMessage(), e);
        }
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create an OLAP connection", description = "projectId, name, database required; 400 if the database doesn't exist, "
            + "502 if the OLAP server can't be reached.")
    public Response createConnection(ConnectionPayload request) {
        support.requireCreate();
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        Project project = support.requireReadable(Project.class, request.projectId, "Project");
        OlapRestSupport.check(NamingRules.connectionName(support.em(), project.getId(), request.name, null), "Connection");
        String name = request.name.trim();
        if (request.database == null || request.database.isBlank()) {
            throw OlapApiException.badRequest("database is required");
        }

        Connection connection = new Connection();
        connection.setProject(project);
        connection.setType(Connection.OLAPCONNECTIONTYPE);
        connection.setName(name);
        connection.setDescription(request.description);
        try {
            connection.setComponentXML(XMLUtil.jdomToString(connectionXml(name, request.database.trim())));
        } catch (IOException e) {
            throw new OlapApiException(Response.Status.INTERNAL_SERVER_ERROR, "Could not serialize connection XML: " + e.getMessage(), e);
        }

        support.registerProject(project); // the OLAP context resolves through the project's ConfigManager entry
        IDatabase database;
        try {
            database = connection.getDatabase();
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP server not reachable: " + e.getMessage(), e);
        }
        if (database == null) {
            throw OlapApiException.badRequest("OLAP database '" + request.database + "' not found");
        }

        support.stamp(connection);
        support.em().persist(connection);
        UndoRecorder.off(); // with its dimensions: no undo, the connection is deleted instead
        project.getConnections().add(connection);
        try {
            for (IDimension d : database.getDimensions(false)) {
                ManagedDimension md = connection.getDimensionByName(d.getName(), true);
                support.stamp(md);
                support.em().persist(md);
                connection.getDimensions().add(md);
            }
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Could not read dimensions of database '" + request.database + "': " + e.getMessage(), e);
        }
        support.em().flush();
        support.registerProject(project); // now including the new connection
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.connection(connection, true)).build();
    }

    @POST
    @Path("/{id}/clone")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Clone an OLAP connection", description = "A new connection of the same project with the source's own "
            + "settings, as the connection editor's clone: per dimension its friendly name, description, access rules, global "
            + "dynamic elements and synthetic attributes (a View's own dynamic elements stay with the View). name required; "
            + "database: another database of the installation (default the source's), then the dimensions it lacks are left out "
            + "and the ones only it has are added plain; description (default the source's). Move Views over with PUT "
            + "/api/olap/views/{id} connectionId. 201 with the new connection; 400 if the database doesn't exist.")
    public Response cloneConnection(@PathParam("id") Long id, ConnectionPayload request) {
        support.requireCreate();
        if (request == null || request.name == null || request.name.isBlank()) {
            throw OlapApiException.badRequest("name is required");
        }
        Connection source = requireOlapConnection(id);
        Project project = source.getProject();
        OlapRestSupport.check(NamingRules.connectionName(support.em(), project.getId(), request.name, null), "Connection");
        String name = request.name.trim();
        String database = request.database == null || request.database.isBlank() ? source.getDatabaseName() : request.database.trim();
        support.em().refresh(source); // a fresh copy, as the editor's clone

        Connection copy = source.copyOf();
        copy.setId(null);
        copy.setName(name);
        copy.setDescription(request.description != null ? OlapRestSupport.blankToNull(request.description) : source.getDescription());
        try {
            Element xml = XMLUtil.stringTojdom(source.getComponentXML());
            xml.setAttribute("name", name);
            Element db = xml.getChild("database");
            if (db == null) {
                db = new Element("database");
                xml.addContent(db);
            }
            db.setText(database);
            copy.setComponentXML(XMLUtil.jdomToString(xml));
        } catch (Exception e) {
            throw new OlapApiException(Response.Status.INTERNAL_SERVER_ERROR, "Could not build the connection XML: " + e.getMessage(), e);
        }
        support.registerProject(project);
        java.util.Set<String> olapNames = new java.util.LinkedHashSet<>();
        try {
            IDatabase olap = copy.getDatabase();
            if (olap == null) {
                throw OlapApiException.badRequest("OLAP database '" + database + "' not found");
            }
            for (IDimension d : olap.getDimensions(false)) {
                olapNames.add(d.getName());
            }
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Could not read dimensions of database '" + database + "': " + e.getMessage(), e);
        }
        copy.getDimensions().removeIf(d -> !olapNames.contains(d.getName()));
        support.stamp(copy);
        UndoRecorder.off(); // as createConnection
        copy.preparePersist(support.em());
        Connection stored = support.em().contains(copy) ? copy
                : support.em().createQuery("select c from Connection c where c.project.id = :p and c.name = :n", Connection.class)
                        .setParameter("p", project.getId()).setParameter("n", name).getSingleResult();
        if (!project.getConnections().contains(stored)) {
            project.getConnections().add(stored);
        }
        for (String dimension : olapNames) {
            if (stored.getDimensionByName(dimension, false) == null) {
                ManagedDimension md = stored.getDimensionByName(dimension, true); // as create: new, not yet in the list
                if (md != null) {
                    support.stamp(md);
                    support.em().persist(md);
                    stored.getDimensions().add(md);
                }
            }
        }
        support.em().flush();
        support.registerProject(project);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.connection(stored, true)).build();
    }

    /** Same shape as ConnectionEditor.createConnectionXML(). */
    private static Element connectionXml(String name, String database) {
        Element xml = new Element(ITypes.Components.connection.toString());
        xml.setAttribute("name", name);
        xml.setAttribute("type", Connection.OLAPCONNECTIONTYPE);
        xml.addContent(new Element("database").setText(database));
        xml.addContent(new Element("comment").setText("generated"));
        return xml;
    }

    private Connection requireOlapConnection(Long id) {
        Connection connection = support.requireReadable(Connection.class, id, "Connection");
        if (!connection.isOlap()) {
            throw OlapApiException.notFound("OLAP connection", id);
        }
        return connection;
    }

    @GET
    @Path("/{id}/backup")
    @Produces({ "application/zip", MediaType.APPLICATION_JSON })
    @Operation(summary = "Back up the database of an OLAP connection", description = "The whole database, whatever access rules limit for the "
            + "caller; needs the admin permission of the OLAP scope.")
    public Response backup(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN);
        Connection connection = olapConnection(id);
        return OlapBackups.backup(support, connection.getProject().getName() + ".connections." + connection.getName(), connection.getName());
    }

    @PUT
    @Path("/{id}/backup")
    @Consumes({ "application/zip", MediaType.APPLICATION_OCTET_STREAM })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Restore the database of an OLAP connection", description = "Replaces the database's data with the backup; needs the admin permission of the OLAP scope.")
    public Map<String, String> restore(@PathParam("id") Long id, byte[] data) {
        support.requirePermission(Security.ADMIN);
        Connection connection = olapConnection(id);
        OlapBackups.restore(support, connection.getProject().getName() + ".connections." + connection.getName(), data);
        return Map.of("status", "restored");
    }

    private Connection olapConnection(Long id) {
        Connection connection = support.requireReadable(Connection.class, id, "Connection");
        if (!Connection.OLAPCONNECTIONTYPE.equals(connection.getType())) { // the installation's engine only, not an external server
            throw OlapApiException.notFound("OLAP connection", id);
        }
        return connection;
    }
}

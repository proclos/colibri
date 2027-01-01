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
package com.proclos.colibriweb.rest.etl;

import java.io.IOException;
import jakarta.inject.Inject;
import com.proclos.colibriweb.system.Security;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.util.DataFiles;
import com.proclos.colibriweb.util.Downloads;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * The files of the server's data directory (where file connections read and write): list, download, upload, delete.
 * A path is relative to the data directory and never leaves it (the old {@code GET /files/delete} took any path).
 */
@jakarta.ws.rs.Path("/api/etl/files")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL files")
public class FileResource {

    @Inject
    EtlRestSupport support;

    private static final int MAX_FILES = 10000;

    @GET
    @Operation(summary = "List the files", description = "Every file below the data directory, by its path relative to it (at most 10000).")
    public List<EtlPayloads.File> list() throws IOException {
        support.requirePermission(Security.MANAGE);
        Path root = root();
        List<EtlPayloads.File> result = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return result;
        }
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile).sorted().limit(MAX_FILES).forEach(f -> {
                EtlPayloads.File dto = new EtlPayloads.File();
                dto.path = root.relativize(f).toString().replace('\\', '/');
                try {
                    dto.size = Files.size(f);
                    dto.modified = Files.getLastModifiedTime(f).toInstant();
                } catch (IOException ignored) {
                }
                result.add(dto);
            });
        }
        return result;
    }

    @GET
    @jakarta.ws.rs.Path("/{path: .+}")
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    @Operation(summary = "Download a file")
    public Response download(@PathParam("path") String path) throws IOException {
        support.requirePermission(Security.MANAGE);
        Path file = resolve(path);
        if (!Files.isRegularFile(file)) {
            throw EtlApiException.notFound("File", path);
        }
        return Response.ok(Files.readAllBytes(file), MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition", Downloads.attachment(file.getFileName().toString().replace(" ", ""))).build();
    }

    @PUT
    @jakarta.ws.rs.Path("/{path: .+}")
    @Consumes(MediaType.WILDCARD)
    @Operation(summary = "Upload a file", description = "The file as body; creates (201) or replaces (200) it, with its directories.")
    public Response upload(@PathParam("path") String path, byte[] data) throws IOException {
        support.requirePermission(Security.ADMIN);
        Path file = resolve(path);
        boolean exists = Files.exists(file);
        if (Files.isDirectory(file)) {
            throw EtlApiException.conflict(path + " is a directory");
        }
        Files.createDirectories(file.getParent());
        Files.write(file, data == null ? new byte[0] : data);
        EtlPayloads.File dto = new EtlPayloads.File();
        dto.path = path;
        dto.size = Files.size(file);
        dto.modified = Files.getLastModifiedTime(file).toInstant();
        return Response.status(exists ? Response.Status.OK : Response.Status.CREATED).entity(dto).build();
    }

    @DELETE
    @jakarta.ws.rs.Path("/{path: .+}")
    @Operation(summary = "Delete a file")
    public Response delete(@PathParam("path") String path) throws IOException {
        support.requirePermission(Security.ADMIN);
        Path file = resolve(path);
        if (!Files.isRegularFile(file)) {
            throw EtlApiException.notFound("File", path);
        }
        Files.delete(file);
        return Response.noContent().build();
    }

    private static Path root() {
        return DataFiles.root();
    }

    /** The file below the data directory; 400 for a path that is absolute or leaves it. */
    static Path resolve(String path) {
        try {
            return DataFiles.resolve(path);
        } catch (IllegalArgumentException e) {
            throw EtlApiException.badRequest(e.getMessage());
        }
    }
}

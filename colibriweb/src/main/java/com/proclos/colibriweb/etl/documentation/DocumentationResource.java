package com.proclos.colibriweb.etl.documentation;

import java.io.IOException;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.etl.EtlApiException;
import com.proclos.colibriweb.rest.etl.EtlRestSupport;

import io.quarkus.logging.Log;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * The project documentation for the UI (the project editor's "Documentation" action): the browser session's login,
 * since {@code /api/etl} takes bearer tokens only (path policy {@code /*}: any authenticated user). Everyone who may read
 * the project may generate it (2026-10-22). The ETL API's {@code GET /api/etl/projects/{project}/documentation}
 * answers the same through {@link #respond}.
 */
@Transactional
@Path("/etl-documentation/{project}")
public class DocumentationResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Produces({ "text/html", "application/pdf" })
    public Response get(@PathParam("project") String project, @QueryParam("format") String format, @Context UriInfo uri) {
        return respond(support, project, format, uri);
    }

    /** The documentation of the project, readable by the caller, as HTML (format html or none) or PDF. */
    public static Response respond(EtlRestSupport support, String name, String format, UriInfo uri) {
        boolean pdf = "pdf".equalsIgnoreCase(format);
        if (format != null && !format.isBlank() && !pdf && !"html".equalsIgnoreCase(format)) {
            throw EtlApiException.badRequest("format is html or pdf");
        }
        Project project = support.project(name);
        ColibriUser user = support.currentUser();
        EntitySources sources = new EntitySources(support.em(), user, support.scope(), support::register);
        long start = System.currentTimeMillis();
        ProjectDocumentation doc = new DocumentationBuilder(sources).build(project, user.getDisplayName(), uri != null ? uri.getBaseUri().getHost() : null);
        try {
            Response response;
            if (pdf) {
                byte[] bytes = DocumentationPdf.render(doc);
                response = Response.ok(bytes, "application/pdf")
                        .header("Content-Disposition", "attachment; filename=\"" + fileName(project.getName()) + ".pdf\"").build();
            } else {
                response = Response.ok(DocumentationHtml.render(doc), "text/html; charset=UTF-8").build();
            }
            Log.info("Documentation of project " + project.getName() + " (" + (pdf ? "pdf" : "html") + ") for " + user.getUsername() + " in "
                    + (System.currentTimeMillis() - start) + " ms");
            return response;
        } catch (IOException | RuntimeException e) {
            Log.error("Documentation of project " + project.getName() + " failed", e);
            throw new EtlApiException(Response.Status.INTERNAL_SERVER_ERROR, "Documentation failed: " + e.getMessage());
        }
    }

    static String fileName(String project) {
        return project.replaceAll("[^A-Za-z0-9_.-]", "_") + "-documentation";
    }
}

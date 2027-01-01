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

import java.util.ArrayList;
import jakarta.inject.Inject;
import com.proclos.colibriweb.system.Security;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.mcp.EtlReference;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.ClassUtil;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/** The lookups of the ETL scope: component scopes and types, tree formats, execution statuses. */
@Path("/api/etl")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL catalog")
public class CatalogResource {

    @Inject
    EtlRestSupport support;

    @Inject
    EtlReference reference;

    @GET
    @Path("/scopes")
    @Operation(summary = "List the component scopes")
    public List<String> scopes() {
        support.requirePermission(Security.VIEW);
        return Arrays.stream(Scope.values()).map(Scope::name).toList();
    }

    @GET
    @Path("/component-types")
    @Operation(summary = "List component types", description = "The types of a scope (or of all scopes), or one type by name (then also the outline of its XML), with schema and parameters.")
    public List<EtlPayloads.ComponentType> componentTypes(@QueryParam("scope") String scope, @QueryParam("name") String name) {
        support.requirePermission(Security.VIEW);
        List<Scope> scopes = scope == null || scope.isBlank() ? Arrays.asList(Scope.values()) : List.of(Scope.of(scope));
        List<EtlPayloads.ComponentType> result = new ArrayList<>();
        for (Scope s : scopes) {
            List<ComponentDescriptor> descriptors = new ArrayList<>();
            if (name == null || name.isBlank()) {
                descriptors.addAll(ComponentFactory.getInstance().getComponentDescriptorsSorted(s.name()));
            } else {
                ComponentDescriptor descriptor = ComponentFactory.getInstance().getComponentDescriptor(name, s.name());
                if (descriptor != null) {
                    descriptors.add(descriptor);
                }
            }
            for (ComponentDescriptor d : descriptors) {
                EtlPayloads.ComponentType type = new EtlPayloads.ComponentType();
                type.scope = s.name();
                type.type = d.getName();
                type.caption = d.getCaption();
                type.className = d.getClassName();
                type.schema = ConfigValidator.getInstance().getSchema(d.getClassName());
                try {
                    type.tree = ClassUtil.implementsInterface(Class.forName(d.getClassName()), ITreeSource.class);
                } catch (ClassNotFoundException e) {
                    type.tree = false;
                }
                type.allowedConnectionTypes = d.getAllowedConnectionTypes() != null ? List.of(d.getAllowedConnectionTypes()) : null;
                type.parameters = new LinkedHashMap<>();
                for (String key : d.getParameters().stringPropertyNames()) {
                    type.parameters.put(key, d.getParameters().getProperty(key));
                }
                if (name != null && !name.isBlank()) {
                    type.outline = reference.outline(s.name(), d.getName());
                }
                result.add(type);
            }
        }
        if (name != null && !name.isBlank() && result.isEmpty()) {
            throw EtlApiException.notFound("Component type", name);
        }
        return result;
    }

    @GET
    @Path("/tree-formats")
    @Operation(summary = "List tree formats", description = "The formats a tree (hierarchical data) can be read in.")
    public List<String> treeFormats() {
        support.requirePermission(Security.VIEW);
        return Arrays.stream(Views.values()).filter(v -> v != Views.NONE && v != Views.FHWA).map(Views::toString).toList();
    }

    @GET
    @Path("/execution-statuses")
    @Operation(summary = "List execution statuses")
    public List<EtlPayloads.ExecutionStatus> executionStatuses() {
        support.requirePermission(Security.VIEW);
        return Arrays.stream(ResultCodes.Codes.values())
                .map(c -> new EtlPayloads.ExecutionStatus(Integer.parseInt(ResultCodes.getNumeric(c)), ResultCodes.getString(c)))
                .sorted((a, b) -> Integer.compare(a.code, b.code)).toList();
    }

    @GET
    @Path("/reference")
    @Produces("text/markdown")
    @Operation(summary = "The component reference", description = "Markdown: the index of what each component type does, its settings and examples. A page: /reference/{page}.")
    public String reference() {
        support.requirePermission(Security.VIEW);
        return reference.read(null, null);
    }

    @GET
    @Path("/reference/{page}")
    @Produces("text/markdown")
    @Operation(summary = "A page of the component reference", description = "common, connections, extracts, transforms, functions, loads, jobs; section: only the part below that heading (a "
            + "component type's name), with the outline of the type's XML.")
    public String referencePage(@PathParam("page") String page, @QueryParam("section") String section) {
        support.requirePermission(Security.VIEW);
        return reference.read(page, section);
    }
}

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

import java.util.List;
import com.proclos.colibriweb.system.Security;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.admin.GlobalVariable;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The global variables of the ETL scope. The value of an encrypted variable is written, never returned. */
@Transactional
@Path("/api/etl/variables")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL variables")
public class VariableResource {

    /** Characters a variable name must not have; a search, linear in any length. */
    private static final java.util.regex.Pattern NOT_IN_NAMES = java.util.regex.Pattern.compile("[.&<>\"'\\s]");

    @Inject
    EtlRestSupport support;

    @GET
    @Operation(summary = "List the global variables")
    public List<EtlPayloads.Variable> list() {
        support.requirePermission(Security.ADMIN); // in the UI the admin menu\'s
        return support.em().createQuery("from GlobalVariable order by name", GlobalVariable.class).getResultList().stream().map(VariableResource::dto).toList();
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a global variable")
    public EtlPayloads.Variable get(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN); // in the UI the admin menu\'s
        return dto(find(id));
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a global variable", description = "name required and unique; encrypted=true stores the value encrypted.")
    public Response create(EtlPayloads.Variable body) {
        support.requirePermission(Security.ADMIN);
        if (body == null || body.name == null || body.name.isBlank()) {
            throw EtlApiException.badRequest("name is required");
        }
        GlobalVariable variable = new GlobalVariable();
        apply(body, variable, null);
        support.stamp(variable);
        support.em().persist(variable);
        support.em().flush();
        return Response.status(Response.Status.CREATED).entity(dto(variable)).build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update a global variable", description = "A field left out keeps its value; value of an encrypted variable: the new plain value; encrypted=false needs a value too, the stored one is not returned.")
    public EtlPayloads.Variable update(@PathParam("id") Long id, EtlPayloads.Variable body) {
        support.requirePermission(Security.ADMIN);
        GlobalVariable variable = find(id);
        if (body == null) {
            throw EtlApiException.badRequest("the variable is required");
        }
        apply(body, variable, id);
        support.stamp(variable);
        support.em().flush();
        return dto(variable);
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete a global variable")
    public Response delete(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN);
        support.em().remove(find(id));
        support.em().flush();
        return Response.noContent().build();
    }

    private GlobalVariable find(Long id) {
        GlobalVariable variable = support.em().find(GlobalVariable.class, id);
        if (variable == null) {
            throw EtlApiException.notFound("Global variable", id);
        }
        return variable;
    }

    private void apply(EtlPayloads.Variable body, GlobalVariable variable, Long id) {
        if (body.name != null) {
            String name = body.name.trim();
            if (name.isEmpty() || NOT_IN_NAMES.matcher(name).find()) {
                throw EtlApiException.badRequest("\"" + body.name + "\" is not a valid variable name");
            }
            Long count = support.em().createQuery("select count(v) from GlobalVariable v where lower(v.name) = :name and v.id <> :id", Long.class)
                    .setParameter("name", name.toLowerCase()).setParameter("id", id != null ? id : -1L).getSingleResult();
            if (count > 0) {
                throw EtlApiException.conflict("A global variable " + name + " exists already");
            }
            variable.setName(name);
        }
        if (body.label != null) {
            variable.setLabel(body.label);
        }
        if (body.description != null) {
            variable.setDescription(body.description);
        }
        if (body.active != null) {
            variable.setActive(body.active);
        }
        boolean encrypted = body.encrypted != null ? body.encrypted : Boolean.TRUE.equals(variable.getEncrypted());
        if (body.value != null) {
            variable.setEncrypted(encrypted);
            variable.setValue(encrypted ? variable.encrypt(body.value) : body.value);
        } else if (body.encrypted != null && body.encrypted != Boolean.TRUE.equals(variable.getEncrypted())) {
            if (!body.encrypted) {
                throw EtlApiException.badRequest("value is required with encrypted=false: an encrypted value is not returned");
            }
            variable.toggleEncryption(body.encrypted);
        }
    }

    static EtlPayloads.Variable dto(GlobalVariable v) {
        EtlPayloads.Variable dto = new EtlPayloads.Variable();
        dto.id = v.getId();
        dto.name = v.getName();
        dto.encrypted = Boolean.TRUE.equals(v.getEncrypted());
        dto.value = dto.encrypted ? null : v.getValue();
        dto.label = v.getLabel();
        dto.description = v.getDescription();
        dto.active = v.getActive();
        return dto;
    }
}

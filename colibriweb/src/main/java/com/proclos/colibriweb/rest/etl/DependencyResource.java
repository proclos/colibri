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
import java.util.Map;
import java.util.Properties;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.svg.GraphManager;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/** What a component depends on, what depends on it, and its graph. */
@Transactional
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL components")
public class DependencyResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Path("/{scope}/{name}/dependencies")
    @Operation(summary = "What a component depends on", description = "direct=true: the components it refers to itself; else every component it needs, each with its own direct dependencies. variables: include the variables it uses.")
    public List<EtlPayloads.Dependency> dependencies(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @QueryParam("direct") boolean direct, @QueryParam("variables") boolean variables) throws Exception {
        support.requirePermission(Security.VIEW);
        Locator loc = locator(projectName, scope, name);
        IProject project = project(loc);
        if (direct) {
            return List.of(new EtlPayloads.Dependency(loc.toString(), project.getDirectDependencies(loc.toString(), variables)));
        }
        return dependencies(project.getAllDependencies(loc.toString(), variables));
    }

    @GET
    @Path("/{scope}/{name}/dependents")
    @Operation(summary = "What depends on a component", description = "direct=true: the components that refer to it themselves; else all, each with its own direct dependents.")
    public List<EtlPayloads.Dependency> dependents(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @QueryParam("direct") boolean direct) throws Exception {
        support.requirePermission(Security.VIEW);
        Locator loc = locator(projectName, scope, name);
        IProject project = project(loc);
        if (direct) {
            return List.of(new EtlPayloads.Dependency(loc.toString(), project.getDirectDependents(loc.toString(), false)));
        }
        return dependencies(project.getAllDependents(loc.toString(), false));
    }

    @GET
    @Path("/{scope}/{name}/graph")
    @Produces("image/svg+xml")
    @Operation(summary = "The graph of a component", description = "SVG of the component and what it depends on, as the editor shows it.")
    public String graph(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name) throws Exception {
        support.requirePermission(Security.VIEW);
        Locator loc = locator(projectName, scope, name);
        ConfigManager configManager = ConfigManager.getInstance().spawnReadOnlyInstance(loc.getRootLocator());
        configManager.setValidateOnCreation(false);
        IProject project = configManager.getProject(loc.getRootName());
        project.initProjectComponents();
        Properties settings = new Properties();
        settings.setProperty("linkPrefix", "/resolvecomponent?locator=");
        return GraphManager.getInstance().getSVG(project, loc.toString(), settings);
    }

    private Locator locator(String projectName, String scope, String name) {
        Project project = support.project(projectName);
        Scope s = Scope.of(scope);
        support.component(project, s, name);
        return EtlRestSupport.locator(project.getName(), s, name);
    }

    private static IProject project(Locator loc) throws Exception {
        IProject project = ConfigManager.getInstance().getProject(loc.getRootName());
        project.initProjectComponents();
        return project;
    }

    private static List<EtlPayloads.Dependency> dependencies(Map<String, List<String>> map) {
        return map.entrySet().stream().map(e -> new EtlPayloads.Dependency(e.getKey(), e.getValue())).toList();
    }
}

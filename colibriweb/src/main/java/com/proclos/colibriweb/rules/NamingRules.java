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

package com.proclos.colibriweb.rules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;
import org.jdom2.Verifier;

import com.proclos.colibriweb.entity.etl.ComponentTypes;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

/**
 * Naming rules for projects, connections, views and dynamic elements -- the one place both the JSF
 * editors (via ValidatorException) and the REST API (via 400/409) take them from, so the two can't
 * drift apart. JSF-free on purpose. First slice of pulling business rules out of JSF beans; see
 * colibriweb-architecture.md §3.4.
 * <p>
 * Each check returns {@code null} when the name is fine, else a {@link NameProblem}. Uniqueness is
 * case-insensitive and exact: the JSF validators this replaces used {@code lower(name) like :value}
 * with the raw input, so a name containing {@code %} or {@code _} collided with unrelated names.
 * {@code excludeId} is the entity being renamed (null for a new one), so it doesn't collide with
 * itself.
 */
public final class NamingRules {

    public enum Kind {
        /** malformed name (empty, forbidden characters) */
        INVALID,
        /** well-formed, but already taken */
        DUPLICATE
    }

    public record NameProblem(Kind kind, String message) {
    }

    private static final String OLAP_FORBIDDEN = "&<>\"'";
    private static final String ETL_FORBIDDEN = ".&<>\"'";

    private NamingRules() {
    }

    /** Project names are ETL locators: no {@code .&<>"'}; unique across all projects. */
    public static NameProblem projectName(EntityManager em, String name, Long excludeId) {
        NameProblem problem = characters(name, ETL_FORBIDDEN);
        if (problem != null) {
            return problem;
        }
        return unique(em.createQuery("select count(p) from Project p where lower(p.name) = :name" + excluding("p", excludeId), Long.class), name,
                excludeId, "Project with this name already exists");
    }

    /** Connection names are ETL locators too: no {@code .&<>"'}; unique within the project (any connection type). */
    public static NameProblem connectionName(EntityManager em, Long projectId, String name, Long excludeId) {
        return componentName(em, projectId, ComponentTypes.CONNECTION, name, excludeId);
    }

    /** Names of ETL components: no {@code .&<>"'}; unique within the project per type, extracts and transforms sharing theirs. */
    public static NameProblem componentName(EntityManager em, Long projectId, int dType, String name, Long excludeId) {
        NameProblem problem = characters(name, ETL_FORBIDDEN);
        if (problem != null) {
            return problem;
        }
        return unique(em.createQuery("select count(c) from Component c where c.project.id = :projectId and c.dType in :types and lower(c.name) = :name"
                + excluding("c", excludeId), Long.class).setParameter("projectId", projectId).setParameter("types", nameSpace(dType)), name, excludeId,
                "Name already in use");
    }

    /** The component types that share their names with this one: extracts and transforms, both sources. */
    public static List<Integer> nameSpace(int dType) {
        return dType == ComponentTypes.EXTRACT || dType == ComponentTypes.TRANSFORM ? List.of(ComponentTypes.EXTRACT, ComponentTypes.TRANSFORM)
                : List.of(dType);
    }

    /**
     * The component names a project file holds more than once, one message each (empty: none). An import matches by name, so
     * the second of two would overwrite the first; compared as {@link #componentName} does.
     */
    public static List<String> duplicateComponents(Element project) {
        List<String> problems = new ArrayList<>();
        for (List<String> scopes : List.of(List.of("connections"), List.of("extracts", "transforms"), List.of("loads"), List.of("jobs"))) {
            List<Element> components = new ArrayList<>();
            for (String scope : scopes) {
                Element element = project.getChild(scope);
                if (element != null) {
                    components.addAll(element.getChildren());
                }
            }
            problems.addAll(duplicates(components, String.join(" and ", scopes)));
        }
        return problems;
    }

    /** As {@link #duplicateComponents}, for elements of one name space; {@code label} names them in the messages. */
    public static List<String> duplicates(List<Element> components, String label) {
        List<String> problems = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        for (Element component : components) {
            String name = component.getAttributeValue("name");
            if (name != null && seen.merge(name.trim().toLowerCase(), 1, Integer::sum) == 2) {
                problems.add("The name \"" + name.trim() + "\" is used more than once among the " + label + " (upper and lower case count as the same)");
            }
        }
        return problems;
    }

    /**
     * View names: no {@code &<>"'}; unique per project + connection among the normal views. A dashboard's views
     * (copies of views, see {@link #dashboardViewName}) don't count: they belong to their dashboard.
     */
    public static NameProblem viewName(EntityManager em, Long projectId, Long connectionId, String name, Long excludeId) {
        NameProblem problem = characters(name, OLAP_FORBIDDEN);
        if (problem != null) {
            return problem;
        }
        return unique(em.createQuery("select count(v) from View v where v.project.id = :projectId and v.connection.id = :connectionId"
                + " and v.dType <> " + ComponentTypes.DASHBOARDVIEW + " and lower(v.name) = :name" + excluding("v", excludeId), Long.class)
                .setParameter("projectId", projectId).setParameter("connectionId", connectionId), name, excludeId, "Name already in use");
    }

    /**
     * A dashboard view's name: no {@code &<>"'}; unique among the views of its own dashboard only (normal views
     * and other dashboards' views don't count). A dashboard not saved yet has no views to collide with.
     */
    public static NameProblem dashboardViewName(EntityManager em, Long dashboardId, String name, Long excludeId) {
        NameProblem problem = characters(name, OLAP_FORBIDDEN);
        if (problem != null || dashboardId == null) {
            return problem;
        }
        return unique(em.createQuery("select count(v) from DashboardView v where v.dashboard.id = :dashboardId and lower(v.name) = :name"
                + excluding("v", excludeId), Long.class).setParameter("dashboardId", dashboardId), name, excludeId, "Name already in use");
    }

    /** Dashboard names: no {@code &<>"'}; unique per connection. */
    public static NameProblem dashboardName(EntityManager em, Long connectionId, String name, Long excludeId) {
        NameProblem problem = characters(name, OLAP_FORBIDDEN);
        if (problem != null) {
            return problem;
        }
        return unique(em.createQuery("select count(d) from Dashboard d where d.connection.id = :connectionId and lower(d.name) = :name"
                + excluding("d", excludeId), Long.class).setParameter("connectionId", connectionId), name, excludeId, "Name already in use");
    }

    /** Dynamic element names: valid XML character data; unique per dimension among global ones, or within the one view. */
    public static NameProblem dynamicElementName(EntityManager em, Long dimensionId, Long viewId, String name, Long excludeId) {
        if (name == null || name.isBlank()) {
            return new NameProblem(Kind.INVALID, "Name must not be empty");
        }
        String reason = Verifier.checkCharacterData(name.trim());
        if (reason != null) {
            return new NameProblem(Kind.INVALID, reason);
        }
        TypedQuery<Long> query = em.createQuery("select count(de) from DynamicElement de where de.dimension.id = :dimensionId"
                + (viewId == null ? " and de.view is null" : " and de.view.id = :viewId") + " and lower(de.name) = :name" + excluding("de", excludeId),
                Long.class).setParameter("dimensionId", dimensionId);
        if (viewId != null) {
            query.setParameter("viewId", viewId);
        }
        return unique(query, name, excludeId, "Name already in use");
    }

    private static NameProblem characters(String name, String forbidden) {
        if (name == null || name.isBlank()) {
            return new NameProblem(Kind.INVALID, "Name must not be empty");
        }
        for (char c : forbidden.toCharArray()) {
            if (name.indexOf(c) >= 0) {
                return new NameProblem(Kind.INVALID, "Name invalid: May not contain the following characters: " + forbidden);
            }
        }
        return null;
    }

    private static String excluding(String alias, Long excludeId) {
        return excludeId != null ? " and " + alias + ".id <> :excludeId" : "";
    }

    private static NameProblem unique(TypedQuery<Long> query, String name, Long excludeId, String message) {
        query.setParameter("name", name.trim().toLowerCase());
        if (excludeId != null) {
            query.setParameter("excludeId", excludeId);
        }
        return query.getSingleResult() > 0 ? new NameProblem(Kind.DUPLICATE, message) : null;
    }
}

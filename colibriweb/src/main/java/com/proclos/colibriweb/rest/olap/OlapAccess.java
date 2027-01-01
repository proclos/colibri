package com.proclos.colibriweb.rest.olap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.IGroupAccessible;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.olap.PortalGroupResolver;
import com.proclos.colibriweb.rest.olap.dto.AccessPayload;
import com.proclos.colibriweb.undo.UndoRecorder;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;

/**
 * The {@code …/{id}/access} endpoints of projects, views and dashboards: viewer groups, and a dashboard's group resolver. The
 * resources check the permission and the object access (as the KJUB settings panels: admin for a project, manage for a view
 * or dashboard) and call this for the rest.
 */
@RequestScoped
public class OlapAccess {

    private static final Logger log = LogManager.getLogger(OlapAccess.class);

    @Inject
    OlapRestSupport support;

    /** The access of {@code entity} as the API shows it. */
    public AccessPayload read(IGroupAccessible entity) {
        AccessPayload r = new AccessPayload();
        r.viewerGroups = names(entity.getViewerGroups());
        if (entity instanceof Dashboard dashboard) {
            r.groupResolver = dashboard.getStakeholderFilter() != null ? dashboard.getStakeholderFilter() : "";
            r.resolverGroups = r.groupResolver.isBlank() ? List.of() : PortalGroupResolver.matches(r.groupResolver, activeGroupNames());
        }
        return r;
    }

    /** PUT: the given fields replace the stored ones, omitted fields stay. */
    public <T extends BaseEntity & IGroupAccessible> AccessPayload replace(T entity, AccessPayload request, String label) {
        requireBody(request);
        if (request.addGroups != null || request.removeGroups != null) {
            throw OlapApiException.badRequest("addGroups/removeGroups belong to PATCH; PUT takes viewerGroups (the whole list)");
        }
        List<ColibriGroup> groups = request.viewerGroups != null ? activeGroups(request.viewerGroups) : null;
        return apply(entity, groups, request.groupResolver, label);
    }

    /** PATCH: addGroups and removeGroups change the list; a given groupResolver replaces the stored one. */
    public <T extends BaseEntity & IGroupAccessible> AccessPayload patch(T entity, AccessPayload request, String label) {
        requireBody(request);
        if (request.viewerGroups != null) {
            throw OlapApiException.badRequest("viewerGroups (the whole list) belongs to PUT; PATCH takes addGroups/removeGroups");
        }
        List<ColibriGroup> groups = null;
        if (request.addGroups != null || request.removeGroups != null) {
            groups = new ArrayList<>(entity.getViewerGroups());
            if (request.removeGroups != null) {
                groups.removeIf(g -> request.removeGroups.contains(g.getName()));
            }
            if (request.addGroups != null) {
                for (ColibriGroup g : activeGroups(request.addGroups)) {
                    if (!groups.contains(g)) {
                        groups.add(g);
                    }
                }
            }
        }
        return apply(entity, groups, request.groupResolver, label);
    }

    private <T extends BaseEntity & IGroupAccessible> AccessPayload apply(T entity, List<ColibriGroup> groups, String resolver, String label) {
        UndoRecorder.touch(entity, "kjub");
        String resolverBefore = null;
        String resolverAfter = null;
        if (resolver != null) {
            if (!(entity instanceof Dashboard)) {
                throw OlapApiException.badRequest("groupResolver exists for dashboards only");
            }
            String problem = PortalGroupResolver.problem(resolver);
            if (problem != null) {
                throw OlapApiException.badRequest("groupResolver refused: " + problem);
            }
            Dashboard dashboard = (Dashboard) entity;
            resolverBefore = dashboard.getStakeholderFilter();
            resolverAfter = resolver.isBlank() ? null : resolver;
            dashboard.setStakeholderFilter(resolverAfter);
        }
        List<String> before = names(entity.getViewerGroups());
        if (groups != null) {
            entity.getViewerGroups().clear();
            entity.getViewerGroups().addAll(groups);
        }
        List<String> after = names(entity.getViewerGroups());
        boolean resolverChanged = resolver != null && !Objects.equals(OlapRestSupport.blankToNull(resolverBefore), resolverAfter);
        if (!before.equals(after) || resolverChanged) {
            support.stamp(entity);
            support.em().flush();
            log.info("Access of {} {} changed by {} (OLAP API):{}{}", label, entity.getId(), support.currentUser().getUsername(),
                    before.equals(after) ? "" : " groups " + before + " -> " + after,
                    resolverChanged ? " group resolver '" + Objects.toString(resolverBefore, "") + "' -> '" + Objects.toString(resolverAfter, "") + "'" : "");
        }
        return read(entity);
    }

    /** The active groups of these names, in the given order; 400 naming every unknown or inactive one. */
    List<ColibriGroup> activeGroups(List<String> names) {
        Map<String, ColibriGroup> found = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                throw OlapApiException.badRequest("Group names must not be empty");
            }
            if (found.containsKey(name)) {
                continue;
            }
            ColibriGroup group = support.em().createQuery("from ColibriGroup g where g.name = :name and g.active = true", ColibriGroup.class)
                    .setParameter("name", name).getResultStream().findFirst().orElse(null);
            if (group == null) {
                unknown.add(name);
            } else {
                found.put(name, group);
            }
        }
        if (!unknown.isEmpty()) {
            throw OlapApiException.badRequest("No active group of the name(s): " + String.join(", ", unknown) + " (names are case-sensitive)");
        }
        return new ArrayList<>(found.values());
    }

    private List<String> activeGroupNames() {
        return support.em().createQuery("select g.name from ColibriGroup g where g.active = true and g.name is not null order by lower(g.name)", String.class)
                .getResultList();
    }

    private static List<String> names(List<ColibriGroup> groups) {
        return groups.stream().map(ColibriGroup::getName).filter(Objects::nonNull).sorted(Comparator.comparing(String::toLowerCase)).toList();
    }

    private static void requireBody(AccessPayload request) {
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        if (request.resolverGroups != null) {
            throw OlapApiException.badRequest("resolverGroups is read only");
        }
    }
}
